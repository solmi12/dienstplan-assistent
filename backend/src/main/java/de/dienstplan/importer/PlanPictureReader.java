package de.dienstplan.importer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.dienstplan.importer.ImportedMonth.Day;
import de.dienstplan.importer.ImportedMonth.Person;
import de.dienstplan.importer.ImportedMonth.Problem;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a plan from photos, scans or a PDF (several pictures = parts of ONE plan): {@link PlanVision} (Gemini)
 * writes down what it sees as JSON, this class turns it into the same {@link ImportedMonth} the Excel reader gives,
 * so the preview asks the same questions and the PDL confirms everything. Nothing is guessed: codes and numbers are
 * taken as written, a cell the AI is not sure about becomes a warning for the PDL.
 */
final class PlanPictureReader {

    static final String NO_PLAN = "Auf den Bildern wurde kein Dienstplan erkannt";

    /** What the AI answers (the JSON schema below). Numbers stay text as written ("38,50"). */
    record Reading(String month, List<Integer> holidays, List<PersonReading> people, List<String> problems,
                   List<LegendCode> newCodes) {
    }

    /**
     * A code used in the plan that the home does not know, as the document's legend explains it (decision
     * 2026-12-15 (2)). Only a suggestion: {@link LegendCodeCheck} checks it, the PDL approves it.
     *
     * @param kind          WORK, HOLIDAY, ABSENCE, FREE or MARK (the one-call reader "plan" asks only the first, third
     *                      and fourth)
     * @param hours         paid hours as written in the legend, or null
     * @param twoTimeRanges the legend gives two time ranges (split shift): no suggestion, the PDL is asked
     * @param legendText    the legend line as written (shown to the PDL, not stored)
     */
    record LegendCode(String code, String name, String start, String end, String kind, String hours,
                      boolean twoTimeRanges, String legendText) {
    }

    record PersonReading(String name, String title, String contractText, String soll, String saldoVm, String ist,
                         String saldo, List<DayReading> days) {
    }

    record DayReading(int day, String code, List<String> marks, boolean unsure) {
    }

    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    private final PlanVision vision;

    PlanPictureReader(PlanVision vision) {
        this.vision = vision;
    }

    /**
     * @param monthIfMissing the PDL's answer when the pictures show no month, else null
     * @param knownCodes     the home's shift codes, as a reading help (the AI still writes what it sees)
     */
    ImportedMonth read(List<PlanVision.Picture> pictures, YearMonth monthIfMissing, List<String> knownCodes) {
        return look(pictures, knownCodes).month(monthIfMissing);
    }

    /**
     * What the AI read, kept as it answered (so a month the PDL gives later can still be applied without asking the
     * AI again), or why there is nothing.
     */
    record Outcome(Reading reading, String failure) implements PictureReading {

        @Override
        public ImportedMonth month(YearMonth monthIfMissing) {
            return reading == null ? failed(failure) : toMonth(reading, monthIfMissing);
        }

        @Override
        public List<LegendCode> legendCodes() {
            return reading == null || reading.newCodes() == null ? List.of() : reading.newCodes();
        }
    }

    /** Asks the AI once. */
    Outcome look(List<PlanVision.Picture> pictures, List<String> knownCodes) {
        String answer;
        try {
            answer = vision.read(PlanVision.PLAN_AGENT, pictures, instructions(pictures.size(), knownCodes), SCHEMA);
        } catch (PlanVision.Unavailable e) {
            return new Outcome(null, e.getMessage());
        }
        try {
            return new Outcome(JSON.readValue(answer, Reading.class), null);
        } catch (JacksonException e) {
            return new Outcome(null, "Die Antwort der KI war nicht lesbar – bitte noch einmal versuchen");
        }
    }

