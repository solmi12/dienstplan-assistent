package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.dienstplan.importer.LegendAgentTest.FakeVision;
import de.dienstplan.importer.PeopleAgent.Person;
import de.dienstplan.importer.PlanVision.Failure;
import de.dienstplan.rules.QualificationGroup;

/** PeopleAgent with a fake AI that answers fixed JSON (invented people, no real plan). */
class PeopleAgentTest {

    static final PlanVision.Picture PAGE_1 = LegendAgentTest.PAGE_1;
    static final PlanVision.Picture PAGE_2 = LegendAgentTest.PAGE_2;

    static final String PEOPLE = """
            {"problems": ["Ist von Person 3 abgeschnitten", " "],
             "people": [
               {"row": 1, "name": " Test, Anna ", "qualificationText": "Krankenschwester/Krankenpfleger",
                "qualification": "FACHKRAFT", "contractText": "40,00 Std./Woche", "station": null,
                "soll": "176,00", "saldoVm": "-3,75", "ist": "180,00", "saldo": "0,25"},
               {"row": 2, "name": "Beispiel, Ben", "qualificationText": "Pflegehilfskraft",
                "qualification": "HELFER", "contractText": "104,00 Std./Jahr", "station": "AB",
                "soll": "8,00", "saldoVm": "", "ist": null, "saldo": null},
               {"row": 3, "name": "Muster, Carla", "qualificationText": "Betreuung",
                "qualification": "OTHER", "contractText": null, "station": null,
                "soll": null, "saldoVm": null, "ist": null, "saldo": null},
               {"row": 4, "name": " ", "qualificationText": null, "qualification": null, "contractText": null,
                "station": null, "soll": null, "saldoVm": null, "ist": null, "saldo": null}
             ]}""";

    @Test
    void sendsAllPagesAsAgentPeopleAndReadsEveryPersonAsWritten() {
        FakeVision vision = new FakeVision(PEOPLE);

        PeopleAgent.Outcome outcome = new PeopleAgent(vision).read(List.of(PAGE_1, PAGE_2));

        assertThat(vision.agents).containsExactly("people");
        assertThat(vision.pictures).containsExactly(PAGE_1, PAGE_2);
        assertThat(vision.instructions).contains("2 picture(s)").contains("search the WHOLE")
                .contains("Never decide it from the name").contains("Never guess");
        assertThat(vision.schema).isSameAs(PeopleAgent.SCHEMA);
        assertThat(outcome.failure()).isNull();

        List<Person> people = outcome.reading().people();
        assertThat(people).extracting(Person::name).containsExactly("Test, Anna", "Beispiel, Ben", "Muster, Carla");
        assertThat(people.get(0)).isEqualTo(new Person(1, "Test, Anna", "Krankenschwester/Krankenpfleger",
                QualificationGroup.FACHKRAFT, "40,00 Std./Woche", null, "176,00", "-3,75", "180,00", "0,25"));
        assertThat(people.get(1).qualification()).isEqualTo(QualificationGroup.HELFER);
        assertThat(people.get(1).station()).isEqualTo("AB");
        assertThat(people.get(1).saldoVm()).isNull();
        assertThat(outcome.reading().problems()).containsExactly("Ist von Person 3 abgeschnitten");
    }

    @Test
    void unknownGroupBecomesNullSoThePdlIsAskedTheRestIsKept() {
        Person carla = new PeopleAgent(new FakeVision(PEOPLE)).read(List.of(PAGE_1)).reading().people().get(2);

        assertThat(carla.qualification()).isNull();
        assertThat(carla.qualificationText()).isEqualTo("Betreuung");
    }

    @Test
    void nothingRead() {
        PeopleAgent.Reading reading = new PeopleAgent(new FakeVision("{\"people\": null, \"problems\": null}"))
                .read(List.of(PAGE_1)).reading();

        assertThat(reading.people()).isEmpty();
        assertThat(reading.problems()).isEmpty();
    }

    @Test
    void unreadableAnswer() {
        PeopleAgent.Outcome outcome = new PeopleAgent(new FakeVision("[1, 2")).read(List.of(PAGE_1));

        assertThat(outcome.reading()).isNull();
        assertThat(outcome.failure()).isEqualTo(Failure.AI_REFUSED);
        assertThat(outcome.message()).contains("nicht lesbar");
    }

    @Test
    void aiNotReachableKeepsTheFailureKind() {
        PlanVision down = (agent, pictures, instructions, schema) -> {
            throw PlanVision.Unavailable.tryLater(Failure.AI_TIMEOUT, null);
        };

        PeopleAgent.Outcome outcome = new PeopleAgent(down).read(List.of(PAGE_1));

        assertThat(outcome.reading()).isNull();
        assertThat(outcome.failure()).isEqualTo(Failure.AI_TIMEOUT);
        assertThat(outcome.message()).isEqualTo(PlanVision.TRY_LATER);
    }

    @Test
    @SuppressWarnings("unchecked")
    void schemaIsStrictAndOffersTheFiveGroupsOrNull() {
        assertThat(PeopleAgent.SCHEMA).containsEntry("additionalProperties", false);
        Map<String, Object> person = (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>)
                PeopleAgent.SCHEMA.get("properties")).get("people")).get("items");
        assertThat((List<Object>) person.get("required")).containsExactly("row", "name", "qualificationText",
                "qualification", "contractText", "station", "soll", "saldoVm", "ist", "saldo");
        Map<String, Object> qualification = (Map<String, Object>) ((Map<String, Object>) person.get("properties"))
                .get("qualification");
        assertThat(qualification.get("anyOf").toString())
                .contains("FACHKRAFT, HELFER, AZUBI, VERWALTUNG, SONSTIGE").contains("null");
    }
}
