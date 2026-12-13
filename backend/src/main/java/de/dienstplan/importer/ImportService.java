package de.dienstplan.importer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.buildings.StationDto;
import de.dienstplan.buildings.StationRequest;
import de.dienstplan.buildings.StationService;
import de.dienstplan.employees.ContractRequest;
import de.dienstplan.employees.ShiftKind;
import de.dienstplan.employees.ShiftPreferenceService;
import de.dienstplan.employees.EmployeeDto;
import de.dienstplan.employees.EmployeeRequest;
import de.dienstplan.employees.EmployeeService;
import de.dienstplan.importer.ImportAnswers.Answer;
import de.dienstplan.importer.ImportPreview.Candidate;
import de.dienstplan.importer.ImportPreview.ContractDto;
import de.dienstplan.importer.ImportPreview.DayDto;
import de.dienstplan.importer.ImportPreview.PersonPreview;
import de.dienstplan.importer.ImportPreview.Question;
import de.dienstplan.importer.ImportPreview.QuestionType;
import de.dienstplan.importer.ImportResult.NewCode;
import de.dienstplan.importer.ImportResult.NewEmployee;
import de.dienstplan.importer.ImportResult.NewStation;
import de.dienstplan.importer.ImportResult.SkippedCell;
import de.dienstplan.importer.ImportResult.SkippedPerson;
import de.dienstplan.rulecheck.LearningSettings;
import de.dienstplan.rulecheck.LearningSettingsService;
import de.dienstplan.rulecheck.RuleCheckRequest;
import de.dienstplan.rulecheck.RuleCheckResponse;
import de.dienstplan.rulecheck.RuleCheckService;
import de.dienstplan.rules.QualificationGroup;
import de.dienstplan.shiftcodes.ShiftCategory;
import de.dienstplan.shiftcodes.ShiftCodeDto;
import de.dienstplan.shiftcodes.ShiftCodeRequest;
import de.dienstplan.shiftcodes.ShiftCodeService;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;
import de.dienstplan.web.FieldProblemsException;
import de.dienstplan.web.FieldProblemsException.Problem;

/**
 * Saves an imported month with the PDL's answers, in one transaction: all or nothing.
 *
 * <ol>
 *   <li>The file is read again (same questions as the preview). An answer to a question that no longer
 *       exists means file or data changed since the preview: 409.</li>
 *   <li>Every answer is checked first; all problems come back at once (400, field = question id).</li>
 *   <li>Stations, codes, people and contracts are saved through their own modules (same checks and
 *       audit log as the pages), then the month: schedule, assignments (source IMPORT), month_balance.</li>
 *   <li>The rule check runs on the saved month.</li>
 * </ol>
 * Contracts from the file are named as written and start on the 1st of the month (user decision
 * 2026-11-27). A code defined here is valid from the 1st; for a retired code that is a new version.
 */
@Service
class ImportService {

    private static final Map<QuestionType, List<String>> ACTIONS = Map.ofEntries(
            Map.entry(QuestionType.MONTH_EXISTS, List.of("REPLACE")),
            Map.entry(QuestionType.NEW_PERSON, List.of("CREATE", "SKIP")),
            Map.entry(QuestionType.SIMILAR_PERSON, List.of("MATCH", "CREATE", "SKIP")),
            Map.entry(QuestionType.CONTRACT_MISSING, List.of("SET", "LATER")),
            Map.entry(QuestionType.CONTRACT_CHANGED, List.of("TAKE_FILE", "KEEP")),
            Map.entry(QuestionType.UNKNOWN_CODE, List.of("DEFINE", "USE_CODE", "SKIP")),
            Map.entry(QuestionType.UNKNOWN_COLOUR, List.of("USE_CODE", "SKIP")),
            Map.entry(QuestionType.UNKNOWN_MARK, List.of("CREATE_STATION", "IGNORE")),
            Map.entry(QuestionType.INACTIVE_STATION, List.of("ACTIVATE", "IGNORE")),
            Map.entry(QuestionType.ENTRY_CONFLICT, List.of("KEEP_APP", "TAKE_FILE")),
            Map.entry(QuestionType.OUTSIDE_DATES, List.of("EXTEND_DATES", "SKIP_SHIFTS")));

    private static final String HOURS = "\\d{1,4}(\\.\\d{1,2})?";
    private static final String CODE_HOURS = "\\d{1,2}(\\.\\d{1,2})?";

    private final ImportPreviewService previews;
    private final StationService stations;
    private final ShiftCodeService codes;
    private final EmployeeService employees;
    private final RuleCheckService ruleCheck;
    private final ShiftPreferenceService preferences;
    private final LearningSettingsService learning;
    private final JdbcTemplate jdbc;
    private final AuditLog audit;
    private final ImportLayoutStore layouts;

