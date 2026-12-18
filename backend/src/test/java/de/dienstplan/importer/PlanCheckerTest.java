package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.dienstplan.importer.GridAgent.Day;
import de.dienstplan.importer.GridAgent.Row;
import de.dienstplan.importer.PeopleAgent.Person;
import de.dienstplan.importer.PlanChecker.HomeCode;
import de.dienstplan.importer.PlanChecker.Issue;
import de.dienstplan.importer.PlanChecker.Result;
import de.dienstplan.importer.PlanChecker.RowCheck;
import de.dienstplan.importer.PlanPictureReader.LegendCode;

/** Invented names, codes and hours only. */
class PlanCheckerTest {

    static final YearMonth FEB = YearMonth.of(2027, 2);

    /** Legend: Q1 = 8,00 h, QU = Urlaub (prints 8,00, counts 0), QM = mark with no hours, QB = mark 1,50 h. */
    static final List<LegendCode> LEGEND = List.of(
            new LegendCode("Q1", "Testdienst", "06:00", "14:30", "WORK", "8,00", false, "Q1 Testdienst 8,00"),
            new LegendCode("QU", "Testurlaub", null, null, "HOLIDAY", "8,00", false, "QU Testurlaub 8,00"),
            new LegendCode("QM", "Teststation", null, null, "MARK", null, false, "QM Teststation"),
            new LegendCode("QB", "Testbesprechung", null, null, "MARK", "1,50", false, "QB Testbesprechung 1,50"));

    static Day day(int d, String code, String... marks) {
        return new Day(d, code, false, null, List.of(marks));
    }

    static Person person(String name, String soll, String saldoVm, String ist, String saldo) {
        return new Person(1, name, null, null, null, null, soll, saldoVm, ist, saldo);
    }

    static Result check(List<Row> rows, List<Person> people) {
        return check(rows, people, Map.of());
    }

    static Result check(List<Row> rows, List<Person> people, Map<String, HomeCode> home) {
        return PlanChecker.check(FEB, new GridAgent.Reading("2027-02", 28, List.of(), rows, List.of()),
                new PeopleAgent.Reading(people, List.of()), LEGEND, home);
    }

    static RowCheck only(Result r) {
        assertThat(r.rows()).hasSize(1);
        return r.rows().getFirst();
    }

    @Test
    void cleanRowIsOk() {
        // 2 x Q1 (16) + QB mark (1,50) + QM mark (0) + Urlaub (0) = 17,50
        Row row = new Row(1, "Test, Anna", List.of(day(1, "Q1", "QM"), day(2, "Q1", "QB"), day(3, "QU")));

        RowCheck r = only(check(List.of(row), List.of(person("Test, Anna", "160,00", "2,00", "17,50", "-140,50"))));

        assertThat(r.issues()).isEmpty();
        assertThat(r.codeHours()).isEqualByComparingTo("17.50");
        assertThat(r.holidayDays()).isEqualTo(1);
        assertThat(r.person()).isNotNull();
    }

    @Test
    void urlaubAddsNoHoursEvenIfTheLegendPrintsSome() {
        Row row = new Row(1, "Test, Anna", List.of(day(1, "QU"), day(2, "QU")));

        RowCheck r = only(check(List.of(row), List.of(person("Test, Anna", null, null, "0,00", null))));

        assertThat(r.issues()).isEmpty();
        assertThat(r.codeHours()).isEqualByComparingTo("0");
        assertThat(r.holidayDays()).isEqualTo(2);
    }

    @Test
    void istMustMatchTheCodeHoursExactly() {
        Row row = new Row(1, "Test, Anna", List.of(day(1, "Q1")));

        RowCheck r = only(check(List.of(row), List.of(person("Test, Anna", null, null, "8,01", null))));

        assertThat(r.issues()).singleElement().extracting(Issue::text).asString()
                .isEqualTo("Ist 8,01 gedruckt, die Dienstcodes ergeben 8,00");
        assertThat(r.issues().getFirst().hint()).contains("Ist 8,01 printed, the codes give 8,00");
    }

