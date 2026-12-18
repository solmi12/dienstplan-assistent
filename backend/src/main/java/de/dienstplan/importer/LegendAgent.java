package de.dienstplan.importer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.dienstplan.importer.PlanPictureReader.LegendCode;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Agent A of the AI import (decision 2026-12-17, part 2): finds the legend of the plan, wherever it is in the
 * document, and lists every code it explains as written. Gets all pages (user 2026-12-17, no splitter). It does not
 * know the home's codes: {@link LegendCodeCheck} decides afterwards which codes are new, so an existing code is never
 * suggested or overwritten. One AI call; the answer is kept with the reading (re-runs make no new call).
 */
final class LegendAgent {

    static final String NAME = "legend";

    /** Legend kinds (decision 2026-12-17, checker answers (3) and (4)). */
    static final List<String> KINDS = List.of("WORK", "HOLIDAY", "ABSENCE", "FREE", "MARK");

    /** What the agent answers (the schema below). Times and hours stay text as written. */
    record Reading(boolean hasLegend, List<LegendCode> codes, List<String> problems) {

        Reading {
            codes = codes == null ? List.of() : codes.stream().filter(c -> c != null && c.code() != null
                    && !c.code().isBlank()).toList();
            problems = problems == null ? List.of() : problems.stream().filter(p -> p != null && !p.isBlank())
                    .map(String::strip).toList();
            hasLegend = hasLegend && !codes.isEmpty();
        }
    }

    /** The reading, or why there is none (German text for the PDL, and the failure kind for "Erneut versuchen"). */
    record Outcome(Reading reading, PlanVision.Failure failure, String message) {
    }

    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    private final PlanVision vision;

    LegendAgent(PlanVision vision) {
        this.vision = vision;
    }

    Outcome read(List<PlanVision.Picture> pictures) {
        String answer;
        try {
            answer = vision.read(NAME, pictures, instructions(pictures.size()), SCHEMA);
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

    // ---- what the AI is asked ----

    static String instructions(int pictures) {
        return """
                You read the legend of a monthly staff shift plan (Dienstplan) of a German care home, from %d \
                picture(s) or PDF page(s). All pictures together are ONE plan. Plans come from different \
                organisations and programs, so the legend can be anywhere: on its own page, at the bottom or top, \
                beside the grid, in a box or a footer. It may be called Legende, Zeichenerklärung, Schichtzeiten, \
                Dienstarten or have no title. Search ALL pictures for it.

                Write down exactly what is written. Never guess, never calculate, never fill gaps. Read only the \
                legend, not the day cells of the plan.
                - hasLegend: true if the document explains shift codes anywhere, else false (then codes is empty).
                - codes: one entry for EVERY code the legend explains, in the order of the legend.
                  code = the code exactly as written (keep upper/lower case); name = its meaning as written; \
                start and end = the times as HH:mm (e.g. "06:15") only if the legend gives ONE time range for the \
                code, else null; kind = WORK (a shift or other work), HOLIDAY (Urlaub, holiday leave), ABSENCE \
                (other time away, e.g. school, training), FREE (day off) or MARK (a small mark written in a day cell \
                beside or instead of a shift, e.g. a station, a meeting, a wish); hours = the paid hours as written in the legend (e.g. "7,75"), else \
                null; twoTimeRanges = true if the legend gives two time ranges for the code; legendText = the whole \
                legend line or entry for the code exactly as written.
                  Every code AND every mark the legend explains gets an entry. A code the legend does not explain gets \
                no entry. Never invent a meaning, a time or hours.
                - problems: short notes in German about parts of the legend you could not read (e.g. cut off, \
                blurred), else empty.
                """.formatted(pictures);
    }

    private static Map<String, Object> nullable(String type, String description) {
        return Map.of("type", List.of(type, "null"), "description", description);
    }

    private static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "additionalProperties", false, "properties", properties,
                "required", List.copyOf(properties.keySet()));
    }

    /** Strict JSON schema of {@link Reading}: every field required, nullable where optional. */
    static final Map<String, Object> SCHEMA = object(ordered(
            "hasLegend", Map.of("type", "boolean"),
            "codes", Map.of("type", "array", "items", object(ordered(
                    "code", Map.of("type", "string", "description", "exactly as written"),
                    "name", Map.of("type", "string", "description", "meaning as written in the legend"),
                    "start", nullable("string", "HH:mm"),
                    "end", nullable("string", "HH:mm"),
                    "kind", Map.of("type", "string", "enum", KINDS),
                    "hours", nullable("string", "paid hours as written in the legend"),
                    "twoTimeRanges", Map.of("type", "boolean"),
                    "legendText", Map.of("type", "string", "description", "the legend entry as written")))),
            "problems", Map.of("type", "array", "items", Map.of("type", "string"))));

    private static Map<String, Object> ordered(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }
}