    static ImportedMonth toMonth(Reading reading, YearMonth monthIfMissing) {
        List<Problem> problems = new ArrayList<>();
        for (String p : nullToEmpty(reading.problems())) {
            if (p != null && !p.isBlank()) {
                problems.add(new Problem(Problem.Level.WARNING, null, "KI: " + p.strip()));
            }
        }
        YearMonth month = month(reading.month());
        if (month == null) {
            month = monthIfMissing;
        }
        if (month == null) {
            problems.addFirst(new Problem(Problem.Level.ERROR, null, StandardLayoutReader.MONTH_NOT_FOUND));
            return new ImportedMonth(null, List.of(), List.of(), problems);
        }
        List<PersonReading> read = nullToEmpty(reading.people()).stream()
                .filter(p -> p != null && p.name() != null && !p.name().isBlank()).toList();
        if (read.isEmpty()) {
            problems.addFirst(new Problem(Problem.Level.ERROR, null, NO_PLAN));
            return new ImportedMonth(month, List.of(), List.of(), problems);
        }

        List<Person> people = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (int i = 0; i < read.size(); i++) {
            PersonReading p = read.get(i);
            String name = p.name().strip();
            int row = i + 1; // no sheet row: the person's place in the list, used to name the questions
            if (!names.add(name)) {
                problems.add(new Problem(Problem.Level.WARNING, ref(row, null),
                        "%s steht mehrmals auf den Bildern – bitte prüfen".formatted(name)));
            }
            people.add(new Person(name, blankToNull(p.title()), blankToNull(p.contractText()),
                    GridReader.contractOf(p.contractText()), number(p.soll(), name, "Soll", row, problems),
                    number(p.saldoVm(), name, "Saldo VM", row, problems), number(p.ist(), name, "Ist", row, problems),
                    number(p.saldo(), name, "Saldo", row, problems), days(p, name, row, month, problems), row));
        }
        List<LocalDate> holidays = new ArrayList<>();
        for (Integer d : nullToEmpty(reading.holidays())) {
            if (d != null && d >= 1 && d <= month.lengthOfMonth()) {
                holidays.add(month.atDay(d));
            }
        }
        return new ImportedMonth(month, holidays.stream().distinct().sorted().toList(), people, problems);
    }

    private static List<Day> days(PersonReading p, String name, int row, YearMonth month, List<Problem> problems) {
        Map<Integer, Day> days = new LinkedHashMap<>();
        for (DayReading d : nullToEmpty(p.days())) {
            if (d == null) {
                continue;
            }
            String ref = ref(row, d.day());
            if (d.day() < 1 || d.day() > month.lengthOfMonth()) {
                problems.add(new Problem(Problem.Level.WARNING, ref,
                        "%s: Tag %d gibt es im Monat nicht – nicht übernommen".formatted(name, d.day())));
                continue;
            }
            String code = blankToNull(d.code());
            if (days.containsKey(d.day())) {
                problems.add(new Problem(Problem.Level.WARNING, ref,
                        "%s: Tag %d zweimal gelesen – der erste Eintrag zählt".formatted(name, d.day())));
                continue;
            }
            if (d.unsure()) {
                problems.add(new Problem(Problem.Level.WARNING, ref, "%s, %d.%d.: „%s“ unsicher gelesen – bitte prüfen"
                        .formatted(name, d.day(), month.getMonthValue(), code == null ? "leer" : code)));
            }
            List<String> marks = nullToEmpty(d.marks()).stream()
                    .filter(m -> m != null && !m.isBlank()).map(String::strip).toList();
            days.put(d.day(), new Day(month.atDay(d.day()), code, marks, ref));
        }
        return days.values().stream().sorted((a, b) -> a.date().compareTo(b.date())).toList();
    }

    static BigDecimal number(String text, String name, String what, int row, List<Problem> problems) {
        if (text == null || text.isBlank()) {
            return null;
        }
        BigDecimal value;
        try {
            value = GridReader.parse(text);
        } catch (NumberFormatException e) {
            value = null;
        }
        if (value == null) {
            problems.add(new Problem(Problem.Level.WARNING, ref(row, null),
                    "%s: %s „%s“ nicht verstanden".formatted(name, what, text.strip())));
        }
        return value;
    }

    /** Where in the pictures: there are no cells, so person number and day ("Person 3, Tag 12"). */
    static String ref(int row, Integer day) {
        return day == null ? "Person %d".formatted(row) : "Person %d, Tag %d".formatted(row, day);
    }