    ImportService(ImportPreviewService previews, StationService stations, ShiftCodeService codes,
                  EmployeeService employees, RuleCheckService ruleCheck, ShiftPreferenceService preferences,
                  LearningSettingsService learning, JdbcTemplate jdbc, AuditLog audit, ImportLayoutStore layouts) {
        this.layouts = layouts;
        this.previews = previews;
        this.stations = stations;
        this.codes = codes;
        this.employees = employees;
        this.ruleCheck = ruleCheck;
        this.preferences = preferences;
        this.learning = learning;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    // ---- decisions (checked before anything is saved) ----

    /** What happens with one person of the file. */
    private record PersonPlan(PersonPreview person, UUID employeeId, boolean create,
                              QualificationGroup group, String homeStationCode, ContractRequest initialContract,
                              ContractRequest newContract, String questionId) {
    }

    private record CodePlan(String questionId, ShiftCodeRequest request) {
    }

    private record StationPlan(String questionId, String code, String name) {
    }

    /**
     * @param layout   the layout the PDL showed for the preview, or null = the app finds it (or uses a saved one)
     * @param fileName the uploaded file's name, for the default name of a newly saved layout; may be null
     */
    @Transactional
    public ImportResult importMonth(byte[] file, YearMonth monthIfMissing, ImportAnswers answers, LayoutDto layout,
                                    String fileName) throws IOException {
        ImportPreview preview = previews.preview(new ByteArrayInputStream(file), monthIfMissing, layout);
        return importPreviewed(preview, answers, layout, fileName);
    }

    /**
     * Photos / PDF: the reading kept at the preview (readingId) is imported with the PDL's answers, the pictures are
     * not read again. 400 field readingId when it is gone (older than 2 hours, app restarted). Forgotten once saved.
     */
    @Transactional
    public ImportResult importReading(UUID readingId, YearMonth monthIfMissing, ImportAnswers answers) {
        ImportResult result = importPreviewed(previews.previewReading(readingId, monthIfMissing), answers, null, null);
        previews.forgetReading(readingId);
        return result;
    }

    private ImportResult importPreviewed(ImportPreview preview, ImportAnswers answers, LayoutDto layout, String fileName) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        if (preview.questions().stream().anyMatch(q -> q.type() == QuestionType.LAYOUT_MISSING)) {
            String why = preview.problems().stream().filter(p -> "ERROR".equals(p.level()))
                    .map(ImportPreview.ProblemDto::message).findFirst().orElse("");
            throw new FieldProblemException("layout", "Der Aufbau der Datei wurde nicht verstanden: " + why
                    + ". Bitte zeigen, wo die Namen, die Tage und die Dienste stehen.");
        }
        if (preview.month() == null) {
            throw new FieldProblemException("month", "In der Datei steht kein Monat. Bitte den Monat angeben.");
        }
        if (!preview.canImport()) {
            String first = preview.problems().stream().filter(p -> "ERROR".equals(p.level()))
                    .map(ImportPreview.ProblemDto::message).findFirst().orElse("");
            throw new FieldProblemException("file", "Die Datei kann nicht importiert werden: " + first);
        }
        YearMonth month = YearMonth.parse(preview.month());
        LocalDate first = month.atDay(1);

        Map<String, Question> questions = new LinkedHashMap<>();
        preview.questions().forEach(q -> questions.put(q.id(), q));
        List<Problem> problems = new ArrayList<>();
        Map<String, Answer> byId = answersById(answers, questions, problems);
        for (Question q : questions.values()) {
            boolean contractQuestion = q.type() == QuestionType.CONTRACT_MISSING || q.type() == QuestionType.CONTRACT_CHANGED;
            // ENTRY_CONFLICT: needed only for the employee the person ends up as (checked with the people below)
            // OUTSIDE_DATES as well
            if (q.type() != QuestionType.MONTH_MISSING && q.type() != QuestionType.LAYOUT_MISSING
                    && q.type() != QuestionType.ENTRY_CONFLICT
                    && q.type() != QuestionType.OUTSIDE_DATES && !contractQuestion
                    && !byId.containsKey(q.id())) {
                problems.add(new Problem(q.id(), subject(q) + ": Antwort fehlt"));
            }
        }

        // stations
        Map<String, StationDto> stationsByCode = new HashMap<>();
        stations.list(true).forEach(s -> stationsByCode.put(lower(s.code()), s));
        Set<String> usableStations = new HashSet<>();
        stationsByCode.values().stream().filter(StationDto::active).forEach(s -> usableStations.add(lower(s.code())));
        List<StationPlan> newStations = new ArrayList<>();
        List<StationDto> activateStations = new ArrayList<>();
        for (Question q : questions.values()) {
            Answer a = byId.get(q.id());
            if (a == null || !fits(q, a, problems)) {
                continue;
            }
            if (q.type() == QuestionType.UNKNOWN_MARK && "CREATE_STATION".equals(a.action())) {
                String name = strip(a.name());
                if (name == null) {
                    problems.add(new Problem(q.id() + ".name", "„%s“: Name der Station fehlt".formatted(q.code())));
                } else if (name.length() > 100) {
                    problems.add(new Problem(q.id() + ".name", "„%s“: Name höchstens 100 Zeichen".formatted(q.code())));
                } else if (q.code().length() > 10) {
                    problems.add(new Problem(q.id(), "„%s“: Kürzel einer Station höchstens 10 Zeichen".formatted(q.code())));
                } else {
                    newStations.add(new StationPlan(q.id(), q.code(), name));
                    usableStations.add(lower(q.code()));
                }
            }
            if (q.type() == QuestionType.INACTIVE_STATION && "ACTIVATE".equals(a.action())) {
                activateStations.add(stationsByCode.get(lower(q.code())));
                usableStations.add(lower(q.code()));
            }
        }

        // codes; unknown text and colours may stand for an existing code (step D)
        List<CodePlan> newCodes = new ArrayList<>();
        Set<String> skippedCodes = new HashSet<>();
        Map<String, String> codeForText = new HashMap<>();
        Map<String, String> codeForColour = new HashMap<>();
        for (Question q : questions.values()) {
            Answer a = byId.get(q.id());
            boolean cellQuestion = q.type() == QuestionType.UNKNOWN_CODE || q.type() == QuestionType.UNKNOWN_COLOUR;
            if (!cellQuestion || a == null || !fits(q, a, problems)) {
                continue;
            }
            if ("USE_CODE".equals(a.action())) {
                String code = existingCode(home, month, q, a, problems);
                if (code != null) {
                    (q.type() == QuestionType.UNKNOWN_CODE ? codeForText : codeForColour).put(lower(q.code()), code);
                }
            } else if ("SKIP".equals(a.action())) {
                skippedCodes.add(lower(q.code()));
            } else {
                ShiftCodeRequest request = codeRequest(home, q, a, first, problems);
                if (request != null) {
                    newCodes.add(new CodePlan(q.id(), request));
                }
            }
        }

        // people
        Map<UUID, ContractDto> appContracts = contractsOn(home, first);
        List<PersonPlan> people = new ArrayList<>();
        List<SkippedPerson> skippedPeople = new ArrayList<>();
        for (PersonPreview p : preview.people()) {
            PersonPlan plan = personPlan(p, questions, byId, usableStations, appContracts, first, problems);
            if (plan == null) {
                skippedPeople.add(new SkippedPerson(p.row(), p.name()));
            } else {
                people.add(plan);
            }
        }

        Map<UUID, PersonPlan> employeeTakenBy = new HashMap<>();
        for (PersonPlan plan : people) {
            if (plan.employeeId() != null) {
                PersonPlan other = employeeTakenBy.putIfAbsent(plan.employeeId(), plan);
                if (other != null) {
                    problems.add(new Problem(plan.questionId(), "%s und %s wären dieselbe Person in der App. Bitte eine davon anders zuordnen."
                            .formatted(other.person().name(), plan.person().name())));
                }
            }
        }

        // file cells that differ from app entries: the answer of the employee the person ends up as
        Map<Integer, PersonPlan> planOfRow = new HashMap<>();
        people.forEach(plan -> planOfRow.put(plan.person().row(), plan));
        Map<List<Object>, String> conflictAnswers = new HashMap<>();
        for (Question q : questions.values()) {
            if (q.type() != QuestionType.ENTRY_CONFLICT) {
                continue;
            }
            Answer a = byId.get(q.id());
            if (a != null && !fits(q, a, problems)) {
                continue;
            }
            PersonPlan plan = planOfRow.get(q.row());
            if (plan == null || !q.conflict().employeeId().equals(plan.employeeId())) {
                continue; // skipped, created new, or matched to another candidate
            }
            if (a == null) {
                problems.add(new Problem(q.id(), subject(q) + ": Antwort fehlt"));
            } else {
                conflictAnswers.put(List.of(plan.employeeId(), q.conflict().date()), a.action());
            }
        }

        // days outside "Aktiv ab"/"Aktiv bis": the answer of the employee the person ends up as
        Map<UUID, Question> outsideOf = new HashMap<>();
        Map<UUID, String> outsideAnswers = new HashMap<>();
        for (Question q : questions.values()) {
            if (q.type() != QuestionType.OUTSIDE_DATES) {
                continue;
            }
            Answer a = byId.get(q.id());
            if (a != null && !fits(q, a, problems)) {
                continue;
            }
            PersonPlan plan = planOfRow.get(q.row());
            if (plan == null || !q.activeDates().employeeId().equals(plan.employeeId())) {
                continue; // skipped, created new, or matched to another candidate
            }
            if (a == null) {
                problems.add(new Problem(q.id(), subject(q) + ": Antwort fehlt"));
            } else {
                outsideOf.put(plan.employeeId(), q);
                outsideAnswers.put(plan.employeeId(), a.action());
            }
        }

        if (!problems.isEmpty()) {
            throw new FieldProblemsException(problems);
        }

        // ---- save ----
        if (byId.containsKey("month-exists")) {
            removeImportedMonth(home, first);
        }

        List<NewStation> createdStations = new ArrayList<>();
        for (StationPlan s : newStations) {
            StationDto created = call(s.questionId(), () -> stations.create(new StationRequest(s.code(), s.name())));
            createdStations.add(new NewStation(created.id(), created.code(), created.name()));
        }
        for (StationDto s : activateStations) {
            call("mark:" + s.code(), () -> stations.activate(s.id()));
        }
        Map<String, UUID> stationIds = new HashMap<>();
        stations.list(false).forEach(s -> stationIds.put(lower(s.code()), s.id()));

        List<NewCode> createdCodes = new ArrayList<>();
        for (CodePlan c : newCodes) {
            ShiftCodeDto created = call(c.questionId(), () -> codes.create(c.request()));
            createdCodes.add(new NewCode(created.id(), created.code()));
        }

        List<NewEmployee> createdEmployees = new ArrayList<>();
        Map<Integer, UUID> employeeOfRow = new HashMap<>();
        for (PersonPlan plan : people) {
            UUID id = plan.employeeId();
            if (plan.create()) {
                UUID station = plan.homeStationCode() == null ? null : stationIds.get(lower(plan.homeStationCode()));
                // a new person is active from the 1st of the imported month, like their contract
                EmployeeDto created = call(plan.questionId(), () -> employees.create(new EmployeeRequest(
                        plan.person().name(), plan.person().title(), plan.group(), station, null, plan.initialContract(),
                        first, null)));
                id = created.id();
                createdEmployees.add(new NewEmployee(id, created.name()));
            }
            UUID employeeId = id;
            Question outside = outsideOf.get(employeeId);
            if (outside != null && "EXTEND_DATES".equals(outsideAnswers.get(employeeId))) {
                call(outside.id(), () -> employees.extendActiveDates(employeeId,
                        outside.activeDates().firstDay(), outside.activeDates().lastDay()));
            }
            if (plan.newContract() != null) {
                call("contract:" + plan.person().row(), () -> employees.addContract(employeeId, plan.newContract()));
            }
            employeeOfRow.put(plan.person().row(), employeeId);
        }

        // the month: into the month's plan if there is one (e.g. opened in the app with Urlaub), which becomes
        // CHOSEN; else a new plan. Entries the PDL made in the app stay unless she chose the file's cell.
        UUID existing = jdbc.query("""
                        SELECT id FROM schedule WHERE home_id = ? AND month = ? AND status IN ('CHOSEN', 'PLANNING')
                        ORDER BY created_at DESC LIMIT 1""", (rs, n) -> rs.getObject("id", UUID.class), home, first)
                .stream().findFirst().orElse(null);
        UUID schedule;
        if (existing == null) {
            // a plan opened at the same moment (V16: one per month) is taken instead of failing
            schedule = jdbc.query("""
                            INSERT INTO schedule (home_id, month, status) VALUES (?, ?, 'CHOSEN')
                            ON CONFLICT (home_id, month) WHERE status IN ('CHOSEN', 'PLANNING') DO NOTHING RETURNING id""",
                            (rs, n) -> rs.getObject("id", UUID.class), home, first).stream().findFirst()
                    .orElseGet(() -> jdbc.queryForObject("""
                            UPDATE schedule SET status = 'CHOSEN'
                            WHERE home_id = ? AND month = ? AND status IN ('CHOSEN', 'PLANNING') RETURNING id""",
                            UUID.class, home, first));
        } else {
            schedule = existing;
            jdbc.update("UPDATE schedule SET status = 'CHOSEN' WHERE id = ?", schedule);
        }
        Map<List<Object>, String> appEntries = new HashMap<>();
        jdbc.query("""
                SELECT a.employee_id, a.date, c.code FROM assignment a JOIN shift_code c ON c.id = a.shift_code_id
                WHERE a.schedule_id = ? AND a.source = 'MANUAL'""", rs -> {
            appEntries.put(List.of(rs.getObject("employee_id", UUID.class), rs.getObject("date", LocalDate.class)),
                    rs.getString("code"));
        }, schedule);
        List<ImportResult.KeptAppEntry> kept = new ArrayList<>();
        Map<String, List<CodeVersion>> versions = codeVersions(home);
        List<SkippedCell> skippedCells = new ArrayList<>();
        Map<UUID, LocalDate[]> activeDates = new HashMap<>();
        jdbc.query("SELECT id, active_from, active_until FROM employee WHERE home_id = ?", rs -> {
            activeDates.put(rs.getObject("id", UUID.class), new LocalDate[] {rs.getObject("active_from", LocalDate.class),
                    rs.getObject("active_until", LocalDate.class)});
        }, home);
        List<Object[]> rows = new ArrayList<>();
        List<Object[]> markRows = new ArrayList<>();
        for (PersonPlan plan : people) {
            UUID employeeId = employeeOfRow.get(plan.person().row());
            for (DayDto day : plan.person().days()) {
                // marks that are legend codes (not stations), e.g. "PA" under the shift: saved next to the day's entry
                // (V23); a cell with only such a mark makes the first one the day's entry (coordinator choice)
                List<String> markCodes = day.marks().stream()
                        .filter(m -> !stationIds.containsKey(lower(m)) && versions.containsKey(lower(m))).toList();
                boolean markOnly = day.code() == null && day.colour() == null && !markCodes.isEmpty();
                String fileText = day.code() != null ? day.code() : day.colour() != null ? "#" + day.colour()
                        : markOnly ? markCodes.getFirst() : null;
                if (fileText == null) {
                    continue;
                }
                // the code to save: as written, the one the PDL chose for unknown text or a colour, or none (frei)
                String code = day.code() != null ? codeForText.getOrDefault(lower(day.code()), day.code())
                        : markOnly ? fileText : codeForColour.get(lower(day.colour()));
                if (markOnly) {
                    markCodes = markCodes.subList(1, markCodes.size());
                }
                boolean skippedAnswer = !markOnly && skippedCodes.contains(lower(day.code() != null ? day.code() : day.colour()));
                CodeVersion version = code == null ? null : versionOn(versions.get(lower(code)), day.date());
                // a colour was not part of the preview's date questions: outside the dates it is never saved
                boolean colourOutside = day.code() == null && !markOnly && !isActive(activeDates.get(employeeId), day.date());
                if (version == null || skippedAnswer || colourOutside
                        || isSkippedOutsideDates(outsideOf.get(employeeId), outsideAnswers.get(employeeId), day.date())) {
                    skippedCells.add(new SkippedCell(day.cell(), fileText, plan.person().name()));
                    continue;
                }
                String app = appEntries.get(List.of(employeeId, day.date()));
                if (app != null) {
                    boolean same = app.equalsIgnoreCase(code);
                    // a colour has no conflict question: the app entry stays
                    if (same || day.code() == null || !"TAKE_FILE".equals(conflictAnswers.get(List.of(employeeId, day.date())))) {
                        if (!same) {
                            kept.add(new ImportResult.KeptAppEntry(day.cell(), plan.person().name(), day.date(), app, code));
                        }
                        continue; // the app entry stays as the PDL made it
                    }
                }
                UUID station = day.marks().stream().map(m -> stationIds.get(lower(m)))
                        .filter(java.util.Objects::nonNull).findFirst().orElse(null);
                rows.add(new Object[] {home, schedule, employeeId, day.date(), version.id(), station, version.locked()});
                for (String mark : markCodes) {
                    CodeVersion markVersion = versionOn(versions.get(lower(mark)), day.date());
                    if (markVersion == null) {
                        skippedCells.add(new SkippedCell(day.cell(), mark, plan.person().name()));
                    } else if (!markVersion.id().equals(version.id())) {
                        markRows.add(new Object[] {home, schedule, employeeId, day.date(), markVersion.id(), markVersion.locked()});
                    }
                }
            }
            saveBalance(home, employeeId, first, plan.person());
        }
        // TAKE_FILE replaces the app entry of that day
        jdbc.batchUpdate("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'IMPORT')
                ON CONFLICT (schedule_id, employee_id, date) WHERE NOT mark DO UPDATE
                SET shift_code_id = EXCLUDED.shift_code_id, building_id = EXCLUDED.building_id,
                    locked = EXCLUDED.locked, source = 'IMPORT'""", rows);
        jdbc.batchUpdate("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, locked, source, mark)
                VALUES (?, ?, ?, ?, ?, ?, 'IMPORT', true)
                ON CONFLICT (schedule_id, employee_id, date, shift_code_id) WHERE mark DO UPDATE
                SET locked = EXCLUDED.locked, source = 'IMPORT'""", markRows);

        ImportResult.Created created = new ImportResult.Created(createdEmployees, createdStations, createdCodes);
        ImportResult.Skipped skipped = new ImportResult.Skipped(skippedPeople, skippedCells);
        audit.record("IMPORT", "schedule", schedule, null, Map.of("month", month.toString(),
                "assignments", rows.size(), "marks", markRows.size(), "keptAppEntries", kept.size(), "created", created, "skipped", skipped));

        List<ImportResult.PreferenceSuggestion> suggestions = learnPreferences(home);
        // the whole month, the kept app entries included
        List<RuleCheckRequest.Entry> entries = jdbc.query(
                "SELECT employee_id, date, shift_code_id, building_id FROM assignment WHERE schedule_id = ?",
                (rs, n) -> new RuleCheckRequest.Entry(rs.getObject("employee_id", UUID.class), rs.getObject("date", LocalDate.class),
                        rs.getObject("shift_code_id", UUID.class), rs.getObject("building_id", UUID.class)), schedule);
        RuleCheckResponse check = ruleCheck.check(new RuleCheckRequest(first, month.atEndOfMonth(), entries));
        return new ImportResult(schedule, month.toString(), created, skipped, kept, suggestions, check,
                rememberLayout(home, layout, preview, fileName));
    }

