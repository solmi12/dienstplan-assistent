package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.dienstplan.importer.ImportedMonth.Problem;
import de.dienstplan.importer.PlanChecker.HomeCode;

/**
 * The agents in order (A + B, C, D, E at most once) with a fake AI that answers per agent (invented people and codes,
 * no real plan, no API call).
 */
class AgentPlanReaderTest {

    static final List<PlanVision.Picture> PAGES = List.of(LegendAgentTest.PAGE_1, LegendAgentTest.PAGE_2);

    static final String LEGEND = """
            {"hasLegend": true, "problems": [], "codes": [
              {"code": "T1", "name": "Testdienst", "start": "06:00", "end": "13:30", "kind": "WORK", "hours": "7,50",
               "twoTimeRanges": false, "legendText": "T1 Testdienst 06:00-13:30 7,50"},
              {"code": "UX", "name": "Urlaub", "start": null, "end": null, "kind": "HOLIDAY", "hours": "7,50",
               "twoTimeRanges": false, "legendText": "UX Urlaub"},
              {"code": "AB", "name": "Wohnbereich A", "start": null, "end": null, "kind": "MARK", "hours": null,
               "twoTimeRanges": false, "legendText": "AB Wohnbereich A"}]}""";

    static final String PEOPLE = """
            {"problems": [], "people": [
              {"row": 1, "name": "Test, Anna", "qualificationText": "Pflegefachkraft", "qualification": "FACHKRAFT",
               "contractText": "38,50 Std./Woche", "station": null, "soll": "20,00", "saldoVm": "0,00",
               "ist": "15,00", "saldo": "-5,00"}]}""";

    /** Anna: T1 on the 1st and 2nd (= 15,00 h), Urlaub on the 3rd (0 h). */
    static final String GRID = """
            {"month": %s, "daysInHeader": 28, "holidays": [14], "problems": [], "rows": [
              {"row": 1, "rowName": "Test, Anna", "days": [%s]}]}""";

    static final String FULL_DAYS = """
            {"day": 1, "code": "T1", "unclear": false, "seen": null, "marks": []},
            {"day": 2, "code": "T1", "unclear": false, "seen": null, "marks": ["AB"]},
            {"day": 3, "code": "UX", "unclear": false, "seen": null, "marks": []}""";

    /** The 2nd is missing: the codes give 7,50, the printed Ist is 15,00. */
    static final String MISSING_DAY = """
            {"day": 1, "code": "T1", "unclear": false, "seen": null, "marks": []},
            {"day": 3, "code": "UX", "unclear": false, "seen": null, "marks": []}""";

    /** Answers per agent in order of the calls; remembers every call (calls come from two threads). */
    static final class Agents implements PlanVision {
        final Map<String, Deque<Object>> answers = new java.util.concurrent.ConcurrentHashMap<>();
        final List<String> calls = Collections.synchronizedList(new ArrayList<>());
        final List<String> gridInstructions = Collections.synchronizedList(new ArrayList<>());

        Agents answer(String agent, Object... inOrder) {
            answers.put(agent, new ArrayDeque<>(List.of(inOrder)));
            return this;
        }

        @Override
        public String read(String agent, List<Picture> pictures, String instructions, Map<String, Object> schema) {
            calls.add(agent);
            if (agent.equals(GridAgent.NAME)) {
                gridInstructions.add(instructions);
            }
            Object next = answers.get(agent).poll();
            if (next instanceof RuntimeException e) {
                throw e;
            }
            return (String) next;
        }
    }

    static final Map<String, HomeCode> NO_HOME_CODES = Map.of();