    static YearMonth month(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return YearMonth.parse(text.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static ImportedMonth failed(String message) {
        return new ImportedMonth(null, List.of(), List.of(), List.of(new Problem(Problem.Level.ERROR, null, message)));
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    private static <T> List<T> nullToEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    // ---- what the AI is asked ----

    static String instructions(int pictures, List<String> knownCodes) {
        String codes = knownCodes.isEmpty() ? "(none known yet)" : String.join(", ", knownCodes);
        return """
                You transcribe a monthly staff shift plan (Dienstplan) of a German care home from %d picture(s) or \
                PDF page(s). All pictures together are parts or pages of ONE plan for ONE month: a person who appears \
                in several pictures is listed once, with the days from all pictures.

                Write down exactly what is written. Never guess, never calculate, never fill gaps:
                - month: the plan's month as YYYY-MM if it is written on the plan (e.g. "Dezember 2026" -> 2026-12), \
                else null.
                - holidays: day numbers the header marks as public holiday (e.g. "Fe"), else empty.
                - people: one entry per person row, in the order of the plan. name exactly as written (e.g. \
                "Muster, Anna"); title = job title if written next to the name, else null; contractText = contract \
                as written (e.g. "38,50 Std./Woche"), else null; soll, saldoVm, ist, saldo = these numbers as written \
                (e.g. "169,40", "-3,75"), else null.
                - days: one entry per day column that has something written for the person. code = the shift code \
                in the cell exactly as written (keep upper/lower case, e.g. "F6", "S1", "N", "UR", "X"); marks = \
                smaller extra text in the same day for that person (e.g. a station like "AB" or a mark like "FW"), \
                else empty. Leave out days with an empty cell. unsure = true if the cell is hard to read, crossed \
                out, or you are not sure which day or person it belongs to; then code = your best reading or null.
                - problems: short notes in German about anything you could not read or understand (e.g. a cut-off \
                part of a picture), else empty.
                - newCodes: for every shift code used in the plan's day cells that is NOT in the list of codes this \
                home already uses (below), look it up in the legend of the document (Legende, Zeichenerklärung, \
                often on its own page or at the bottom). If the code is in the legend, add one entry: code exactly as \
                in the plan; name = the meaning as written in the legend; start and end = the times as HH:mm (e.g. \
                "06:15") if the legend gives one time range, else null; kind = WORK (a shift), ABSENCE (away, e.g. \
                holiday or school) or FREE (day off); hours = the paid hours as written in the legend, else null; \
                twoTimeRanges = true if the legend gives two time ranges for the code; legendText = the whole legend \
                line exactly as written. If there is no legend, or the code is not in it, add nothing for that code. \
                Never invent a meaning, a time or hours.

                Shift codes this home already uses (only a reading help, still write what you see): %s
                """.formatted(pictures, codes);
    }

    private static Map<String, Object> nullable(String type, String description) {
        return Map.of("type", List.of(type, "null"), "description", description);
    }

    private static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "additionalProperties", false, "properties", properties,
                "required", List.copyOf(properties.keySet()));
    }

    private static Map<String, Object> array(Map<String, Object> items) {
        return Map.of("type", "array", "items", items);
    }

    /** Strict JSON schema of {@link Reading} (structured outputs: every field required, nullable where optional). */
    static final Map<String, Object> SCHEMA = object(ordered(
            "month", nullable("string", "YYYY-MM, or null if not on the plan"),
            "holidays", array(Map.of("type", "integer")),
            "people", array(object(ordered(
                    "name", Map.of("type", "string"),
                    "title", nullable("string", "job title as written"),
                    "contractText", nullable("string", "contract as written"),
                    "soll", nullable("string", "as written"),
                    "saldoVm", nullable("string", "as written"),
                    "ist", nullable("string", "as written"),
                    "saldo", nullable("string", "as written"),
                    "days", array(object(ordered(
                            "day", Map.of("type", "integer", "description", "day of the month"),
                            "code", nullable("string", "shift code exactly as written"),
                            "marks", array(Map.of("type", "string")),
                            "unsure", Map.of("type", "boolean"))))))),
            "problems", array(Map.of("type", "string")),
            "newCodes", array(object(ordered(
                    "code", Map.of("type", "string", "description", "as written in the plan"),
                    "name", Map.of("type", "string", "description", "meaning as written in the legend"),
                    "start", nullable("string", "HH:mm"),
                    "end", nullable("string", "HH:mm"),
                    "kind", Map.of("type", "string", "enum", List.of("WORK", "ABSENCE", "FREE")),
                    "hours", nullable("string", "paid hours as written in the legend"),
                    "twoTimeRanges", Map.of("type", "boolean"),
                    "legendText", Map.of("type", "string", "description", "the legend line as written"))))));

    private static Map<String, Object> ordered(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }
}
