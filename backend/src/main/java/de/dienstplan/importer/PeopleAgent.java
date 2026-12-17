package de.dienstplan.importer;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.dienstplan.rules.QualificationGroup;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Agent B of the AI import (decision 2026-12-17, part 2, rules from the user): lists every person of the plan and
 * searches the WHOLE document for each person's data, because plans of different organisations put it in different
 * places. The AI itself links the written qualification to the staff group by its meaning (no mapping table and no
 * positions in code). What is not clear stays null: the setup screen asks the PDL, who confirms every person.
 * Gets all pages (user 2026-12-17). Runs parallel to the {@link LegendAgent}.
 */
final class PeopleAgent {

    static final String NAME = "people";

    /**
     * One person as the AI read it. Numbers stay text as written ("176,00", "-3,75").
     *
     * @param row               place in the plan, 1 = first person
     * @param qualificationText the job or qualification as written
     * @param qualification     the staff group the AI linked it to, or null (PDL is asked)
     */
    record Person(int row, String name, String qualificationText, QualificationGroup qualification,
                  String contractText, String station, String soll, String saldoVm, String ist, String saldo) {

        Person {
            name = blankToNull(name);
            qualificationText = blankToNull(qualificationText);
            contractText = blankToNull(contractText);
            station = blankToNull(station);
            soll = blankToNull(soll);
            saldoVm = blankToNull(saldoVm);
            ist = blankToNull(ist);
            saldo = blankToNull(saldo);
        }
    }

    /** What the agent answers (the schema below); people without a name are left out. */
    record Reading(List<Person> people, List<String> problems) {

        Reading {
            people = people == null ? List.of() : people.stream().filter(p -> p != null && p.name() != null).toList();
            problems = problems == null ? List.of() : problems.stream().filter(p -> p != null && !p.isBlank())
                    .map(String::strip).toList();
        }
    }

    /** The reading, or why there is none (German text for the PDL, and the failure kind for "Erneut versuchen"). */
    record Outcome(Reading reading, PlanVision.Failure failure, String message) {
    }

    /** An unknown group (e.g. "OTHER") becomes null = the PDL is asked, the rest of the answer is kept. */
    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(EnumFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL).build();

    private final PlanVision vision;

    PeopleAgent(PlanVision vision) {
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

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    // ---- what the AI is asked ----

    static String instructions(int pictures) {
        return """
                You read the people of a monthly staff shift plan (Dienstplan) of a German care home, from %d \
                picture(s) or PDF page(s). All pictures together are ONE plan. Plans come from different \
                organisations and programs, so nothing is in a fixed place.

                Write down exactly what is written. Never guess, never calculate, never fill gaps. Do not read the \
                shift codes in the day cells.
                - people: every person of the plan, once even if they appear on several pages, in the order of the \
                plan; row = 1 for the first person, 2 for the next, and so on. For each person search the WHOLE \
                document for their data: it can be beside or under the name, in other columns, at the end of the \
                row, in a summary or on another page.
                  name = the name exactly as written.
                  qualificationText = the job or qualification written for the person, exactly as written, else null.
                  qualification = the staff group that text means, by its meaning: FACHKRAFT (examined nurse, e.g. \
                Pflegefachkraft, Krankenschwester/Krankenpfleger), HELFER (care helper, e.g. Pflegehelfer, \
                Pflegehilfskraft), AZUBI (trainee), VERWALTUNG (office, administration), SONSTIGE (anything else). \
                null if nothing is written or you are not sure. Never decide it from the name.
                  contractText = the person's contract hours exactly as written (per week, month or year), else null.
                  station = the person's station or unit if written for the person, else null.
                  soll, saldoVm (balance carried over from the month before), ist, saldo = the hour numbers printed \
                for this person, exactly as written (e.g. "176,00", "-3,75"), wherever they are; null if not printed \
                or not readable.
                - problems: short notes in German about data you could not find or read (e.g. a cut-off part of a \
                picture), else empty.
                """.formatted(pictures);
    }

    private static Map<String, Object> nullable(String type, String description) {
        return Map.of("type", List.of(type, "null"), "description", description);
    }

    private static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "additionalProperties", false, "properties", properties,
                "required", List.copyOf(properties.keySet()));
    }

    private static final List<String> GROUPS = Arrays.stream(QualificationGroup.values()).map(Enum::name).toList();

    /** Strict JSON schema of {@link Reading}: every field required, nullable where optional. */
    static final Map<String, Object> SCHEMA = object(ordered(
            "people", Map.of("type", "array", "items", object(ordered(
                    "row", Map.of("type", "integer", "description", "1 = first person of the plan"),
                    "name", Map.of("type", "string", "description", "exactly as written"),
                    "qualificationText", nullable("string", "job or qualification as written"),
                    "qualification", Map.of("anyOf", List.of(Map.of("type", "string", "enum", GROUPS),
                            Map.of("type", "null")),
                            "description", "staff group by meaning, null if not written or not sure"),
                    "contractText", nullable("string", "contract hours as written"),
                    "station", nullable("string", "as written"),
                    "soll", nullable("string", "as written"),
                    "saldoVm", nullable("string", "as written"),
                    "ist", nullable("string", "as written"),
                    "saldo", nullable("string", "as written")))),
            "problems", Map.of("type", "array", "items", Map.of("type", "string"))));

    private static Map<String, Object> ordered(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }
}