    @Test
    void readsLegendAndPeopleThenTheGridAndChecksIt() {
        Agents ai = new Agents().answer("legend", LEGEND).answer("people", PEOPLE)
                .answer("grid", GRID.formatted("\"2027-02\"", FULL_DAYS));

        AgentPlanReader.Outcome outcome = new AgentPlanReader(ai).look(PAGES, Map.of("Z9", new HomeCode(null, false)));
        ImportedMonth month = outcome.month(null);

        assertThat(ai.calls).containsExactlyInAnyOrder("legend", "people", "grid"); // no re-read: everything fits
        assertThat(ai.gridInstructions.getFirst()).contains("): T1, UX, AB").contains("already uses (only a reading help): Z9");
        assertThat(month.month()).isEqualTo(YearMonth.of(2027, 2));
        assertThat(month.holidays()).containsExactly(LocalDate.of(2027, 2, 14));
        assertThat(month.problems()).isEmpty();
        ImportedMonth.Person anna = month.people().getFirst();
        assertThat(anna.name()).isEqualTo("Test, Anna");
        assertThat(anna.title()).isEqualTo("Pflegefachkraft");
        assertThat(anna.contractText()).isEqualTo("38,50 Std./Woche");
        assertThat(anna.ist()).isEqualByComparingTo(new BigDecimal("15.00"));
        assertThat(anna.saldo()).isEqualByComparingTo(new BigDecimal("-5.00"));
        assertThat(anna.days()).extracting(ImportedMonth.Day::code).containsExactly("T1", "T1", "UX");
        assertThat(anna.days().get(1).marks()).containsExactly("AB");
        assertThat(anna.days().get(1).cell()).isEqualTo("Person 1, Tag 2");
        assertThat(outcome.legendCodes()).extracting(PlanPictureReader.LegendCode::code).containsExactly("T1", "UX", "AB");
    }

    @Test
    void aRowThatDoesNotFitIsReadOnceMoreWithTheHintAndTheSecondReadingCounts() {
        Agents ai = new Agents().answer("legend", LEGEND).answer("people", PEOPLE)
                .answer("grid", GRID.formatted("\"2027-02\"", MISSING_DAY), GRID.formatted("\"2027-02\"", FULL_DAYS));

        ImportedMonth month = new AgentPlanReader(ai).look(PAGES, NO_HOME_CODES).month(null);

        assertThat(ai.calls).filteredOn("grid"::equals).hasSize(2);
        assertThat(ai.gridInstructions.get(1)).contains("Re-read ONLY these rows")
                .contains("- Test, Anna: Ist 15,00 printed, the codes give 7,50");
        assertThat(month.problems()).isEmpty();
        assertThat(month.people().getFirst().days()).hasSize(3);
    }

