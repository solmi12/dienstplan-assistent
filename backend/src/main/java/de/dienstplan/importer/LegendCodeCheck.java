package de.dienstplan.importer;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import de.dienstplan.importer.PlanPictureReader.LegendCode;
import de.dienstplan.shiftcodes.ShiftCategory;

/**
 * Checks the codes the AI found in the document's legend (decision 2026-12-15 (2)). Pure: no database, no web.
 * Only codes that the plan uses and the home does not have (in no version, active or retired) become a suggestion;
 * an existing code is never suggested again, so it can never be overwritten. A suggestion that fails a check is
 * dropped with a warning, and the PDL gets the old question for that code.
 */
final class LegendCodeCheck {

    /** Same rule as the Dienstcodes page: no spaces, at most 20 characters. */
    static final int MAX_CODE = 20;
    static final int MAX_NAME = 100;
    /** TO CONFIRM (decision 2026-12-15 (2)): a WORK code starting before 12:00 is Früh, from 12:00 Spät. */
    static final LocalTime LATE_FROM = LocalTime.NOON;

    /**
     * One suggestion for the PDL. category null = the PDL must choose it (a WORK code without times).
     *
     * @param hours as in the legend with a dot ("7.75"), or null: the PDL enters it at approval
     * @param night end before start (overnight), category NACHT
     */
    record Suggestion(String code, String name, String kind, ShiftCategory category, LocalTime start, LocalTime end,
                      String hours, boolean blocksDay, boolean night, String legendText) {
    }

    record Result(List<Suggestion> suggestions, List<String> warnings) {
    }

    private LegendCodeCheck() {
    }

    /**
     * @param found         what the AI answered as newCodes (may be null)
     * @param unknownInPlan the codes in the plan's day cells the home does not know, as written in the plan
     * @param existing      every code of the home (any version, active or not)
     * @param rejected      codes the PDL already rejected for this reading: not suggested again
     */
    static Result check(List<LegendCode> found, Set<String> unknownInPlan, Set<String> existing, Set<String> rejected) {
        Map<String, String> unknown = new HashMap<>();
        unknownInPlan.forEach(c -> unknown.put(key(c), c));
        Set<String> have = lower(existing);
        Set<String> no = lower(rejected);

        Map<String, Integer> count = new HashMap<>();
        for (LegendCode c : found == null ? List.<LegendCode>of() : found) {
            if (c != null && c.code() != null) {
                count.merge(key(c.code()), 1, Integer::sum);
            }
        }
        Map<String, Suggestion> suggestions = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        for (LegendCode c : found == null ? List.<LegendCode>of() : found) {
            if (c == null || c.code() == null) {
                continue;
            }
            String k = key(c.code());
            String code = unknown.get(k);
            if (code == null || have.contains(k) || no.contains(k)) {
                continue; // not used in the plan, already a code of the home, or rejected: nothing to suggest
            }
            if (count.get(k) > 1) {
                if (!suggestions.containsKey(k)) {
                    warnings.add(warning(code, "steht mehrmals in der Antwort"));
                    suggestions.put(k, null);
                }
                continue;
            }
            String problem = problem(c);
            if (problem != null) {
                warnings.add(warning(code, problem));
                continue;
            }
            suggestions.put(k, suggestion(code, c));
        }
        return new Result(suggestions.values().stream().filter(s -> s != null).toList(), warnings);
    }

