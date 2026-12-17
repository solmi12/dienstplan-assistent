package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.dienstplan.importer.PlanVision.Failure;

/** LegendAgent with a fake AI that answers fixed JSON (invented codes, no real plan). */
class LegendAgentTest {

    static final PlanVision.Picture PAGE_1 = new PlanVision.Picture("application/pdf", new byte[] {1});
    static final PlanVision.Picture PAGE_2 = new PlanVision.Picture("image/jpeg", new byte[] {2});

    /** Answers the given JSON and remembers what it was asked. */
    static final class FakeVision implements PlanVision {
        final String answer;
        final List<String> agents = new ArrayList<>();
        List<Picture> pictures;
        String instructions;
        Map<String, Object> schema;

        FakeVision(String answer) {
            this.answer = answer;
        }

        @Override
        public String read(String agent, List<Picture> pictures, String instructions, Map<String, Object> schema) {
            agents.add(agent);
            this.pictures = pictures;
            this.instructions = instructions;
            this.schema = schema;
            return answer;
        }
    }

    static final String LEGEND = """
            {"hasLegend": true, "problems": [" untere Zeile abgeschnitten "],
             "codes": [
               {"code": "T1", "name": "Testdienst früh", "start": "06:00", "end": "14:00", "kind": "WORK",
                "hours": "7,50", "twoTimeRanges": false, "legendText": "T1 Testdienst früh 06:00-14:00 7,50"},
               {"code": "TN", "name": "Testnacht", "start": "21:00", "end": "06:00", "kind": "WORK",
                "hours": null, "twoTimeRanges": false, "legendText": "TN Testnacht 21:00 - 06:00"},
               {"code": "TU", "name": "Testurlaub", "start": null, "end": null, "kind": "ABSENCE",
                "hours": null, "twoTimeRanges": false, "legendText": "TU = Testurlaub"},
               {"code": " ", "name": "leer", "start": null, "end": null, "kind": "FREE",
                "hours": null, "twoTimeRanges": false, "legendText": ""}
             ]}""";

    @Test
    void sendsAllPagesAsAgentLegendAndReadsEveryCode() {
        FakeVision vision = new FakeVision(LEGEND);

        LegendAgent.Outcome outcome = new LegendAgent(vision).read(List.of(PAGE_1, PAGE_2));

        assertThat(vision.agents).containsExactly("legend");
        assertThat(vision.pictures).containsExactly(PAGE_1, PAGE_2);
        assertThat(vision.instructions).contains("2 picture(s)").contains("Search ALL pictures")
                .contains("Never guess");
        assertThat(vision.schema).isSameAs(LegendAgent.SCHEMA);
        assertThat(outcome.failure()).isNull();
        LegendAgent.Reading reading = outcome.reading();
        assertThat(reading.hasLegend()).isTrue();
        assertThat(reading.codes()).extracting(PlanPictureReader.LegendCode::code).containsExactly("T1", "TN", "TU");
        assertThat(reading.codes().getFirst().hours()).isEqualTo("7,50");
        assertThat(reading.problems()).containsExactly("untere Zeile abgeschnitten");
    }

    @Test
    void onlyCodesTheHomeDoesNotHaveBecomeSuggestions() {
        LegendAgent.Reading reading = new LegendAgent(new FakeVision(LEGEND)).read(List.of(PAGE_1)).reading();

        LegendCodeCheck.Result result = LegendCodeCheck.check(reading.codes(), Set.of("TN", "TU"), Set.of("T1", "TU"),
                Set.of());

        assertThat(result.suggestions()).extracting(LegendCodeCheck.Suggestion::code).containsExactly("TN");
        assertThat(result.suggestions().getFirst().night()).isTrue();
    }

    @Test
    void noLegend() {
        LegendAgent.Reading reading = new LegendAgent(new FakeVision("""
                {"hasLegend": false, "codes": [], "problems": []}""")).read(List.of(PAGE_1)).reading();

        assertThat(reading.hasLegend()).isFalse();
        assertThat(reading.codes()).isEmpty();
    }

    @Test
    void legendWithoutAnyCodeCountsAsNoLegend() {
        LegendAgent.Reading reading = new LegendAgent(new FakeVision("""
                {"hasLegend": true, "codes": null, "problems": null}""")).read(List.of(PAGE_1)).reading();

        assertThat(reading.hasLegend()).isFalse();
        assertThat(reading.codes()).isEmpty();
        assertThat(reading.problems()).isEmpty();
    }

    @Test
    void unreadableAnswer() {
        LegendAgent.Outcome outcome = new LegendAgent(new FakeVision("not json")).read(List.of(PAGE_1));

        assertThat(outcome.reading()).isNull();
        assertThat(outcome.failure()).isEqualTo(Failure.AI_REFUSED);
        assertThat(outcome.message()).contains("nicht lesbar");
    }

    @Test
    void aiNotReachableKeepsTheFailureKind() {
        PlanVision down = (agent, pictures, instructions, schema) -> {
            throw PlanVision.Unavailable.tryLater(Failure.AI_QUOTA, null);
        };

        LegendAgent.Outcome outcome = new LegendAgent(down).read(List.of(PAGE_1));

        assertThat(outcome.reading()).isNull();
        assertThat(outcome.failure()).isEqualTo(Failure.AI_QUOTA);
        assertThat(outcome.message()).isEqualTo(PlanVision.TRY_LATER);
    }

    @Test
    @SuppressWarnings("unchecked")
    void schemaIsStrict() {
        assertThat(LegendAgent.SCHEMA).containsEntry("additionalProperties", false);
        assertThat((List<Object>) LegendAgent.SCHEMA.get("required")).containsExactly("hasLegend", "codes", "problems");
    }
}
