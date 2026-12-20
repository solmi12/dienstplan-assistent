package de.dienstplan.importer;

import java.io.IOException;
import java.io.InputStream;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.importer.ImportPreview.Candidate;
import de.dienstplan.importer.ImportPreview.ContractDto;
import de.dienstplan.importer.ImportPreview.DayDto;
import de.dienstplan.importer.ImportPreview.Match;
import de.dienstplan.importer.ImportPreview.PersonPreview;
import de.dienstplan.importer.ImportPreview.ProblemDto;
import de.dienstplan.importer.ImportPreview.Question;
import de.dienstplan.importer.ImportPreview.QuestionType;
import de.dienstplan.importer.ImportPreview.SheetPreview;
import de.dienstplan.importer.ImportedMonth.Contract;
import de.dienstplan.importer.ImportedMonth.Day;
import de.dienstplan.importer.ImportedMonth.Person;
import de.dienstplan.importer.NameMatcher.Known;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;
import de.dienstplan.web.FieldProblemsException;

/**
 * Reads an uploaded plan and compares it with the current home (plain SQL, row-level security applies).
 * Saves nothing. Every gap becomes a question for the PDL; nothing is guessed (no group from the title,
 * no hours for an unknown code).
 */
@Service
class ImportPreviewService {

    private static final List<String> MONTH_NAMES = List.of("Januar", "Februar", "März", "April", "Mai", "Juni",
            "Juli", "August", "September", "Oktober", "November", "Dezember");

    private final JdbcTemplate jdbc;
    private final StandardLayoutReader reader = new StandardLayoutReader();
    private final ImportLayoutStore layouts;
    private final PlanPictureReader pictureReader;
    private final AgentPlanReader agentReader;
    private final PictureReadings readings;

    /**
     * @param reader "agents" (legend, people, grid agents + checker, decision 2026-12-17) or "plan" (the one-call
     *               reader: fewer AI calls, e.g. when the free tier is busy); dienstplan.ai.reader
     */
    ImportPreviewService(JdbcTemplate jdbc, ImportLayoutStore layouts, PlanVision vision, PictureReadings readings,
                         @Value("${dienstplan.ai.reader:agents}") String reader) {
        this.jdbc = jdbc;
        this.layouts = layouts;
        this.pictureReader = "plan".equalsIgnoreCase(reader.strip()) ? new PlanPictureReader(vision) : null;
        this.agentReader = pictureReader == null ? new AgentPlanReader(vision) : null;
        this.readings = readings;
    }

    /**
     * @param monthIfMissing the PDL's answer to MONTH_MISSING, else null
     * @param layout         the PDL's answer to LAYOUT_MISSING (or a correction of the layout the app found), else
     *                       null; 400 (field "layout.…") if it is incomplete
     */
    public ImportPreview preview(InputStream file, YearMonth monthIfMissing, LayoutDto layout) throws IOException {
        return preview(file, monthIfMissing, layout, null);
    }