    @Test
    void istIsNeverComparedWithSoll() {
        // Ist 8,00 is far below Soll 160,00: not an error; the formula holds: -152 = 0 + 8 - 160
        Row row = new Row(1, "Test, Anna", List.of(day(1, "Q1")));

        RowCheck r = only(check(List.of(row), List.of(person("Test, Anna", "160,00", "0,00", "8,00", "-152,00"))));

        assertThat(r.issues()).isEmpty();
    }

    @Test
    void saldoFormulaIsChecked() {
        Row row = new Row(1, "Test, Anna", List.of(day(1, "Q1")));

        RowCheck r = only(check(List.of(row), List.of(person("Test, Anna", "10,00", "1,00", "8,00", "0,00"))));

        assertThat(r.issues()).singleElement().satisfies(i -> {
            assertThat(i.text()).isEqualTo("Saldo 0,00 gedruckt, Saldo VM + Ist − Soll ergibt -1,00");
            assertThat(i.hint()).isNull(); // reading the grid again cannot fix printed numbers
        });
    }

    @Test
    void formulaIsSkippedWhenANumberIsNotPrinted() {
        Row row = new Row(1, "Test, Anna", List.of(day(1, "Q1")));

        assertThat(only(check(List.of(row), List.of(person("Test, Anna", "10,00", null, "8,00", "0,00")))).issues())
                .isEmpty();
    }

    @Test
    void noIstMeansNoHoursCheck() {
        Row row = new Row(1, "Test, Anna", List.of(day(1, "Q1")));

        assertThat(only(check(List.of(row), List.of(person("Test, Anna", null, null, null, null)))).issues()).isEmpty();
    }

    @Test
    void unknownCodeAndMarkGoToThePdlAndStopTheHoursCheck() {
        Row row = new Row(1, "Test, Anna", List.of(day(1, "QX", "QY"), day(2, "qx")));

        Result result = check(List.of(row), List.of(person("Test, Anna", null, null, "99,00", null)));

        assertThat(result.unknownCodes()).containsExactlyInAnyOrder("QX", "QY");
        RowCheck r = only(result);
        assertThat(r.codeHours()).isNull();
        assertThat(r.issues()).extracting(Issue::text).containsExactly(
                "„QX“ steht nicht in der Legende und ist kein Dienstcode des Hauses",
                "„QY“ steht nicht in der Legende und ist kein Dienstcode des Hauses"); // no Ist mismatch on top
        assertThat(result.rechecks()).isEmpty();
    }

    @Test
    void homeCodesExplainCodesTheLegendDoesNot() {
        Row row = new Row(1, "Test, Anna", List.of(day(1, "H1"), day(2, "HU"), day(3, "HM")));
        Map<String, HomeCode> home = Map.of("h1", new HomeCode(new BigDecimal("7.75"), false),
                "HU", new HomeCode(new BigDecimal("7.75"), true), "HM", new HomeCode(null, false));

        RowCheck r = only(check(List.of(row), List.of(person("Test, Anna", null, null, "7,75", null)), home));

        assertThat(r.issues()).isEmpty();
        assertThat(r.holidayDays()).isEqualTo(1);
    }

    @Test
    void theLegendWinsOverTheHomeCode() {
        Row row = new Row(1, "Test, Anna", List.of(day(1, "Q1")));
        Map<String, HomeCode> home = Map.of("Q1", new HomeCode(new BigDecimal("6.00"), false));

        assertThat(only(check(List.of(row), List.of(person("Test, Anna", null, null, "8,00", null)), home)).issues())
                .isEmpty();
    }

