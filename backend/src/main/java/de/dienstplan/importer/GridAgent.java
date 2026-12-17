package de.dienstplan.importer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Agent C of the AI import (decision 2026-12-17, part 2): reads the day grid (person x day -> code), wherever it is
 * in the document. Runs after the {@link LegendAgent} and gets its codes plus the home's codes, only as a reading
 * help. A cell it cannot read for sure is "unclear", never guessed. Gets all pages (user 2026-12-17). Agent E is the
 * same agent again for some rows only, with a hint from the checker ({@link #reRead}); the hint never contains a
 * value to write.
 */
final class GridAgent {

    static final String NAME = "grid";

    /**
     * One day of one person.
     *
     * @param code    the code exactly as written, or null when unclear
     * @param unclear the AI could not read the cell for sure
     * @param seen    what can be seen in an unclear cell (shown to the PDL), else null
     * @param marks   small extra text in the cell (station, FW, ...)
     */
    record Day(int day, String code, boolean unclear, String seen, List<String> marks) {

        Day {
            code = blankToNull(code);
            seen = blankToNull(seen);
            unclear = unclear || code == null && seen != null;
            if (unclear) {
                code = null;
            }
            marks = marks == null ? List.of() : marks.stream().filter(m -> m != null && !m.isBlank())
                    .map(String::strip).toList();
        }
    }

    /** One person row of the grid; rowName is matched with the PeopleAgent's names by the checker. */
    record Row(int row, String rowName, List<Day> days) {

        Row {
            rowName = blankToNull(rowName);
            days = days == null ? List.of() : days.stream().filter(d -> d != null).toList();
        }
    }

    /** What the agent answers (the schema below). */
    record Reading(String month, Integer daysInHeader, List<Integer> holidays, List<Row> rows, List<String> problems) {

        Reading {
            month = blankToNull(month);
            holidays = holidays == null ? List.of() : holidays.stream().filter(d -> d != null).toList();
            rows = rows == null ? List.of() : rows.stream().filter(r -> r != null && r.rowName() != null).toList();
            problems = problems == null ? List.of() : problems.stream().filter(p -> p != null && !p.isBlank())
                    .map(String::strip).toList();
        }
    }

    /** A row the checker wants read again, and why (e.g. "Ist 120,00 printed, codes give 112,50"). */
    record Recheck(String rowName, String hint) {
    }

    /** The reading, or why there is none (German text for the PDL, and the failure kind for "Erneut versuchen"). */
    record Outcome(Reading reading, PlanVision.Failure failure, String message) {
    }

    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    private final PlanVision vision;

    GridAgent(PlanVision vision) {
        this.vision = vision;
    }

    /**
     * @param legendCodes the codes the LegendAgent found (may be empty)
     * @param homeCodes   the home's codes
     */
    Outcome read(List<PlanVision.Picture> pictures, List<String> legendCodes, List<String> homeCodes) {
        return ask(pictures, instructions(pictures.size(), legendCodes, homeCodes));
    }

    /** Agent E: only the given rows again, each with the checker's hint. */
    Outcome reRead(List<PlanVision.Picture> pictures, List<String> legendCodes, List<String> homeCodes,
                   List<Recheck> rows) {
        return ask(pictures, instructions(pictures.size(), legendCodes, homeCodes) + reReadPart(rows));
    }

    private Outcome ask(List<PlanVision.Picture> pictures, String instructions) {
        String answer;
        try {
            answer = vision.read(NAME, pictures, instructions, SCHEMA);
        } catch (PlanVision.Unavailable e) {
            return new Outcome(null, e.failure(), e.getMessage());
        }
        try {
            return new Outcome(JSON.readValue(answer, Reading.class), null, null);
        } catch (JacksonException e) {
            return new Outcome(null, PlanVision.Failure.AI_REFUSED,
                    "Die Antwort der KI war nicht lesbar – bitte noch einmal versuchen");
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    // ---- what the AI is asked ----

    static String instructions(int pictures, List<String> legendCodes, List<String> homeCodes) {
        return """
                You read the day grid of a monthly staff shift plan (Dienstplan) of a German care home, from %d \
                picture(s) or PDF page(s). All pictures together are ONE plan for ONE month. Plans come from \
                different organisations and programs, so search ALL pictures for the grid; a person who appears on \
                several pages is one row with the days from all pages.

                Write down exactly what is written. Never guess, never calculate, never fill gaps.
                - month: the plan's month as YYYY-MM if it is written anywhere (e.g. "Dezember 2026" -> 2026-12), \
                else null.
                - daysInHeader: how many day columns the grid has (count them), else null.
                - holidays: the day numbers the grid marks as public holiday (e.g. "Fe"), else empty.
                - rows: one entry per person row, in the order of the plan; row = 1 for the first person. rowName = \
                the person's name exactly as written. days: one entry per day that has something written for the \
                person; leave out empty days.
                  code = the shift code of that day exactly as written (keep upper/lower case). If you cannot read \
                it for sure (blurred, cut off, crossed out, not sure which day or person it belongs to): code = \
                null, unclear = true, seen = what you can see. Else unclear = false, seen = null.
                  marks = smaller extra text in the same day for that person (e.g. a station or a mark), else empty.
                - problems: short notes in German about parts of the grid you could not read, else empty.

                Codes from the plan's legend (only a reading help, still write what you see, also codes not in the \
                list): %s
                Codes this home already uses (only a reading help): %s
                """.formatted(pictures, list(legendCodes), list(homeCodes));
    }

    /** Agent E: re-read only these rows; the hint says what did not fit, never what to write. */
    static String reReadPart(List<Recheck> rows) {
        StringBuilder text = new StringBuilder("""

                Re-read ONLY these rows and answer only them, each with all its days. Look at every cell again; \
                the hint says what did not fit, it is not the answer:
                """);
        for (Recheck r : rows) {
            text.append("- ").append(r.rowName()).append(": ").append(r.hint()).append('\n');
        }
        return text.toString();
    }

    private static String list(List<String> codes) {
        return codes == null || codes.isEmpty() ? "(none)" : String.join(", ", codes);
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

    /** Strict JSON schema of {@link Reading}: every field required, nullable where optional. */
    static final Map<String, Object> SCHEMA = object(ordered(
            "month", nullable("string", "YYYY-MM, or null if not written"),
            "daysInHeader", nullable("integer", "number of day columns"),
            "holidays", array(Map.of("type", "integer")),
            "rows", array(object(ordered(
                    "row", Map.of("type", "integer", "description", "1 = first person of the plan"),
                    "rowName", Map.of("type", "string", "description", "name exactly as written"),
                    "days", array(object(ordered(
                            "day", Map.of("type", "integer", "description", "day of the month"),
                            "code", nullable("string", "exactly as written, null if unclear"),
                            "unclear", Map.of("type", "boolean"),
                            "seen", nullable("string", "what can be seen in an unclear cell"),
                            "marks", array(Map.of("type", "string")))))))),
            "problems", array(Map.of("type", "string"))));

    private static Map<String, Object> ordered(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }
}