    /**
     * Same, and the preview's sheet shows {@code showSheet} (the PDL looks at another sheet before showing the
     * layout; the reading itself is not changed). Ignored with a layout (its sheet is shown) and when the file has
     * no such sheet (400 field "sheet").
     */
    @Transactional(readOnly = true)
    public ImportPreview preview(InputStream file, YearMonth monthIfMissing, LayoutDto layout, String showSheet)
            throws IOException {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        if (layout != null && !layout.problems().isEmpty()) {
            throw new FieldProblemsException(layout.problems());
        }
        List<ImportLayoutStore.Saved> saved = layout == null ? layouts.all(home) : List.of();
        StandardLayoutReader.Reading reading = reader.read(file, monthIfMissing, layout,
                saved.stream().map(ImportLayoutStore.Saved::layout).toList());
        ImportPreview.SavedLayout savedLayout = reading.savedIndex() < 0 ? null
                : new ImportPreview.SavedLayout(saved.get(reading.savedIndex()).id(), saved.get(reading.savedIndex()).name());
        ImportedMonth read = reading.month();
        List<ProblemDto> problems = read.problems().stream()
                .map(p -> new ProblemDto(p.level().name(), p.cell(), p.message())).toList();
        LayoutDto usedLayout = reading.layout() == null ? null : LayoutDto.of(reading.layout());
        SheetGrid shown = reading.grid();
        if (layout == null && showSheet != null && !showSheet.isBlank() && reading.grid() != null) {
            shown = reading.sheet(showSheet.strip());
            if (shown == null) {
                throw new FieldProblemException("sheet",
                        "Tabellenblatt „%s“ gibt es in der Datei nicht".formatted(showSheet.strip()));
            }
        }
        SheetPreview sheet = sheetPreview(shown, reading.sheetNames());
        boolean monthMissing = read.problems().stream()
                .anyMatch(p -> StandardLayoutReader.MONTH_NOT_FOUND.equals(p.message()));
        // the file is an Excel, but the app could not read it as it understood it: the PDL shows where things are
        boolean layoutMissing = sheet != null && !monthMissing && read.hasErrors();
        return compare(home, read, problems, monthMissing, layoutMissing, usedLayout, sheet, savedLayout);
    }

    /**
     * Photos / PDF of one plan: the AI reads them once (outside any transaction: it may take a minute), the reading
     * is kept for the import (readingId), then the same comparison as for an Excel.
     */
    public ImportPreview previewPictures(List<PlanVision.Picture> pictures, YearMonth monthIfMissing) {
        UUID home = home();
        PictureReading outcome = pictureReader != null
                ? pictureReader.look(pictures, jdbc.queryForList(
                        "SELECT DISTINCT code FROM shift_code WHERE home_id = ? AND active ORDER BY code", String.class, home))
                : agentReader.look(pictures, homeCodes(home));
        UUID id = readings.keep(home, outcome);
        return previewReading(id, monthIfMissing);
    }

    /** The kept reading again (the PDL's answer to the month, or the import): the AI is not asked again. */
    public ImportPreview previewReading(UUID readingId, YearMonth monthIfMissing) {
        UUID home = home();
        PictureReading outcome = readings.get(home, readingId).orElseThrow(() -> new FieldProblemException(
                "readingId", "Die gelesenen Bilder sind nicht mehr da – bitte die Bilder noch einmal hochladen"));
        ImportedMonth read = outcome.month(monthIfMissing);
        List<ProblemDto> problems = read.problems().stream()
                .map(p -> new ProblemDto(p.level().name(), p.cell(), p.message())).toList();
        boolean monthMissing = read.problems().stream()
                .anyMatch(p -> StandardLayoutReader.MONTH_NOT_FOUND.equals(p.message()));
        ImportPreview preview = compare(home, read, problems, monthMissing, false, null, null, null).withReadingId(readingId);
        return outcome.legendCodes().isEmpty() ? preview : withLegendCodes(home, preview, outcome.legendCodes(),
                readings.rejected(home, readingId));
    }

    /**
     * The home's active codes with the hours of their latest version, for the agents and the checker. Never Urlaub:
     * Urlaub is recognised from the document's legend (user 2026-12-20, home codes holiday = false).
     */
    private Map<String, PlanChecker.HomeCode> homeCodes(UUID home) {
        Map<String, PlanChecker.HomeCode> codes = new LinkedHashMap<>();
        jdbc.query("""
                SELECT DISTINCT ON (code) code, hours FROM shift_code WHERE home_id = ? AND active
                ORDER BY code, valid_from DESC""", rs -> {
            codes.put(rs.getString("code"), new PlanChecker.HomeCode(rs.getBigDecimal("hours"), false));
        }, home);
        return codes;
    }

