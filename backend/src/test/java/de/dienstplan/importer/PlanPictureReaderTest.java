package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.dienstplan.importer.ImportedMonth.Contract;
import de.dienstplan.importer.ImportedMonth.Person;
import de.dienstplan.importer.ImportedMonth.Problem;

/** The photo/PDF reader with a fake AI that answers fixed JSON (invented people, no real plan). */
class PlanPictureReaderTest {

    static final PlanVision.Picture PHOTO = new PlanVision.Picture("image/jpeg", new byte[] {1, 2, 3});

    /** Answers the given JSON and remembers what it was asked. */
    static final class FakeVision implements PlanVision {
        final String answer;
        final List<List<Picture>> pictures = new ArrayList<>();
        String instructions;
        Map<String, Object> schema;

        FakeVision(String answer) {
            this.answer = answer;
        }

        @Override
        public String read(List<Picture> pictures, String instructions, Map<String, Object> schema) {
            this.pictures.add(pictures);
            this.instructions = instructions;
            this.schema = schema;
            return answer;
        }
    }

    static final String PLAN = """
            {"month": "2027-02", "holidays": [14, 40],
             "people": [
               {"name": "Test, Anna", "title": "Pflegefachkraft", "contractText": "38,50 Std./Woche",
                "soll": "154,00", "saldoVm": "-3,75", "ist": "150,25", "saldo": "-7,50",
                "days": [{"day": 2, "code": "F6", "marks": ["AB"], "unsure": false},
                         {"day": 1, "code": "UR", "marks": [], "unsure": false}]},
               {"name": "Test, Berta", "title": null, "contractText": null, "soll": null, "saldoVm": null,
                "ist": null, "saldo": null,
                "days": [{"day": 3, "code": "N", "marks": [" ", "FW"], "unsure": true}]}
             ],
             "problems": ["rechter Rand abgeschnitten"]}
            """;

    @Test
    void readsPeopleDaysAndNumbersAsWritten() {
        FakeVision ai = new FakeVision(PLAN);
        ImportedMonth month = new PlanPictureReader(ai).read(List.of(PHOTO, PHOTO), null, List.of("F6", "N"));

        assertThat(month.month()).isEqualTo(YearMonth.of(2027, 2));
        assertThat(month.holidays()).containsExactly(LocalDate.of(2027, 2, 14)); // day 40 does not exist
        assertThat(month.hasErrors()).isFalse();
        Person anna = month.people().getFirst();
        assertThat(anna.name()).isEqualTo("Test, Anna");
        assertThat(anna.title()).isEqualTo("Pflegefachkraft");
        assertThat(anna.contract().hours()).isEqualByComparingTo("38.50");
        assertThat(anna.contract().period()).isEqualTo(Contract.Period.WOCHE);
        assertThat(anna.soll()).isEqualByComparingTo("154");
        assertThat(anna.saldoVm()).isEqualByComparingTo("-3.75");
        assertThat(anna.ist()).isEqualByComparingTo("150.25");
        assertThat(anna.saldo()).isEqualByComparingTo("-7.50");
        assertThat(anna.row()).isEqualTo(1);
        // days sorted by date, codes and marks as written
        assertThat(anna.days()).extracting(ImportedMonth.Day::code).containsExactly("UR", "F6");
        assertThat(anna.days().get(1).marks()).containsExactly("AB");
        assertThat(anna.days().get(1).cell()).isEqualTo("Person 1, Tag 2");
        Person berta = month.people().get(1);
        assertThat(berta.contract()).isNull();
        assertThat(berta.row()).isEqualTo(2);
        assertThat(berta.days().getFirst().marks()).containsExactly("FW");

        // the AI's own notes and the unsure cell are warnings for the PDL
        assertThat(month.problems()).extracting(Problem::message).containsExactly(
                "KI: rechter Rand abgeschnitten",
                "Test, Berta, 3.2.: „N“ unsicher gelesen – bitte prüfen");
        assertThat(month.problems()).allMatch(p -> p.level() == Problem.Level.WARNING);

        // asked once with both pictures, the home's codes as a reading help
        assertThat(ai.pictures).containsExactly(List.of(PHOTO, PHOTO));
        assertThat(ai.instructions).contains("2 picture(s)").contains("ONE plan").contains("F6, N").contains("Never guess");
    }

    @Test
    void schemaIsStrict() {
        assertStrict(PlanPictureReader.SCHEMA);
    }

    @SuppressWarnings("unchecked")
    private static void assertStrict(Map<String, Object> schema) {
        if ("object".equals(schema.get("type"))) {
            Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
            assertThat(schema.get("additionalProperties")).isEqualTo(false);
            assertThat((List<String>) schema.get("required")).containsExactlyElementsOf(properties.keySet());
            properties.values().forEach(p -> assertStrict((Map<String, Object>) p));
        }
        if ("array".equals(schema.get("type"))) {
            assertStrict((Map<String, Object>) schema.get("items"));
        }
    }

