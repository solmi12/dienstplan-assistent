package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.dienstplan.importer.ImportedMonth.Contract;
import de.dienstplan.importer.SheetGrid.GridCell;

/**
 * The reader with a hand-built grid and a layout that is not the standard one (step A of "import of any layout"):
 * a running number in column A, names in column B, no weekday row, Soll right of the days. Invented names.
 */
class GridReaderTest {

    private static final YearMonth FEBRUARY = YearMonth.of(2027, 2);

    @Test
    void readsWhereverTheLayoutSays() {
        List<List<GridCell>> rows = new ArrayList<>();
        List<String> header = new ArrayList<>(List.of("Nr", "Name"));
        for (int d = 1; d <= 28; d++) {
            header.add(String.valueOf(d));
        }
        header.add("Soll");
        rows.add(cells(header));
        List<String> anna = new ArrayList<>(List.of("1", "Muster, Anna", "F6 AB", "UR"));
        while (anna.size() < 30) {
            anna.add("");
        }
        anna.add("140,5");
        rows.add(cells(anna));
        rows.add(cells(List.of("", "Pflegefachkraft", "", "")));
        rows.add(cells(List.of("", "38,50 Std./Woche")));
        SheetGrid grid = new SheetGrid("Plan", rows);

        Layout layout = new Layout("Plan", FEBRUARY, 0, 2, null, 1, 1, new Layout.Field(1, 1), new Layout.Field(1, null),
                new Layout.Field(30, 0), null, null, null);
        ImportedMonth month = new GridReader(grid, layout).read();

        assertThat(month.problems()).isEmpty();
        assertThat(month.people()).singleElement().satisfies(p -> {
            assertThat(p.name()).isEqualTo("Muster, Anna");
            assertThat(p.title()).isEqualTo("Pflegefachkraft");
            assertThat(p.contract()).isEqualTo(new Contract(new java.math.BigDecimal("38.5"), Contract.Period.WOCHE));
            assertThat(p.soll()).isEqualByComparingTo("140.5");
            assertThat(p.days()).hasSize(28);
            assertThat(p.days().get(0).code()).isEqualTo("F6");
            assertThat(p.days().get(0).marks()).containsExactly("AB");
            assertThat(p.days().get(0).cell()).isEqualTo("C2");
            assertThat(p.days().get(1).code()).isEqualTo("UR");
            assertThat(p.days().get(2).code()).isNull();
        });
    }

    /**
     * Rows per person left empty (automatic standard layout blocks) on a one-row-per-person file: the row below the name is
     * the next person, not a title. Asked instead of merging the two (would lose the second person silently).
     */
    @Test
    void automaticBlocksDoNotSwallowTheNextPerson() {
        List<List<GridCell>> rows = new ArrayList<>();
        List<String> header = new ArrayList<>(List.of("Nr", "Name", "Vertrag"));
        for (int d = 1; d <= 28; d++) {
            header.add(String.valueOf(d));
        }
        rows.add(cells(header));
        rows.add(cells(List.of("1", "Muster, Anna", "38,50 Std./Woche", "F6")));
        rows.add(cells(List.of("2", "Beispiel, Ben", "20,00 Std./Woche", "", "F6")));
        SheetGrid grid = new SheetGrid("Plan", rows);

        Layout automatic = new Layout("Plan", FEBRUARY, 0, 3, null, 1, 1, null, null, null, new Layout.Field(2, null),
                null, null, null, null);
        ImportedMonth month = new GridReader(grid, automatic).read();
        assertThat(month.people()).isEmpty();
        assertThat(month.problems()).filteredOn(p -> p.level() == ImportedMonth.Problem.Level.ERROR).singleElement().satisfies(p -> {
            assertThat(p.cell()).isEqualTo("B3");
            assertThat(p.message()).startsWith("In Zelle B3 steht „Beispiel, Ben“ unter „Muster, Anna“");
        });

        Layout oneRow = new Layout("Plan", FEBRUARY, 0, 3, null, 1, 1, null, 1, null, new Layout.Field(2, null),
                null, null, null, null);
        assertThat(new GridReader(grid, oneRow).read().people()).extracting(ImportedMonth.Person::name)
                .containsExactly("Muster, Anna", "Beispiel, Ben");

        // with the title below the name (as the standard layout has it) the row below is the title, as before
        Layout withTitle = new Layout("Plan", FEBRUARY, 0, 3, null, 1, 1, null, null, new Layout.Field(1, 1),
                new Layout.Field(2, null), null, null, null, null);
        assertThat(new GridReader(grid, withTitle).read().people()).singleElement()
                .satisfies(p -> assertThat(p.title()).isEqualTo("Beispiel, Ben"));
    }

