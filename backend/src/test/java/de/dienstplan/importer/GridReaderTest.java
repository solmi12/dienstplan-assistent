package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.dienstplan.importer.ImportedMonth.Contract;
import de.dienstplan.importer.SheetGrid.GridCell;

/**
 * The reader with a hand-built grid and a layout that is not the MediFox one (step A of "import of any layout"):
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

    private static List<GridCell> cells(List<String> texts) {
        return texts.stream().map(t -> new GridCell(t, null, null)).toList();
    }
}