    @Test
    void stillWrongAfterTheSecondReadingStaysCheckMeForThePdlAndIsNotReadAThirdTime() {
        String wrong = GRID.formatted("\"2027-02\"", MISSING_DAY);
        Agents ai = new Agents().answer("legend", LEGEND).answer("people", PEOPLE).answer("grid", wrong, wrong, wrong);

        AgentPlanReader.Outcome outcome = new AgentPlanReader(ai).look(PAGES, NO_HOME_CODES);
        ImportedMonth month = outcome.month(null);
        outcome.month(YearMonth.of(2027, 2)); // looking again (e.g. the PDL's answers) asks the AI nothing

        assertThat(ai.calls).filteredOn("grid"::equals).hasSize(2);
        assertThat(month.problems()).extracting(Problem::level, Problem::cell, Problem::message)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(Problem.Level.WARNING, "Person 1",
                        "Bitte prüfen – Test, Anna: Ist 15,00 gedruckt, die Dienstcodes ergeben 7,50"));
        assertThat(month.hasErrors()).isFalse();
    }

    @Test
    void theSecondReadingFailingKeepsTheFirstReadingWithANote() {
        Agents ai = new Agents().answer("legend", LEGEND).answer("people", PEOPLE)
                .answer("grid", GRID.formatted("\"2027-02\"", MISSING_DAY),
                        PlanVision.Unavailable.tryLater(PlanVision.Failure.AI_TIMEOUT, null));

        ImportedMonth month = new AgentPlanReader(ai).look(PAGES, NO_HOME_CODES).month(null);

        assertThat(month.hasErrors()).isFalse();
        assertThat(month.people().getFirst().days()).hasSize(2);
        assertThat(month.problems()).extracting(Problem::message).contains(
                "KI: " + AgentPlanReader.SECOND_READ_FAILED + ": " + PlanVision.TRY_LATER,
                "Bitte prüfen – Test, Anna: Ist 15,00 gedruckt, die Dienstcodes ergeben 7,50");
    }

    @Test
    void anAgentThatCannotReadStopsTheReadingWithItsMessageAndTheGridIsNotAsked() {
        Agents ai = new Agents().answer("legend", PlanVision.Unavailable.tryLater(PlanVision.Failure.AI_QUOTA, null))
                .answer("people", PEOPLE).answer("grid", GRID.formatted("\"2027-02\"", FULL_DAYS));

        ImportedMonth month = new AgentPlanReader(ai).look(PAGES, NO_HOME_CODES).month(null);

        assertThat(ai.calls).doesNotContain("grid");
        assertThat(month.hasErrors()).isTrue();
        assertThat(month.problems()).extracting(Problem::message).containsExactly(PlanVision.TRY_LATER);
    }

    @Test
    void noMonthOnThePlanUsesThePdlsAnswerAndTheDaysAreCheckedAgainstIt() {
        Agents ai = new Agents().answer("legend", LEGEND).answer("people", PEOPLE)
                .answer("grid", GRID.formatted("null", FULL_DAYS));
        AgentPlanReader.Outcome outcome = new AgentPlanReader(ai).look(PAGES, NO_HOME_CODES);

        assertThat(outcome.month(null).problems()).extracting(Problem::message)
                .containsExactly(StandardLayoutReader.MONTH_NOT_FOUND);
        ImportedMonth march = outcome.month(YearMonth.of(2027, 3));
        assertThat(march.people().getFirst().days().getFirst().date()).isEqualTo(LocalDate.of(2027, 3, 1));
        // 28 day columns, but March has 31 days: the PDL sees it
        assertThat(march.problems()).extracting(Problem::message)
                .containsExactly("Bitte prüfen: Der Plan zeigt 28 Tagesspalten, 2027-03 hat aber 31 Tage");
    }

    @Test
    void anUnclearCellAndAGridRowWithoutPersonAreShownNotDropped() {
        String days = """
                {"day": 1, "code": "T1", "unclear": false, "seen": null, "marks": []},
                {"day": 2, "code": null, "unclear": true, "seen": "T? verwischt", "marks": []}""";
        String grid = """
                {"month": "2027-02", "daysInHeader": 28, "holidays": [], "problems": [], "rows": [
                  {"row": 1, "rowName": "Test, Anna", "days": [%s]},
                  {"row": 2, "rowName": "Beispiel, Ben", "days": [
                    {"day": 5, "code": "T1", "unclear": false, "seen": null, "marks": []}]}]}""".formatted(days);
        Agents ai = new Agents().answer("legend", LEGEND).answer("people", PEOPLE).answer("grid", grid, grid);

        ImportedMonth month = new AgentPlanReader(ai).look(PAGES, NO_HOME_CODES).month(null);

        assertThat(month.people()).extracting(ImportedMonth.Person::name).containsExactly("Test, Anna", "Beispiel, Ben");
        assertThat(month.people().getFirst().days()).extracting(ImportedMonth.Day::code).containsExactly("T1");
        assertThat(month.people().get(1).days()).extracting(ImportedMonth.Day::code).containsExactly("T1");
        assertThat(month.problems()).extracting(Problem::message).containsExactly(
                "Bitte prüfen – Test, Anna: Tag 2 nicht sicher lesbar (zu sehen: „T? verwischt“)",
                "Bitte prüfen – Beispiel, Ben: Name „Beispiel, Ben“ passt zu keiner gelesenen Person");
    }
}