    /**
     * One row per person as the PDL showed it (step B): days written as dates, the contract in column C of the
     * name row, a line "Nachtdienst" between the people and a sum row below the last person.
     */
    @Test
    void oneRowPerPersonWithDatesAsDaysAndALastRow() {
        List<List<GridCell>> rows = new ArrayList<>();
        List<GridCell> header = new ArrayList<>(cells(List.of("Nr", "Name", "Vertrag")));
        for (int d = 1; d <= 28; d++) {
            java.time.LocalDate date = FEBRUARY.atDay(d);
            header.add(new GridCell(date.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.")), 46_000d + d, date));
        }
        rows.add(header);
        rows.add(cells(List.of("1", "Muster, Anna", "38,50 Std./Woche", "F6 AB", "UR")));
        rows.add(cells(List.of("", "Nachtdienst")));
        rows.add(cells(List.of("2", "Beispiel, Ben", "20,00 Std./Woche", "", "N")));
        rows.add(cells(List.of("", "Summe", "", "1", "2")));
        SheetGrid grid = new SheetGrid("Plan", rows);

        LayoutDto shown = new LayoutDto(null, 1, "D", null, "B", 2, 4, 1, null, new LayoutDto.FieldDto("C", 1),
                null, null, null, null);
        assertThat(shown.problems()).isEmpty();
        ImportedMonth month = new GridReader(grid, shown.toLayout("Plan", FEBRUARY)).read();

        assertThat(month.problems()).extracting(ImportedMonth.Problem::message)
                .containsExactly("Spalte \"Soll\" nicht gefunden: Soll und Saldo VM fehlen");
        assertThat(month.people()).extracting(ImportedMonth.Person::name).containsExactly("Muster, Anna", "Beispiel, Ben");
        assertThat(month.people().get(0).days().get(0).code()).isEqualTo("F6");
        assertThat(month.people().get(0).days().get(0).marks()).containsExactly("AB");
        assertThat(month.people().get(0).days().get(0).cell()).isEqualTo("D2");
        assertThat(month.people().get(0).title()).isNull();
        assertThat(month.people().get(1).contract().hours()).isEqualByComparingTo("20");
        assertThat(month.people().get(1).days().get(1).code()).isEqualTo("N");
        assertThat(month.people().get(1).days().get(1).marks()).isEmpty(); // the sum row is not his
        assertThat(month.people().get(1).row()).isEqualTo(4);
    }

    @Test
    void fixedRowsPerPersonTakeTheRowsBelowAsMarks() {
        List<List<GridCell>> rows = new ArrayList<>();
        List<String> header = new ArrayList<>(List.of("Name"));
        for (int d = 1; d <= 28; d++) {
            header.add(d + ".");
        }
        rows.add(cells(header));
        rows.add(cells(List.of("Muster, Anna", "F6")));
        rows.add(cells(List.of("Pflegefachkraft", "AB")));
        rows.add(cells(List.of("Beispiel, Ben", "S")));
        rows.add(cells(List.of("", "NB")));
        SheetGrid grid = new SheetGrid("Plan", rows);

        Layout layout = new LayoutDto(null, 1, "B", null, "A", 2, null, 2, new LayoutDto.FieldDto("A", 2), null,
                null, null, null, null).toLayout("Plan", FEBRUARY);
        ImportedMonth month = new GridReader(grid, layout).read();

        assertThat(month.people()).extracting(ImportedMonth.Person::name).containsExactly("Muster, Anna", "Beispiel, Ben");
        assertThat(month.people().get(0).title()).isEqualTo("Pflegefachkraft");
        assertThat(month.people().get(0).days().get(0).marks()).containsExactly("AB");
        assertThat(month.people().get(1).days().get(0).marks()).containsExactly("NB");
    }

    @Test
    void aNumberInTheNameColumnAsksForTheRightColumn() {
        List<List<GridCell>> rows = new ArrayList<>();
        List<String> header = new ArrayList<>(List.of("Nr", "Name"));
        for (int d = 1; d <= 28; d++) {
            header.add(String.valueOf(d));
        }
        rows.add(cells(header));
        rows.add(cells(List.of("1", "Muster, Anna", "F6")));
        Layout wrongColumn = new LayoutDto(null, 1, "C", null, "A", 2, null, 1, null, null, null, null, null, null)
                .toLayout("Plan", FEBRUARY);

        ImportedMonth month = new GridReader(new SheetGrid("Plan", rows), wrongColumn).read();

        assertThat(month.hasErrors()).isTrue();
        assertThat(month.problems().getLast().message()).isEqualTo("Aufbau der Datei nicht erkannt: In Zelle A2 steht „1“ "
                + "statt eines Namens. Bitte zeigen, in welcher Spalte die Namen stehen und wie viele Zeilen jede Person hat.");
    }

    /**
     * Step D: a day cell with only a colour keeps it, unless the colour decorates the row (same as the name cell),
     * the day's header (weekend) or more than half of the people that day. A cell with text never has a colour.
     */
    @Test
    void onlyColoursThatMayMeanSomethingAreKept() {
        String orange = "FFC000";
        String weekend = "D9D9D9";
        String stripe = "EEEEEE";
        String green = "92D050";
        List<List<GridCell>> rows = new ArrayList<>();
        List<GridCell> header = new ArrayList<>(cells(List.of("Name")));
        for (int d = 1; d <= 28; d++) {
            header.add(new GridCell(String.valueOf(d), null, null, d == 6 ? weekend : null));
        }
        rows.add(header);
        // Anna: F6 on an orange cell (text wins), orange on day 2, weekend grey on day 6, green on day 3
        rows.add(row(new GridCell("Muster, Anna", null, null), new GridCell("F6", null, null, orange),
                coloured(orange), coloured(green), empty(), empty(), coloured(weekend)));
        // Ben: striped row (name and days grey), orange on day 4, green on day 3
        rows.add(row(new GridCell("Beispiel, Ben", null, null, stripe), new GridCell("S", null, null, stripe),
                coloured(stripe), coloured(green), coloured(orange)));
        rows.add(row(new GridCell("Probe, Cara", null, null), new GridCell("N", null, null), empty(), coloured(green)));
        rows.add(row(new GridCell("Test, Dora", null, null), new GridCell("F6", null, null)));
        Layout layout = new LayoutDto(null, 1, "B", null, "A", 2, null, 1, null, null, null, null, null, null)
                .toLayout("Plan", FEBRUARY);

        ImportedMonth month = new GridReader(new SheetGrid("Plan", rows), layout).read();

        assertThat(colours(month.people().get(0))).containsExactly("2:" + orange);
        assertThat(colours(month.people().get(1))).containsExactly("4:" + orange);
        assertThat(colours(month.people().get(2))).isEmpty(); // green on day 3: 3 of 4 people = the column's colour
        assertThat(month.people().get(0).days().get(0).code()).isEqualTo("F6");
    }

    private static List<String> colours(ImportedMonth.Person p) {
        return p.days().stream().filter(d -> d.colour() != null).map(d -> d.date().getDayOfMonth() + ":" + d.colour()).toList();
    }

    private static List<GridCell> row(GridCell... cells) {
        return List.of(cells);
    }

    private static GridCell coloured(String fill) {
        return new GridCell("", null, null, fill);
    }

    private static GridCell empty() {
        return GridCell.EMPTY;
    }

    private static List<GridCell> cells(List<String> texts) {
        return texts.stream().map(t -> new GridCell(t, null, null)).toList();
    }
}