    /**
     * The codes the AI found in the legend, checked (decision 2026-12-15 (2)): only for codes with an UNKNOWN_CODE
     * question, never for a code the home has in any version. No legend = no suggestions, only the questions.
     */
    private ImportPreview withLegendCodes(UUID home, ImportPreview preview, List<PlanPictureReader.LegendCode> found,
                                          Set<String> rejected) {
        Set<String> unknown = new HashSet<>();
        preview.questions().stream().filter(q -> q.type() == QuestionType.UNKNOWN_CODE).forEach(q -> unknown.add(q.code()));
        if (unknown.isEmpty()) {
            return preview;
        }
        Set<String> existing = new HashSet<>(jdbc.queryForList(
                "SELECT DISTINCT code FROM shift_code WHERE home_id = ?", String.class, home));
        LegendCodeCheck.Result checked = LegendCodeCheck.check(found, unknown, existing, rejected);
        return preview.withCodeSuggestions(
                checked.suggestions().stream().map(s -> new ImportPreview.CodeSuggestion(s.code(), s.name(), s.kind(),
                        s.category() == null ? null : s.category().name(), s.start(), s.end(), s.hours(),
                        s.blocksDay(), s.night(), s.legendText())).toList(),
                checked.warnings().stream().map(w -> new ProblemDto("WARNING", null, w)).toList());
    }

    /** The kept reading, or 400 field readingId (gone after 2 hours or a restart). */
    PictureReading keptReading(UUID readingId) {
        return readings.get(home(), readingId).orElseThrow(() -> new FieldProblemException(
                "readingId", "Die gelesenen Bilder sind nicht mehr da – bitte die Bilder noch einmal hochladen"));
    }

    /** Remembers that the PDL rejected these legend suggestions of the reading. */
    void rejectSuggestions(UUID readingId, List<String> codes) {
        keptReading(readingId);
        readings.reject(home(), readingId, codes);
    }

    /** Forgets a reading once it is imported. */
    void forgetReading(UUID readingId) {
        readings.forget(home(), readingId);
    }