    private static String problem(LegendCode c) {
        String code = c.code().strip();
        if (code.isEmpty() || !code.matches("\\S+")) {
            return "Kürzel ohne Leerzeichen";
        }
        if (code.length() > MAX_CODE) {
            return "Kürzel höchstens %d Zeichen".formatted(MAX_CODE);
        }
        if (blank(c.name())) {
            return "Bezeichnung fehlt";
        }
        if (c.name().strip().length() > MAX_NAME) {
            return "Bezeichnung höchstens %d Zeichen".formatted(MAX_NAME);
        }
        if (blank(c.legendText())) {
            return "Zeile der Legende fehlt";
        }
        if (!inLine(code, c.legendText())) {
            return "Kürzel steht nicht in der Legendenzeile „%s“".formatted(c.legendText().strip());
        }
        if (kind(c.kind()) == null) {
            return "Art „%s“ unbekannt".formatted(c.kind());
        }
        if (c.twoTimeRanges()) {
            return "zwei Zeiträume (geteilter Dienst) – bitte selbst anlegen";
        }
        if (blank(c.start()) != blank(c.end())) {
            return "Beginn und Ende gehören zusammen";
        }
        if (!blank(c.start()) && (time(c.start()) == null || time(c.end()) == null)) {
            return "Uhrzeit nicht als HH:mm";
        }
        return null;
    }

    private static Suggestion suggestion(String code, LegendCode c) {
        String kind = kind(c.kind());
        LocalTime start = blank(c.start()) ? null : time(c.start());
        LocalTime end = blank(c.end()) ? null : time(c.end());
        boolean night = start != null && end.isBefore(start);
        ShiftCategory category = switch (kind) {
            case "ABSENCE", "HOLIDAY" -> ShiftCategory.ABWESEND;
            case "FREE", "MARK" -> ShiftCategory.MARKER;
            default -> night ? ShiftCategory.NACHT
                    : start == null ? null
                    : start.isBefore(LATE_FROM) ? ShiftCategory.FRUEH : ShiftCategory.SPAET;
        };
        // HOLIDAY: Urlaub days are counted, not hours, so saved without hours even if the legend prints some
        String hours = "HOLIDAY".equals(kind) ? null : hours(c.hours());
        return new Suggestion(code, c.name().strip(), kind, category, start, end, hours,
                blocksDay(kind), night, c.legendText().strip());
    }

    /**
     * The code as a word of the legend line (case ignored), e.g. "F6" in "F6 Frühdienst (7,00h) 06:15-13:45": the AI
     * sometimes gives a code the line of another one ("FW" with "WF Wunsch Frei").
     */
    static boolean inLine(String code, String legendText) {
        String word = "(?<![\\p{L}\\p{N}])" + Pattern.quote(code) + "(?![\\p{L}\\p{N}])";
        return Pattern.compile(word, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                .matcher(legendText).find();
    }

    /**
     * "7,75", "7.75", "(7,75h)", "7,75 Std." -> "7.75": only brackets, the unit and the decimal sign go; never
     * recalculated. Anything else -> null.
     */
    static String hours(String text) {
        if (blank(text)) {
            return null;
        }
        String h = text.strip().replaceAll("^\\((.*)\\)$", "$1").strip()
                .replaceAll("(?i)\\s*(h|std\\.?|stunden)$", "").replace(',', '.');
        return h.matches("\\d{1,2}(\\.\\d{1,2})?") ? h : null;
    }

    /** Strict HH:mm (two digits each), or null. */
    static LocalTime time(String text) {
        String t = text.strip();
        if (!t.matches("\\d{2}:\\d{2}")) {
            return null;
        }
        try {
            return LocalTime.parse(t);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String kind(String kind) {
        String k = kind == null ? "" : kind.strip().toUpperCase(Locale.ROOT);
        return LegendAgent.KINDS.contains(k) ? k : null;
    }

    /** HOLIDAY, ABSENCE and FREE block the day; WORK and MARK (station, meeting, wish) do not. */
    private static boolean blocksDay(String kind) {
        return switch (kind) {
            case "HOLIDAY", "ABSENCE", "FREE" -> true;
            default -> false;
        };
    }

    private static String warning(String code, String why) {
        return "KI-Vorschlag für Dienstcode „%s“ aus der Legende nicht übernommen: %s".formatted(code, why);
    }

    /** Codes are compared without upper/lower case, like everywhere in the import. */
    private static String key(String code) {
        return code.strip().toLowerCase(Locale.GERMAN);
    }

    private static Set<String> lower(Set<String> codes) {
        return Set.copyOf(codes.stream().map(LegendCodeCheck::key).toList());
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }
}