    /**
     * Step C: the layout the PDL showed is remembered for the next file of the same kind (saved automatically with
     * a default name); a saved layout the app read the file with is marked as used. Null if the app read the file
     * itself.
     */
    private ImportResult.LayoutSaved rememberLayout(UUID home, LayoutDto layout, ImportPreview preview, String fileName) {
        if (layout != null) {
            ImportLayoutStore.Remembered remembered = layouts.remember(home, layout, fileName);
            return new ImportResult.LayoutSaved(remembered.id(), remembered.name(), remembered.created());
        }
        if (preview.savedLayout() != null) {
            layouts.used(preview.savedLayout().id());
            return new ImportResult.LayoutSaved(preview.savedLayout().id(), preview.savedLayout().name(), false);
        }
        return null;
    }

    // ---- "kann nur" / "lieber" ----

    /**
     * Recalculates the suggestions of every employee from all imported months (user decision 2026-11-27),
     * with the PDL's setting valid today. Confirmed rows stay; unconfirmed ones are replaced or removed.
     */
    private List<ImportResult.PreferenceSuggestion> learnPreferences(UUID home) {
        LearningSettings settings = learning.validOn(home, LocalDate.now());
        if (!settings.active()) {
            return List.of();
        }
        PreferenceLearner learner = new PreferenceLearner(settings.onlyPercent(), settings.likesPercent(), settings.minShifts());
        Map<UUID, Map<ShiftKind, Integer>> counts = new HashMap<>();
        jdbc.query("""
                SELECT a.employee_id, s.category, count(*) AS n
                FROM assignment a JOIN shift_code s ON s.id = a.shift_code_id
                WHERE a.home_id = ? AND a.source = 'IMPORT' AND s.category IN ('FRUEH', 'SPAET', 'NACHT', 'GETEILT')
                GROUP BY a.employee_id, s.category""", rs -> {
            counts.computeIfAbsent(rs.getObject("employee_id", UUID.class), id -> new EnumMap<>(ShiftKind.class))
                    .put(ShiftKind.valueOf(rs.getString("category")), rs.getInt("n"));
        }, home);

        List<ImportResult.PreferenceSuggestion> result = new ArrayList<>();
        for (UUID employee : jdbc.queryForList("SELECT id FROM employee WHERE home_id = ? ORDER BY name", UUID.class, home)) {
            PreferenceLearner.Suggestion s = learner.learn(counts.getOrDefault(employee, Map.of()));
            ShiftPreferenceService.Learned learned = s == null ? null : new ShiftPreferenceService.Learned(s.type(), s.shifts());
            for (ShiftPreferenceService.Written w : preferences.applyLearned(employee, learned)) {
                result.add(new ImportResult.PreferenceSuggestion(employee, w.preference().name(), w.type().name(),
                        w.preference().shifts().stream().map(Enum::name).toList(), s.percent(), s.shiftCount()));
            }
        }
        return result;
    }