    private static UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
    }

    /** What was read compared with the home: the people, the questions for the PDL. */
    private ImportPreview compare(UUID home, ImportedMonth read, List<ProblemDto> problems, boolean monthMissing,
                                  boolean layoutMissing, LayoutDto usedLayout, SheetPreview sheet,
                                  ImportPreview.SavedLayout savedLayout) {
        if (read.month() == null) {
            List<Question> questions = new ArrayList<>();
            if (monthMissing) {
                questions.add(question("month", QuestionType.MONTH_MISSING,
                        "In der Datei steht kein Monat. Welcher Monat ist das?"));
            }
            if (layoutMissing) {
                questions.add(layoutQuestion());
            }
            return new ImportPreview(null, List.of(), List.of(), questions, problems, false, usedLayout, sheet,
                    savedLayout);
        }

        YearMonth month = read.month();
        List<Question> questions = new ArrayList<>();
        if (layoutMissing) {
            questions.add(layoutQuestion());
        }
        if (monthImportedBefore(home, month)) {
            questions.add(new Question("month-exists", QuestionType.MONTH_EXISTS,
                    "%s wurde schon importiert. Ersetzen?".formatted(monthName(month)),
                    null, null, null, null, null, null, null, null, null));
        }

        NameMatcher names = new NameMatcher(employees(home));
        Map<UUID, ContractDto> contracts = contractsOn(home, month.atDay(1));
        List<PersonPreview> people = new ArrayList<>();
        Map<UUID, Map<LocalDate, AppEntry>> appEntries = appEntries(home, month);
        for (Person person : read.people()) {
            NameMatcher.Match match = names.match(person.name());
            people.add(person(person, match, contracts, questions));
            conflictQuestions(person, match, appEntries, questions);
            outsideDatesQuestions(person, match, questions);
        }
        codeQuestions(home, month, read.people(), questions);

        return new ImportPreview(month.toString(), read.holidays(), people, questions, problems, !read.hasErrors(),
                usedLayout, sheet, savedLayout);
    }

    private static Question layoutQuestion() {
        return question("layout", QuestionType.LAYOUT_MISSING,
                "Der Aufbau der Datei wurde nicht verstanden. Bitte zeigen, wo die Namen, die Tage und die Dienste stehen.");
    }

    /** The top of the sheet that was read, trailing empty cells left out; null if the file is no Excel. */
    static SheetPreview sheetPreview(SheetGrid grid, List<String> sheetNames) {
        if (grid == null) {
            return null;
        }
        List<List<String>> rows = new ArrayList<>();
        for (int r = 0; r <= Math.min(grid.lastRow(), SheetPreview.MAX_ROWS - 1); r++) {
            List<String> row = new ArrayList<>();
            int width = Math.min(grid.width(r), SheetPreview.MAX_COLUMNS);
            for (int c = 0; c < width; c++) {
                row.add(grid.text(r, c));
            }
            while (!row.isEmpty() && row.getLast().isEmpty()) {
                row.removeLast();
            }
            rows.add(row);
        }
        return new SheetPreview(grid.name(), sheetNames, grid.lastRow() + 1, rows);
    }

    // ---- people ----

    private PersonPreview person(Person p, NameMatcher.Match match, Map<UUID, ContractDto> contracts,
                                 List<Question> questions) {
        ContractDto fromFile = p.contract() == null ? null : contract(p.contract());
        String key = String.valueOf(p.row());
        Match kind;
        UUID employeeId = null;
        switch (match.kind()) {
            case SAME -> {
                Known known = match.candidates().getFirst();
                kind = Match.KNOWN;
                employeeId = known.id();
                ContractDto current = contracts.get(known.id());
                if (fromFile != null && current != null && !sameContract(current, fromFile)) {
                    questions.add(new Question("contract:" + key, QuestionType.CONTRACT_CHANGED,
                            "%s: In der App steht %s, in der Datei %s. Datei übernehmen?"
                                    .formatted(p.name(), german(current), p.contractText()),
                            p.row(), p.name(), null, null, p.contractText(), current, null, null, null));
                }
            }
            case SIMILAR -> {
                kind = Match.SIMILAR;
                String others = String.join(" oder ", match.candidates().stream().map(Known::name).toList());
                questions.add(new Question("person:" + key, QuestionType.SIMILAR_PERSON,
                        "Ist „%s“ dieselbe Person wie %s? Sonst wird sie neu angelegt.".formatted(p.name(), others),
                        p.row(), p.name(), p.title(), candidates(match, contracts, fromFile), null, null, null, null, null));
            }
            default -> {
                kind = Match.NEW;
                questions.add(new Question("person:" + key, QuestionType.NEW_PERSON,
                        "Neue Person „%s“%s: anlegen? Bitte die Gruppe wählen (Fachkraft, Helfer, …) oder später festlegen."
                                .formatted(p.name(), p.title() == null ? "" : " (" + p.title() + ")"),
                        p.row(), p.name(), p.title(), null, null, null, null, null, null));
            }
        }
        boolean needsContract = fromFile == null && (employeeId == null || !contracts.containsKey(employeeId));
        if (needsContract) {
            questions.add(new Question("contract:" + key, QuestionType.CONTRACT_MISSING,
                    (p.contractText() == null
                            ? "%s: Vertragsstunden fehlen in der Datei. Wie viele Stunden pro Woche oder Jahr?"
                            : "%s: Vertrag „" + p.contractText() + "“ nicht verstanden. Wie viele Stunden pro Woche oder Jahr?")
                            .formatted(p.name()),
                    p.row(), p.name(), null, null, p.contractText(), null, null, null, null));
        }
        List<DayDto> days = p.days().stream().map(d -> new DayDto(d.date(), d.code(), d.marks(), d.cell(), d.colour())).toList();
        return new PersonPreview(p.row(), p.name(), p.title(), p.contractText(), fromFile, p.soll(), p.saldoVm(),
                p.ist(), p.saldo(), kind, employeeId, days);
    }

    private static List<Candidate> candidates(NameMatcher.Match match, Map<UUID, ContractDto> contracts,
                                              ContractDto fromFile) {
        return match.candidates().stream().map(k -> {
            ContractDto current = contracts.get(k.id());
            boolean differs = fromFile != null && current != null && !sameContract(current, fromFile);
            return new Candidate(k.id(), k.name(), k.isActiveOn(LocalDate.now()), k.activeFrom(), k.activeUntil(),
                    current, differs);
        }).toList();
    }

    // ---- codes and marks ----

    /** Codes must be in the legend for this month; marks must be a station or a code. */
    private void codeQuestions(UUID home, YearMonth month, List<Person> people, List<Question> questions) {
        Set<String> activeCodes = new HashSet<>();
        Set<String> retiredCodes = new HashSet<>();
        jdbc.query("""
                SELECT code, bool_or(active AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)) AS usable
                FROM shift_code WHERE home_id = ? GROUP BY code""", rs -> {
            (rs.getBoolean("usable") ? activeCodes : retiredCodes).add(rs.getString("code").toLowerCase(Locale.GERMAN));
        }, month.atEndOfMonth(), month.atDay(1), home);
        Map<String, Boolean> stations = new HashMap<>();
        jdbc.query("SELECT code, active FROM building WHERE home_id = ?",
                rs -> {
                    stations.merge(rs.getString("code").toLowerCase(Locale.GERMAN), rs.getBoolean("active"), Boolean::logicalOr);
                }, home);

        Map<String, List<String>> unknownCodes = new LinkedHashMap<>();
        Map<String, List<String>> colours = new LinkedHashMap<>();
        Map<String, List<String>> unknownMarks = new LinkedHashMap<>();
        Map<String, List<String>> inactiveStations = new LinkedHashMap<>();
        for (Person person : people) {
            for (Day day : person.days()) {
                if (day.code() != null && !activeCodes.contains(day.code().toLowerCase(Locale.GERMAN))) {
                    unknownCodes.computeIfAbsent(day.code(), c -> new ArrayList<>()).add(day.cell());
                }
                if (day.colour() != null) {
                    colours.computeIfAbsent(day.colour(), c -> new ArrayList<>()).add(day.cell());
                }
                for (String mark : day.marks()) {
                    String m = mark.toLowerCase(Locale.GERMAN);
                    if (Boolean.TRUE.equals(stations.get(m)) || activeCodes.contains(m)) {
                        continue;
                    }
                    (stations.containsKey(m) ? inactiveStations : unknownMarks)
                            .computeIfAbsent(mark, c -> new ArrayList<>()).add(day.cell());
                }
            }
        }
        unknownCodes.forEach((code, cells) -> questions.add(codeQuestion("code:" + code, QuestionType.UNKNOWN_CODE,
                (retiredCodes.contains(code.toLowerCase(Locale.GERMAN))
                        ? "Dienstcode „%s“ ist in der Legende nicht mehr aktiv (%s). Die Zellen bleiben frei – oder einen vorhandenen Dienstcode wählen oder den Code neu anlegen?"
                        : "„%s“ ist kein bekannter Dienstcode (%s). Die Zellen bleiben frei – oder einen vorhandenen Dienstcode wählen oder den Code neu anlegen?")
                        .formatted(code, times(cells)), code, cells)));
        colours.forEach((colour, cells) -> questions.add(codeQuestion("colour:" + colour, QuestionType.UNKNOWN_COLOUR,
                "Zellen nur mit Farbe markiert, ohne Text (Farbe #%s, %s). Sie bleiben frei – oder einen Dienstcode für diese Farbe wählen?"
                        .formatted(colour, times(cells)), colour, cells)));
        unknownMarks.forEach((mark, cells) -> questions.add(codeQuestion("mark:" + mark, QuestionType.UNKNOWN_MARK,
                "„%s“ ist weder eine Station noch ein Dienstcode (%s). Als neue Station anlegen oder ignorieren?"
                        .formatted(mark, times(cells)), mark, cells)));
        inactiveStations.forEach((mark, cells) -> questions.add(codeQuestion("mark:" + mark, QuestionType.INACTIVE_STATION,
                "Station „%s“ ist deaktiviert, steht aber im Plan (%s). Wieder aktivieren oder ignorieren?"
                        .formatted(mark, times(cells)), mark, cells)));
    }

    private static Question codeQuestion(String id, QuestionType type, String text, String code, List<String> cells) {
        return new Question(id, type, text, null, null, null, null, null, null, code, List.copyOf(cells), null);
    }

    // ---- database ----

    private List<Known> employees(UUID home) {
        return jdbc.query("SELECT id, name, active_from, active_until FROM employee WHERE home_id = ?",
                (rs, n) -> new Known(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getObject("active_from", LocalDate.class), rs.getObject("active_until", LocalDate.class)), home);
    }

    /** The contract valid on the given day, per employee. */
    private Map<UUID, ContractDto> contractsOn(UUID home, LocalDate day) {
        Map<UUID, ContractDto> result = new HashMap<>();
        jdbc.query("""
                SELECT employee_id, hours, period FROM contract
                WHERE home_id = ? AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)""", rs -> {
            result.put(rs.getObject("employee_id", UUID.class),
                    new ContractDto(text(rs.getBigDecimal("hours")), rs.getString("period")));
        }, home, day, day);
        return result;
    }

    /** An entry the PDL made in the app (source MANUAL) in the month's plan. */
    record AppEntry(String code, String label) {
    }

    /** MANUAL entries of the month's plan (latest CHOSEN or PLANNING schedule), per employee and day. */
    Map<UUID, Map<LocalDate, AppEntry>> appEntries(UUID home, YearMonth month) {
        Map<UUID, Map<LocalDate, AppEntry>> result = new HashMap<>();
        jdbc.query(APP_ENTRIES, rs -> {
            result.computeIfAbsent(rs.getObject("employee_id", UUID.class), id -> new HashMap<>())
                    .put(rs.getObject("date", LocalDate.class), new AppEntry(rs.getString("code"), rs.getString("label")));
        }, home, month.atDay(1));
        return result;
    }

    private static final String APP_ENTRIES = """
            SELECT a.employee_id, a.date, c.code, c.label
            FROM assignment a JOIN shift_code c ON c.id = a.shift_code_id
            WHERE a.source = 'MANUAL' AND a.schedule_id = (
                SELECT id FROM schedule WHERE home_id = ? AND month = ? AND status IN ('CHOSEN', 'PLANNING')
                ORDER BY created_at DESC LIMIT 1)""";

    /**
     * One ENTRY_CONFLICT per cell where the file has a code and the employee has a different app entry that
     * day (user decision 2026-11-28). KNOWN: the employee; SIMILAR: each candidate. Same code = no question.
     */
    private static void conflictQuestions(Person p, NameMatcher.Match match, Map<UUID, Map<LocalDate, AppEntry>> appEntries,
                                          List<Question> questions) {
        if (match.kind() == NameMatcher.Kind.NEW) {
            return;
        }
        for (Known employee : match.candidates()) {
            Map<LocalDate, AppEntry> own = appEntries.getOrDefault(employee.id(), Map.of());
            for (var day : p.days()) {
                AppEntry app = own.get(day.date());
                if (day.code() == null || app == null || app.code().equalsIgnoreCase(day.code())) {
                    continue;
                }
                questions.add(new Question("entry:%d:%s:%s".formatted(p.row(), day.date(), employee.id()), QuestionType.ENTRY_CONFLICT,
                        "%s am %s: in der App %s (%s), in der Datei %s. Was soll gelten?".formatted(employee.name(),
                                dayText(day.date()), app.code(), app.label(), day.code()),
                        p.row(), p.name(), null, null, null, null, day.code(), List.of(day.cell()),
                        new ImportPreview.EntryConflict(employee.id(), employee.name(), day.date(), app.code(), app.label(),
                                day.code(), "KEEP_APP")));
            }
        }
    }

    /**
     * One OUTSIDE_DATES per employee whose "Aktiv ab"/"Aktiv bis" leaves out days the file has a code on
     * (user decision 2026-11-30). KNOWN: the employee; SIMILAR: each candidate. No recommendation.
     */
    private static void outsideDatesQuestions(Person p, NameMatcher.Match match, List<Question> questions) {
        if (match.kind() == NameMatcher.Kind.NEW) {
            return;
        }
        for (Known employee : match.candidates()) {
            List<Day> outside = p.days().stream()
                    .filter(d -> d.code() != null && !employee.isActiveOn(d.date())).toList();
            if (outside.isEmpty()) {
                continue;
            }
            LocalDate firstDay = outside.stream().map(Day::date).min(LocalDate::compareTo).orElseThrow();
            LocalDate lastDay = outside.stream().map(Day::date).max(LocalDate::compareTo).orElseThrow();
            LocalDate proposedFrom = firstDay.isBefore(employee.activeFrom()) ? firstDay : employee.activeFrom();
            LocalDate proposedUntil = employee.activeUntil() == null || !lastDay.isAfter(employee.activeUntil())
                    ? employee.activeUntil() : lastDay;
            questions.add(new Question("dates:%d:%s".formatted(p.row(), employee.id()), QuestionType.OUTSIDE_DATES,
                    "%s ist %s aktiv, die Datei hat aber Einträge am %s Aktiv ab/bis erweitern oder diese Einträge überspringen?"
                            .formatted(employee.name(), period(employee, firstDay, lastDay),
                                    String.join(", ", outside.stream().map(d -> dayText(d.date())).toList())),
                    p.row(), p.name(), null, null, null, null, null, outside.stream().map(Day::cell).toList(), null,
                    new ImportPreview.ActiveDates(employee.id(), employee.name(), employee.activeFrom(),
                            employee.activeUntil(), firstDay, lastDay, proposedFrom, proposedUntil)));
        }
    }

    /** "erst ab 01.03.2027" / "nur bis 31.03.2027" / "nur vom 01.03.2027 bis 31.03.2027": the side(s) the file breaks. */
    private static String period(Known e, LocalDate firstDay, LocalDate lastDay) {
        java.time.format.DateTimeFormatter f = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy");
        boolean before = firstDay.isBefore(e.activeFrom());
        boolean after = e.activeUntil() != null && lastDay.isAfter(e.activeUntil());
        if (before && after) {
            return "nur vom %s bis %s".formatted(e.activeFrom().format(f), e.activeUntil().format(f));
        }
        return before ? "erst ab " + e.activeFrom().format(f) : "nur bis " + e.activeUntil().format(f);
    }

    private static final String[] WEEKDAYS = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};

    /** "Mi 03.02." */
    private static String dayText(LocalDate date) {
        return "%s %02d.%02d.".formatted(WEEKDAYS[date.getDayOfWeek().getValue() - 1], date.getDayOfMonth(), date.getMonthValue());
    }

    private boolean monthImportedBefore(UUID home, YearMonth month) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM schedule s JOIN assignment a ON a.schedule_id = s.id
                               WHERE s.home_id = ? AND s.month = ? AND a.source = 'IMPORT')""",
                Boolean.class, home, month.atDay(1)));
    }

    // ---- small helpers ----

    private static Question question(String id, QuestionType type, String text) {
        return new Question(id, type, text, null, null, null, null, null, null, null, null, null);
    }

    private static ContractDto contract(Contract c) {
        return new ContractDto(text(c.hours()), c.period().name());
    }

    /** "38.50": two decimals, as the forms send it. */
    private static String text(java.math.BigDecimal hours) {
        return hours.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static boolean sameContract(ContractDto a, ContractDto b) {
        return a.hours().equals(b.hours()) && a.period().equals(b.period());
    }

    /** "38,50 Std./Woche" */
    private static String german(ContractDto c) {
        return "%s Std./%s".formatted(c.hours().replace('.', ','),
                "WOCHE".equals(c.period()) ? "Woche" : "Jahr");
    }

    /** "1×, Zelle C6" / "3×, z. B. Zelle C6" */
    private static String times(List<String> cells) {
        return cells.size() == 1 ? "1×, Zelle " + cells.getFirst() : cells.size() + "×, z. B. Zelle " + cells.getFirst();
    }

    private static String monthName(YearMonth month) {
        return MONTH_NAMES.get(month.getMonthValue() - 1) + " " + month.getYear();
    }
}