    @Test
    void oddDaysAndRepeatedPeopleAreWarnings() {
        String json = """
                {"month": "2027-02", "holidays": [], "problems": [],
                 "people": [
                   {"name": " Test, Anna ", "title": "", "contractText": "viel", "soll": "ca. 150", "saldoVm": null,
                    "ist": null, "saldo": null,
                    "days": [{"day": 30, "code": "F6", "marks": [], "unsure": false},
                             {"day": 4, "code": "F6", "marks": [], "unsure": false},
                             {"day": 4, "code": "S1", "marks": [], "unsure": false},
                             {"day": 5, "code": " ", "marks": [], "unsure": true}]},
                   {"name": "Test, Anna", "title": null, "contractText": null, "soll": null, "saldoVm": null,
                    "ist": null, "saldo": null, "days": []},
                   {"name": "  ", "title": null, "contractText": null, "soll": null, "saldoVm": null,
                    "ist": null, "saldo": null, "days": []}
                 ]}
                """;
        ImportedMonth month = new PlanPictureReader(new FakeVision(json)).read(List.of(PHOTO), null, List.of());

        assertThat(month.people()).hasSize(2); // the person without a name is left out
        Person anna = month.people().getFirst();
        assertThat(anna.name()).isEqualTo("Test, Anna");
        assertThat(anna.title()).isNull();
        assertThat(anna.contractText()).isEqualTo("viel");
        assertThat(anna.contract()).isNull();
        assertThat(anna.soll()).isNull();
        assertThat(anna.days()).extracting(ImportedMonth.Day::code).containsExactly("F6", null);
        assertThat(month.problems()).extracting(Problem::message).containsExactly(
                "Test, Anna: Soll „ca. 150“ nicht verstanden",
                "Test, Anna: Tag 30 gibt es im Monat nicht – nicht übernommen",
                "Test, Anna: Tag 4 zweimal gelesen – der erste Eintrag zählt",
                "Test, Anna, 5.2.: „leer“ unsicher gelesen – bitte prüfen",
                "Test, Anna steht mehrmals auf den Bildern – bitte prüfen");
        assertThat(month.hasErrors()).isFalse();
    }

    @Test
    void withoutMonthThePdlIsAskedOrHerAnswerIsUsed() {
        String json = PLAN.replace("\"2027-02\"", "null");
        ImportedMonth asked = new PlanPictureReader(new FakeVision(json)).read(List.of(PHOTO), null, List.of());
        assertThat(asked.month()).isNull();
        assertThat(asked.problems().getFirst())
                .isEqualTo(new Problem(Problem.Level.ERROR, null, StandardLayoutReader.MONTH_NOT_FOUND));

        ImportedMonth answered = new PlanPictureReader(new FakeVision(json))
                .read(List.of(PHOTO), YearMonth.of(2027, 3), List.of());
        assertThat(answered.month()).isEqualTo(YearMonth.of(2027, 3));
        assertThat(answered.people()).hasSize(2);
    }

    @Test
    void noPlanUnreadableAnswerOrNoAiAreErrors() {
        ImportedMonth empty = new PlanPictureReader(new FakeVision(
                "{\"month\": \"2027-02\", \"holidays\": [], \"people\": [], \"problems\": []}"))
                .read(List.of(PHOTO), null, List.of());
        assertThat(empty.problems()).extracting(Problem::message).containsExactly(PlanPictureReader.NO_PLAN);
        assertThat(empty.hasErrors()).isTrue();

        ImportedMonth garbage = new PlanPictureReader(new FakeVision("not json")).read(List.of(PHOTO), null, List.of());
        assertThat(garbage.problems()).extracting(Problem::message)
                .containsExactly("Die Antwort der KI war nicht lesbar – bitte noch einmal versuchen");

        PlanVision down = (pictures, instructions, schema) -> {
            throw new PlanVision.Unavailable("Testtext KI weg");
        };
        ImportedMonth failed = new PlanPictureReader(down).read(List.of(PHOTO), null, List.of());
        assertThat(failed.problems()).containsExactly(new Problem(Problem.Level.ERROR, null, "Testtext KI weg"));
    }

    @Test
    void claudeWithoutKeySaysItIsNotSetUp() {
        ClaudePlanVision vision = new ClaudePlanVision("", "claude-opus-5-5");
        assertThatThrownBy(() -> vision.read(List.of(PHOTO), "x", PlanPictureReader.SCHEMA))
                .isInstanceOf(PlanVision.Unavailable.class)
                .hasMessage("Der Import von Fotos und PDF ist nicht eingerichtet (ANTHROPIC_API_KEY fehlt)");
    }
}