    // ---- answers ----

    /** One answer per id. An id the fresh read does not ask about: the file or the data changed (409). */
    private static Map<String, Answer> answersById(ImportAnswers answers, Map<String, Question> questions,
                                                   List<Problem> problems) {
        Map<String, Answer> result = new LinkedHashMap<>();
        for (Answer a : answers.answers()) {
            if (a == null || a.questionId() == null || a.questionId().isBlank()) {
                problems.add(new Problem("answers", "Eine Antwort hat keine Frage (questionId fehlt)"));
                continue;
            }
            if (!questions.containsKey(a.questionId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Die Datei oder die Daten haben sich seit der Vorschau geändert. Bitte Vorschau neu laden.");
            }
            if (result.putIfAbsent(a.questionId(), a) != null) {
                problems.add(new Problem(a.questionId(), subject(questions.get(a.questionId())) + ": zwei Antworten"));
            }
        }
        return result;
    }

    /** The action fits the question type. */
    private static boolean fits(Question q, Answer a, List<Problem> problems) {
        List<String> allowed = ACTIONS.getOrDefault(q.type(), List.of());
        if (a.action() == null || !allowed.contains(a.action())) {
            problems.add(new Problem(q.id(), "%s: Antwort „%s“ passt nicht. Erlaubt: %s".formatted(subject(q),
                    a.action() == null ? "" : a.action(), String.join(", ", allowed))));
            return false;
        }
        return true;
    }

    /** "Aktiv ab"/"Aktiv bis" (bis null = open) include the day. */
    private static boolean isActive(LocalDate[] dates, LocalDate day) {
        return dates != null && !day.isBefore(dates[0]) && (dates[1] == null || !day.isAfter(dates[1]));
    }

    /**
     * USE_CODE: the code the PDL chose, as written in the legend, if the home has it usable in the month; else a
     * problem at the question (field "<id>.code") and null.
     */
    private String existingCode(UUID home, YearMonth month, Question q, Answer a, List<Problem> problems) {
        String wanted = strip(a.code());
        if (wanted == null) {
            problems.add(new Problem(q.id() + ".code", subject(q) + ": bitte einen Dienstcode wählen"));
            return null;
        }
        String found = jdbc.query("""
                        SELECT code FROM shift_code WHERE home_id = ? AND lower(code) = lower(?) AND active
                          AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?) LIMIT 1""",
                (rs, n) -> rs.getString("code"), home, wanted, month.atEndOfMonth(), month.atDay(1))
                .stream().findFirst().orElse(null);
        if (found == null) {
            problems.add(new Problem(q.id() + ".code", "%s: „%s“ gibt es in der Legende für %02d/%d nicht"
                    .formatted(subject(q), wanted, month.getMonthValue(), month.getYear())));
        }
        return found;
    }

    /** SKIP_SHIFTS: a day outside the employee's dates as the preview saw them. */
    private static boolean isSkippedOutsideDates(Question outside, String action, LocalDate day) {
        if (outside == null || !"SKIP_SHIFTS".equals(action)) {
            return false;
        }
        ImportPreview.ActiveDates d = outside.activeDates();
        return day.isBefore(d.activeFrom()) || (d.activeUntil() != null && day.isAfter(d.activeUntil()));
    }

    /** null = person is skipped. */
    private PersonPlan personPlan(PersonPreview p, Map<String, Question> questions, Map<String, Answer> byId,
                                  Set<String> usableStations, Map<UUID, ContractDto> appContracts, LocalDate first,
                                  List<Problem> problems) {
        String personId = "person:" + p.row();
        String contractId = "contract:" + p.row();
        Question personQ = questions.get(personId);
        Answer personA = byId.get(personId);
        if (personQ != null && (personA == null || !fits(personQ, personA, problems))) {
            return null; // a missing answer is already reported in the first pass
        }
        String action = personA == null ? null : personA.action();
        if ("SKIP".equals(action)) {
            return null;
        }

        ContractDto fromFile = p.contract();
        if ("CREATE".equals(action)) {
            QualificationGroup group = group(personId, p.name(), personA.group(), problems);
            String station = strip(personA.homeStationCode());
            if (station != null && !usableStations.contains(lower(station))) {
                problems.add(new Problem(personId + ".homeStationCode",
                        "%s: Station „%s“ gibt es nicht oder sie ist deaktiviert".formatted(p.name(), station)));
            }
            ContractRequest initial = fromFile != null ? fileContract(p, first)
                    : contractAnswer(questions.get(contractId), byId.get(contractId), p, first, problems);
            return new PersonPlan(p, null, true, group, station, initial, null, personId);
        }

        // an existing employee: KNOWN, or MATCH on a similar one
        UUID employeeId;
        boolean appHasContract;
        ContractRequest newContract = null;
        if ("MATCH".equals(action)) {
            Candidate candidate = candidate(personQ, personA, problems);
            if (candidate == null) {
                return null;
            }
            employeeId = candidate.employeeId();
            // "activate" is no longer read (retired 2026-11-30): days outside the dates are asked by OUTSIDE_DATES
            appHasContract = candidate.contract() != null;
            if (candidate.contractDiffers()) {
                if (personA.contract() == null || !List.of("TAKE_FILE", "KEEP").contains(personA.contract())) {
                    problems.add(new Problem(personId + ".contract",
                            "%s: Vertrag aus der Datei übernehmen oder behalten (TAKE_FILE oder KEEP)?".formatted(p.name())));
                    return null;
                }
                if ("TAKE_FILE".equals(personA.contract())) {
                    newContract = fileContract(p, first);
                }
            }
        } else {
            employeeId = p.employeeId();
            appHasContract = appContracts.containsKey(employeeId);
            Question changed = questions.get(contractId);
            if (changed != null && changed.type() == QuestionType.CONTRACT_CHANGED) {
                Answer a = byId.get(contractId);
                if (a == null) {
                    problems.add(new Problem(contractId, changed.name() + ": Antwort fehlt"));
                } else if (fits(changed, a, problems) && "TAKE_FILE".equals(a.action())) {
                    newContract = fileContract(p, first);
                }
            }
        }
        if (!appHasContract) {
            newContract = fromFile != null ? fileContract(p, first)
                    : contractAnswer(questions.get(contractId), byId.get(contractId), p, first, problems);
        }
        return new PersonPlan(p, employeeId, false, null, null, null, newContract, personId);
    }

    private static Candidate candidate(Question q, Answer a, List<Problem> problems) {
        String id = strip(a.employeeId());
        Candidate found = q.candidates() == null || id == null ? null
                : q.candidates().stream().filter(c -> c.employeeId().toString().equalsIgnoreCase(id)).findFirst().orElse(null);
        if (found == null) {
            problems.add(new Problem(q.id() + ".employeeId",
                    "%s: Bitte eine der vorgeschlagenen Personen wählen".formatted(q.name())));
        }
        return found;
    }

    private static QualificationGroup group(String questionId, String name, String value, List<Problem> problems) {
        if (strip(value) == null) {
            return null; // "Gruppe fehlt", set later by the PDL
        }
        try {
            return QualificationGroup.valueOf(value.strip());
        } catch (IllegalArgumentException e) {
            problems.add(new Problem(questionId + ".group", "%s: Gruppe „%s“ gibt es nicht. Erlaubt: %s".formatted(name, value,
                    Arrays.stream(QualificationGroup.values()).map(Enum::name).collect(Collectors.joining(", ")))));
            return null;
        }
    }

    /** The file's contract: named as written, from the 1st of the month. */
    private static ContractRequest fileContract(PersonPreview p, LocalDate first) {
        String name = p.contractText().strip();
        return new ContractRequest(name.length() > 100 ? name.substring(0, 100) : name, p.contract().hours(),
                ContractRequest.Period.valueOf(p.contract().period()), first);
    }

    /** Answer to CONTRACT_MISSING: SET = hours from the PDL, LATER = none ("Vertrag fehlt"). */
    private static ContractRequest contractAnswer(Question q, Answer a, PersonPreview p, LocalDate first,
                                                  List<Problem> problems) {
        if (q == null) {
            return null;
        }
        if (a == null) {
            problems.add(new Problem(q.id(), p.name() + ": Antwort fehlt"));
            return null;
        }
        if (!fits(q, a, problems) || "LATER".equals(a.action())) {
            return null;
        }
        String hours = strip(a.hours());
        boolean ok = true;
        if (hours == null || !hours.matches(HOURS) || new BigDecimal(hours).signum() <= 0) {
            problems.add(new Problem(q.id() + ".hours", "%s: Stunden wie geschrieben, größer als 0, z. B. 38.50".formatted(p.name())));
            ok = false;
        }
        if (!"WOCHE".equals(a.period()) && !"JAHR".equals(a.period())) {
            problems.add(new Problem(q.id() + ".period", "%s: Zeitraum WOCHE oder JAHR".formatted(p.name())));
            ok = false;
        }
        if (!ok) {
            return null;
        }
        String text = new BigDecimal(hours).setScale(2).toPlainString().replace('.', ',')
                + ("WOCHE".equals(a.period()) ? " Std./Woche" : " Std./Jahr");
        return new ContractRequest(text, hours, ContractRequest.Period.valueOf(a.period()), first);
    }

    /** DEFINE: the code as on the Dienstcodes page; "who may work it" and station not set yet. */
    private ShiftCodeRequest codeRequest(UUID home, Question q, Answer a, LocalDate first, List<Problem> problems) {
        String id = q.id();
        String c = q.code();
        int before = problems.size();
        String label = strip(a.label());
        if (label == null) {
            problems.add(new Problem(id + ".label", "Dienstcode „%s“: Bezeichnung fehlt".formatted(c)));
        } else if (label.length() > 100) {
            problems.add(new Problem(id + ".label", "Dienstcode „%s“: Bezeichnung höchstens 100 Zeichen".formatted(c)));
        }
        ShiftCategory category = null;
        try {
            category = a.category() == null ? null : ShiftCategory.valueOf(a.category());
        } catch (IllegalArgumentException e) {
            // reported below
        }
        if (category == null) {
            problems.add(new Problem(id + ".category", "Dienstcode „%s“: Art fehlt. Erlaubt: %s".formatted(c,
                    Arrays.stream(ShiftCategory.values()).map(Enum::name).collect(Collectors.joining(", ")))));
        }
        LocalTime start = time(id, "start", c, a.start(), problems);
        LocalTime end = time(id, "end", c, a.end(), problems);
        LocalTime start2 = time(id, "start2", c, a.start2(), problems);
        LocalTime end2 = time(id, "end2", c, a.end2(), problems);
        if ((start == null) != (end == null)) {
            problems.add(new Problem(id + ".end", "Dienstcode „%s“: Beginn und Ende gehören zusammen".formatted(c)));
        }
        if ((start2 == null) != (end2 == null) || start2 != null && start == null) {
            problems.add(new Problem(id + ".end2", "Dienstcode „%s“: zweiter Zeitraum braucht Beginn und Ende und den ersten Zeitraum".formatted(c)));
        }
        String hours = strip(a.hours());
        if (hours != null && !hours.matches(CODE_HOURS)) {
            problems.add(new Problem(id + ".hours", "Dienstcode „%s“: Stunden wie in der Legende, z. B. 7.00".formatted(c)));
        }
        if (a.breakMinutes() != null && a.breakMinutes() < 0) {
            problems.add(new Problem(id + ".breakMinutes", "Dienstcode „%s“: Pause darf nicht negativ sein".formatted(c)));
        }
        if (a.blocksDay() == null) {
            problems.add(new Problem(id + ".blocksDay", "Dienstcode „%s“: „Ganzer Tag – kein Dienst daneben“ ja oder nein?".formatted(c)));
        }
        if (c.length() > 20) {
            problems.add(new Problem(id, "Dienstcode „%s“: Kürzel höchstens 20 Zeichen".formatted(c)));
        }
        Boolean taken = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM shift_code WHERE home_id = ? AND lower(code) = lower(?) AND valid_from = ?)""",
                Boolean.class, home, c, first);
        if (Boolean.TRUE.equals(taken)) {
            problems.add(new Problem(id, "Dienstcode „%s“ hat schon eine Version ab dem 1. des Monats. Bitte auf der Seite Dienstcodes ändern.".formatted(c)));
        }
        if (problems.size() > before) {
            return null;
        }
        return new ShiftCodeRequest(c, label, category, start, end, start2, end2, a.breakMinutes(), hours,
                a.countsForCare(), null, null, null, a.blocksDay(), first);
    }

    private static LocalTime time(String id, String field, String code, String value, List<Problem> problems) {
        String v = strip(value);
        if (v == null) {
            return null;
        }
        try {
            return LocalTime.parse(v);
        } catch (DateTimeParseException e) {
            problems.add(new Problem(id + "." + field, "Dienstcode „%s“: Uhrzeit „%s“ bitte als HH:MM, z. B. 06:15".formatted(code, v)));
            return null;
        }
    }

    // ---- saving ----

    /** A service of another module refused: show its message at the question. */
    private static <T> T call(String questionId, Supplier<T> action) {
        try {
            return action.get();
        } catch (FieldProblemException e) {
            throw new FieldProblemException(questionId, e.fieldMessage());
        } catch (ResponseStatusException e) {
            throw new FieldProblemException(questionId, e.getReason() == null ? "Nicht möglich" : e.getReason());
        }
    }

    /**
     * "Ersetzen": the month's imported entries and balances go; entries the PDL made in the app (MANUAL) stay.
     * Plans of the month left without any entry are removed (the import then starts a new one).
     */
    private void removeImportedMonth(UUID home, LocalDate first) {
        jdbc.update("""
                DELETE FROM assignment a USING schedule s
                WHERE a.schedule_id = s.id AND s.home_id = ? AND s.month = ? AND a.source <> 'MANUAL'""", home, first);
        jdbc.update("""
                DELETE FROM schedule s WHERE s.home_id = ? AND s.month = ?
                  AND NOT EXISTS (SELECT 1 FROM assignment a WHERE a.schedule_id = s.id)""", home, first);
        jdbc.update("DELETE FROM month_balance WHERE home_id = ? AND month = ?", home, first);
    }

    /** Soll, Ist, Saldo and Saldo VM as read (never calculated). Only when Soll, Ist and Saldo are in the file. */
    private void saveBalance(UUID home, UUID employeeId, LocalDate first, PersonPreview p) {
        if (p.soll() == null || p.ist() == null || p.saldo() == null) {
            return;
        }
        jdbc.update("""
                INSERT INTO month_balance (home_id, employee_id, month, soll_hours, ist_hours, saldo, saldo_vm)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (employee_id, month) DO UPDATE
                SET soll_hours = EXCLUDED.soll_hours, ist_hours = EXCLUDED.ist_hours, saldo = EXCLUDED.saldo,
                    saldo_vm = EXCLUDED.saldo_vm""",
                home, employeeId, first, p.soll(), p.ist(), p.saldo(), p.saldoVm());
    }

    private record CodeVersion(UUID id, LocalDate validFrom, LocalDate validTo, boolean locked) {
    }

    /** Active versions per code (lower case). */
    private Map<String, List<CodeVersion>> codeVersions(UUID home) {
        Map<String, List<CodeVersion>> result = new HashMap<>();
        jdbc.query("SELECT id, code, valid_from, valid_to, locked FROM shift_code WHERE home_id = ? AND active", rs -> {
            result.computeIfAbsent(lower(rs.getString("code")), k -> new ArrayList<>()).add(new CodeVersion(
                    rs.getObject("id", UUID.class), rs.getObject("valid_from", LocalDate.class),
                    rs.getObject("valid_to", LocalDate.class), rs.getBoolean("locked")));
        }, home);
        return result;
    }

    private static CodeVersion versionOn(List<CodeVersion> versions, LocalDate day) {
        if (versions == null) {
            return null;
        }
        return versions.stream()
                .filter(v -> !v.validFrom().isAfter(day) && (v.validTo() == null || !v.validTo().isBefore(day)))
                .findFirst().orElse(null);
    }

    private Map<UUID, ContractDto> contractsOn(UUID home, LocalDate day) {
        Map<UUID, ContractDto> result = new HashMap<>();
        jdbc.query("""
                SELECT employee_id, hours, period FROM contract
                WHERE home_id = ? AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)""", rs -> {
            result.put(rs.getObject("employee_id", UUID.class),
                    new ContractDto(rs.getBigDecimal("hours").toPlainString(), rs.getString("period")));
        }, home, day, day);
        return result;
    }

    // ---- text ----

    private static String subject(Question q) {
        return switch (q.type()) {
            case UNKNOWN_CODE -> "Dienstcode „%s“".formatted(q.code());
            case UNKNOWN_COLOUR -> "Farbe #%s".formatted(q.code());
            case UNKNOWN_MARK, INACTIVE_STATION -> "„%s“".formatted(q.code());
            case MONTH_EXISTS, MONTH_MISSING -> "Monat";
            case OUTSIDE_DATES -> q.activeDates().employeeName();
            case ENTRY_CONFLICT -> "%s am %02d.%02d.%d".formatted(q.conflict().employeeName(), q.conflict().date().getDayOfMonth(),
                    q.conflict().date().getMonthValue(), q.conflict().date().getYear());
            default -> q.name();
        };
    }

    private static String lower(String s) {
        return s.toLowerCase(Locale.GERMAN);
    }

    private static String strip(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
