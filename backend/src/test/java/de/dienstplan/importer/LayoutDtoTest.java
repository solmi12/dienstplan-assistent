package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;

import org.junit.jupiter.api.Test;

import de.dienstplan.importer.LayoutDto.FieldDto;
import de.dienstplan.web.FieldProblemsException.Problem;

/** The layout as the PDL shows it: Excel rows and column letters, readable German messages per field. */
class LayoutDtoTest {

    private static final YearMonth FEBRUARY = YearMonth.of(2027, 2);

    @Test
    void theStandardLayoutInExcelTerms() {
        Layout detected = new Layout("Dienstplan", FEBRUARY, 3, 2, 4, 0, 5, new Layout.Field(0, 1), new Layout.Field(0, null),
                new Layout.Field(1, 0), new Layout.Field(1, 1), new Layout.Field(33, 0), new Layout.Field(34, 0));

        LayoutDto dto = LayoutDto.of(detected);

        assertThat(dto).isEqualTo(new LayoutDto("Dienstplan", 4, "C", 5, "A", 6, null, null, new FieldDto("A", 2),
                new FieldDto("A", null), new FieldDto("B", 1), new FieldDto("B", 2), new FieldDto("AH", 1), new FieldDto("AI", 1)));
        assertThat(dto.problems()).isEmpty();
        assertThat(dto.toLayout("Dienstplan", FEBRUARY)).isEqualTo(detected); // sent back unchanged = the same
    }

    @Test
    void missingAndWrongValuesAreNamedAtTheirField() {
        LayoutDto dto = new LayoutDto(null, null, "1", 0, " ", 2, null, 11, null, null,
                new FieldDto("ZZZZ", 1), null, new FieldDto("D", null), null);

        assertThat(dto.problems()).containsExactly(
                new Problem("layout.dayHeaderRow", "Zeile mit den Tagen: bitte angeben"),
                new Problem("layout.firstDayColumn", "Spalte von Tag 1: „1“ ist keine Spalte (z. B. A, B, AF)"),
                new Problem("layout.weekdayRow", "Zeile mit den Wochentagen: keine gültige Zeilennummer"),
                new Problem("layout.nameColumn", "Spalte mit den Namen: bitte angeben"),
                new Problem("layout.rowsPerPerson", "Zeilen pro Person: 1 bis 10"),
                new Problem("layout.soll.column", "Soll, Spalte: „ZZZZ“ ist keine Spalte (z. B. A, B, AF)"),
                new Problem("layout.ist.row", "Ist, Zeile: bitte angeben (1 = Zeile mit dem Namen)"));
    }

    @Test
    void rowsMustFitTogether() {
        LayoutDto dto = new LayoutDto(null, 4, "c", 4, "C", 3, 2, 2, new FieldDto("A", 3), null, null, null, null, null);

        assertThat(dto.problems()).containsExactly(
                new Problem("layout.firstPersonRow", "Die erste Person muss unter der Zeile mit den Tagen stehen"),
                new Problem("layout.weekdayRow", "Die Wochentage müssen in einer anderen Zeile stehen als die Tage"),
                new Problem("layout.lastPersonRow", "Die letzte Zeile darf nicht über der ersten Person liegen"),
                new Problem("layout.nameColumn", "Namen und Tag 1 können nicht in derselben Spalte stehen"),
                new Problem("layout.title.row", "Titel, Zeile: 1 bis 2, so viele Zeilen hat jede Person"));
    }

    @Test
    void aFirstNameColumnIsCheckedAndLeftOutOfTheSavedJsonWhenThereIsNone() {
        LayoutDto two = new LayoutDto(null, 3, "D", null, "B", 4, null, 1, null, null, null, null, null, null, "c");
        assertThat(two.problems()).isEmpty();
        assertThat(two.toLayout("Plan", FEBRUARY).firstNameColumn()).isEqualTo(2);
        assertThat(LayoutDto.of(two.toLayout("Plan", FEBRUARY)).firstNameColumn()).isEqualTo("C");

        LayoutDto same = new LayoutDto(null, 3, "D", null, "B", 4, null, 1, null, null, null, null, null, null, "b");
        assertThat(same.problems()).containsExactly(
                new Problem("layout.firstNameColumn", "Vornamen und Nachnamen müssen in verschiedenen Spalten stehen"));
        LayoutDto wrong = new LayoutDto(null, 3, "D", null, "B", 4, null, 1, null, null, null, null, null, null, "1");
        assertThat(wrong.problems()).containsExactly(
                new Problem("layout.firstNameColumn", "Spalte mit den Vornamen: „1“ ist keine Spalte (z. B. A, B, AF)"));

        // layouts saved before the field existed are stored without it: the same layout must stay the same JSON
        tools.jackson.databind.ObjectMapper json = new tools.jackson.databind.ObjectMapper();
        String one = json.writeValueAsString(new LayoutDto(null, 3, "D", null, "B", 4, null, 1, null, null, null,
                null, null, null));
        assertThat(one).doesNotContain("firstNameColumn");
        assertThat(json.writeValueAsString(two)).contains("\"firstNameColumn\":\"c\"");
    }
}