    @Test
    void nameMustMatchExactly() {
        Row row = new Row(1, "Test, Ana", List.of(day(1, "Q1")));

        Result result = check(List.of(row), List.of(person("Test, Anna", null, null, "8,00", null)));

        RowCheck r = only(result);
        assertThat(r.person()).isNull();
        assertThat(r.issues()).extracting(Issue::text).containsExactly("Name „Test, Ana“ passt zu keiner gelesenen Person");
        assertThat(result.problems()).containsExactly("Für „Test, Anna“ wurde keine Zeile im Dienstplan gelesen");
        assertThat(result.rechecks()).singleElement().satisfies(c -> assertThat(c.rowName()).isEqualTo("Test, Ana"));
    }

    @Test
    void aNameTwiceInTheGridIsCheckMe() {
        List<Row> rows = List.of(new Row(1, "Test, Anna", List.of(day(1, "Q1"))),
                new Row(2, "Test, Anna", List.of(day(2, "Q1"))));

        Result result = check(rows, List.of(person("Test, Anna", null, null, "8,00", null)));

        assertThat(result.rows()).allMatch(RowCheck::checkMe);
        assertThat(result.problems()).isEmpty();
    }

    @Test
    void daysOutsideTheMonthTwiceOrUnclearAreCheckMe() {
        List<Day> days = new ArrayList<>(List.of(day(29, "Q1"), day(1, "Q1"), day(1, "Q1")));
        days.add(new Day(2, null, true, "Q?", List.of()));
        Row row = new Row(1, "Test, Anna", days);

        RowCheck r = only(check(List.of(row), List.of(person("Test, Anna", null, null, "24,00", null))));

        assertThat(r.issues()).extracting(Issue::text).containsExactly("Tag 29 gibt es im 2027-02 nicht",
                "Tag 1 zweimal gelesen", "Tag 2 nicht sicher lesbar (zu sehen: „Q?“)");
        assertThat(r.codeHours()).isNull(); // an unclear day: no hours check
        assertThat(r.issues()).allMatch(i -> i.hint() != null);
    }

    @Test
    void wrongDayCountInTheHeaderIsAPlanProblem() {
        Result result = PlanChecker.check(FEB, new GridAgent.Reading("2027-02", 30, List.of(), List.of(), List.of()),
                new PeopleAgent.Reading(List.of(), List.of()), LEGEND, Map.of());

        assertThat(result.problems()).containsExactly("Der Plan zeigt 30 Tagesspalten, 2027-02 hat aber 28 Tage");
    }

    @Test
    void unreadableLegendHoursStopTheHoursCheck() {
        List<LegendCode> legend = List.of(new LegendCode("Q9", "Test", null, null, "WORK", "ca. acht", false, "Q9 Test"));
        Result result = PlanChecker.check(FEB, new GridAgent.Reading("2027-02", 28, List.of(),
                        List.of(new Row(1, "Test, Anna", List.of(day(1, "Q9")))), List.of()),
                new PeopleAgent.Reading(List.of(person("Test, Anna", null, null, "8,00", null)), List.of()), legend, Map.of());

        assertThat(only(result).issues()).extracting(Issue::text).containsExactly("Stunden von „Q9“ in der Legende nicht lesbar");
    }

    @Test
    void numbersAreReadAsPrinted() {
        assertThat(PlanChecker.number("176,00")).isEqualByComparingTo("176");
        assertThat(PlanChecker.number("-3,75")).isEqualByComparingTo("-3.75");
        assertThat(PlanChecker.number("3,75-")).isEqualByComparingTo("-3.75");
        assertThat(PlanChecker.number("+2,5")).isEqualByComparingTo("2.5");
        assertThat(PlanChecker.number("1.234,50")).isEqualByComparingTo("1234.5");
        assertThat(PlanChecker.number("120 h")).isEqualByComparingTo("120");
        assertThat(PlanChecker.number("−1,00")).isEqualByComparingTo("-1");
        assertThat(PlanChecker.number("viel")).isNull();
        assertThat(PlanChecker.number("1,2,3")).isNull();
    }
}
