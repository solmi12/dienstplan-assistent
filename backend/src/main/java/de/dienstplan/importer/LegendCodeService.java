package de.dienstplan.importer;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.importer.CodeDecisions.Decision;
import de.dienstplan.importer.ImportPreview.CodeSuggestion;
import de.dienstplan.shiftcodes.ShiftCategory;
import de.dienstplan.shiftcodes.ShiftCodeDto;
import de.dienstplan.shiftcodes.ShiftCodeRequest;
import de.dienstplan.shiftcodes.ShiftCodeService;
import de.dienstplan.web.FieldProblemException;
import de.dienstplan.web.FieldProblemsException;
import de.dienstplan.web.FieldProblemsException.Problem;

/**
 * Approve or reject the shift codes the AI found in the document's legend (decision 2026-12-15 (2)). All decisions
 * are checked first, then the approved ones are saved together (all or nothing) as new codes of the home, valid from
 * the first day of the plan's month; one audit entry each. Then the preview runs again from the kept reading: the AI
 * is not asked again.
 */
@Service
class LegendCodeService {

    static final String AUDIT_ACTION = "APPROVE_LEGEND_CODE";
    private static final String CODE_HOURS = "\\d{1,2}(\\.\\d{1,2})?";
    private static final List<String> ALL_GROUPS = List.of("FACHKRAFT", "HELFER", "AZUBI", "VERWALTUNG", "SONSTIGE");

    private final ImportPreviewService previews;
    private final ShiftCodeService codes;
    private final AuditLog audit;

    LegendCodeService(ImportPreviewService previews, ShiftCodeService codes, AuditLog audit) {
        this.previews = previews;
        this.codes = codes;
        this.audit = audit;
    }

    @Transactional
    public ImportPreview decide(CodeDecisions request, YearMonth monthIfMissing) {
        if (request.readingId() == null) {
            throw new FieldProblemException("readingId", "readingId fehlt");
        }
        previews.keptReading(request.readingId());
        ImportPreview preview = previews.previewReading(request.readingId(), monthIfMissing);
        if (preview.month() == null) {
            throw new FieldProblemException("month", "Bitte zuerst den Monat angeben");
        }
        LocalDate first = YearMonth.parse(preview.month()).atDay(1);
        Map<String, CodeSuggestion> open = new LinkedHashMap<>();
        preview.codeSuggestions().forEach(s -> open.put(key(s.code()), s));

        List<Problem> problems = new ArrayList<>();
        List<ShiftCodeRequest> approved = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < request.decisions().size(); i++) {
            Decision d = request.decisions().get(i);
            String field = "decisions[%d]".formatted(i);
            CodeSuggestion s = d == null || d.code() == null ? null : open.get(key(d.code()));
            if (s == null) {
                problems.add(new Problem(field + ".code", "Kein offener Vorschlag für Dienstcode „%s“"
                        .formatted(d == null ? null : d.code())));
                continue;
            }
            if (!seen.add(key(s.code()))) {
                problems.add(new Problem(field + ".code", "Dienstcode „%s“ zweimal entschieden".formatted(s.code())));
                continue;
            }
            if (d.approve() == null) {
                problems.add(new Problem(field + ".approve", "Dienstcode „%s“: übernehmen oder ablehnen?".formatted(s.code())));
            } else if (d.approve()) {
                ShiftCodeRequest r = request(s, d, field, first, problems);
                if (r != null) {
                    approved.add(r);
                }
            } else {
                rejected.add(s.code());
            }
        }
        if (!problems.isEmpty()) {
            throw new FieldProblemsException(problems);
        }
        for (ShiftCodeRequest r : approved) {
            ShiftCodeDto created = codes.create(r); // 409 if the code exists by now: never overwritten
            audit.record(AUDIT_ACTION, "shift_code", created.id(), null,
                    Map.of("code", r.code(), "readingId", request.readingId().toString()));
        }
        previews.rejectSuggestions(request.readingId(), rejected);
        return previews.previewReading(request.readingId(), monthIfMissing);
    }

    private static ShiftCodeRequest request(CodeSuggestion s, Decision d, String field, LocalDate first,
                                            List<Problem> problems) {
        ShiftCategory category = null;
        String wanted = d.category() == null || d.category().isBlank() ? s.category() : d.category().strip();
        try {
            category = wanted == null ? null : ShiftCategory.valueOf(wanted);
        } catch (IllegalArgumentException e) {
            // reported below
        }
        if (category == null) {
            problems.add(new Problem(field + ".category", "Dienstcode „%s“: Art fehlt. Erlaubt: %s".formatted(s.code(),
                    Arrays.stream(ShiftCategory.values()).map(Enum::name).collect(Collectors.joining(", ")))));
        }
        // Urlaub (HOLIDAY) is counted in days, never in hours (user 2026-12-17): hours entered here are not saved
        String hours = "HOLIDAY".equals(s.kind()) ? null
                : d.hours() == null || d.hours().isBlank() ? s.hours() : d.hours().strip().replace(',', '.');
        if (hours != null && !hours.matches(CODE_HOURS)) {
            problems.add(new Problem(field + ".hours", "Dienstcode „%s“: Stunden wie in der Legende, z. B. 7.00".formatted(s.code())));
        }
        if (category == null || hours != null && !hours.matches(CODE_HOURS)) {
            return null;
        }
        return new ShiftCodeRequest(s.code(), s.name(), category, s.start(), s.end(), null, null, null, hours, false,
                ALL_GROUPS, null, true, s.blocksDay(), first);
    }

    private static String key(String code) {
        return code.strip().toLowerCase(Locale.GERMAN);
    }
}
