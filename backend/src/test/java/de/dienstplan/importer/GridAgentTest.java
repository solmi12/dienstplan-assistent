package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.dienstplan.importer.GridAgent.Day;
import de.dienstplan.importer.GridAgent.Recheck;
import de.dienstplan.importer.LegendAgentTest.FakeVision;
import de.dienstplan.importer.PlanVision.Failure;

/** GridAgent with a fake AI that answers fixed JSON (invented people and codes, no real plan). */
class GridAgentTest {

    static final PlanVision.Picture PAGE_1 = LegendAgentTest.PAGE_1;
    static final PlanVision.Picture PAGE_2 = LegendAgentTest.PAGE_2;

    static final String GRID = """
            {"month": "2027-02", "daysInHeader": 28, "holidays": [14, null], "problems": [" Seite 2 unscharf "],
             "rows": [
               {"row": 1, "rowName": " Test, Anna ", "days": [
                 {"day": 1, "code": "T1", "unclear": false, "seen": null, "marks": [" AB ", ""]},
                 {"day": 2, "code": null, "unclear": true, "seen": "T? verwischt", "marks": []},
                 {"day": 3, "code": "TN", "unclear": true, "seen": "TN oder TU", "marks": null},
                 {"day": 4, "code": null, "unclear": false, "seen": "durchgestrichen", "marks": []}
               ]},
               {"row": 2, "rowName": "Beispiel, Ben", "days": null},
               {"row": 3, "rowName": " ", "days": []}
             ]}""";

    @Test
    void sendsAllPagesAsAgentGridWithTheCodesAsReadingHelp() {
        FakeVision vision = new FakeVision(GRID);

        GridAgent.Outcome outcome = new GridAgent(vision).read(List.of(PAGE_1, PAGE_2), List.of("T1", "TN"),
                List.of("TU"));

        assertThat(vision.agents).containsExactly("grid");
        assertThat(vision.pictures).containsExactly(PAGE_1, PAGE_2);
        assertThat(vision.instructions).contains("2 picture(s)").contains("search ALL pictures")
                .contains("Never guess").contains("legend (only a reading help").contains("): T1, TN")
                .contains("already uses (only a reading help): TU").doesNotContain("Re-read ONLY");
        assertThat(vision.schema).isSameAs(GridAgent.SCHEMA);
        assertThat(outcome.failure()).isNull();

        GridAgent.Reading reading = outcome.reading();
        assertThat(reading.month()).isEqualTo("2027-02");
        assertThat(reading.daysInHeader()).isEqualTo(28);
        assertThat(reading.holidays()).containsExactly(14);
        assertThat(reading.problems()).containsExactly("Seite 2 unscharf");
        assertThat(reading.rows()).extracting(GridAgent.Row::rowName).containsExactly("Test, Anna", "Beispiel, Ben");
        assertThat(reading.rows().get(1).days()).isEmpty();
    }

    @Test
    void anUnclearCellNeverKeepsACode() {
        List<Day> days = new GridAgent(new FakeVision(GRID)).read(List.of(PAGE_1), List.of(), List.of())
                .reading().rows().getFirst().days();

        assertThat(days.get(0)).isEqualTo(new Day(1, "T1", false, null, List.of("AB")));
        assertThat(days.get(1)).isEqualTo(new Day(2, null, true, "T? verwischt", List.of()));
        // the AI said unclear but still gave a code: the code is dropped, the PDL decides
        assertThat(days.get(2)).isEqualTo(new Day(3, null, true, "TN oder TU", List.of()));
        // no code but something seen = unclear
        assertThat(days.get(3).unclear()).isTrue();
        assertThat(days.get(3).code()).isNull();
    }

    @Test
    void reReadAsksOnlyForTheRowsWithTheHint() {
        FakeVision vision = new FakeVision(GRID);

        new GridAgent(vision).reRead(List.of(PAGE_1), List.of("T1"), List.of(), List.of(
                new Recheck("Test, Anna", "Ist 120,00 gedruckt, die Codes ergeben 112,50"),
                new Recheck("Beispiel, Ben", "Tag 28 fehlt")));

        assertThat(vision.agents).containsExactly("grid");
        assertThat(vision.instructions).contains("Re-read ONLY these rows")
                .contains("- Test, Anna: Ist 120,00 gedruckt, die Codes ergeben 112,50\n")
                .contains("- Beispiel, Ben: Tag 28 fehlt\n").contains("it is not the answer");
    }

    @Test
    void withoutCodesTheListSaysNone() {
        assertThat(GridAgent.instructions(1, List.of(), null)).contains("): (none)");
    }

    @Test
    void nothingRead() {
        GridAgent.Reading reading = new GridAgent(new FakeVision("""
                {"month": " ", "daysInHeader": null, "holidays": null, "rows": null, "problems": null}"""))
                .read(List.of(PAGE_1), List.of(), List.of()).reading();

        assertThat(reading.month()).isNull();
        assertThat(reading.daysInHeader()).isNull();
        assertThat(reading.holidays()).isEmpty();
        assertThat(reading.rows()).isEmpty();
        assertThat(reading.problems()).isEmpty();
    }

    @Test
    void unreadableAnswerAndAiDown() {
        GridAgent.Outcome garbage = new GridAgent(new FakeVision("{")).read(List.of(PAGE_1), List.of(), List.of());
        assertThat(garbage.reading()).isNull();
        assertThat(garbage.failure()).isEqualTo(Failure.AI_REFUSED);

        PlanVision down = (agent, pictures, instructions, schema) -> {
            throw PlanVision.Unavailable.tryLater(Failure.AI_UNAVAILABLE, null);
        };
        GridAgent.Outcome failed = new GridAgent(down).read(List.of(PAGE_1), List.of(), List.of());
        assertThat(failed.failure()).isEqualTo(Failure.AI_UNAVAILABLE);
        assertThat(failed.message()).isEqualTo(PlanVision.TRY_LATER);
    }

    @Test
    @SuppressWarnings("unchecked")
    void schemaIsStrict() {
        assertThat(GridAgent.SCHEMA).containsEntry("additionalProperties", false);
        assertThat((List<Object>) GridAgent.SCHEMA.get("required"))
                .containsExactly("month", "daysInHeader", "holidays", "rows", "problems");
        Map<String, Object> row = (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>)
                GridAgent.SCHEMA.get("properties")).get("rows")).get("items");
        Map<String, Object> day = (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>)
                row.get("properties")).get("days")).get("items");
        assertThat((List<Object>) day.get("required")).containsExactly("day", "code", "unclear", "seen", "marks");
    }
}
