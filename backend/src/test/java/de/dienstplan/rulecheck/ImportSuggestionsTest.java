package de.dienstplan.rulecheck;

import static de.dienstplan.rules.QualificationGroup.AZUBI;
import static de.dienstplan.rules.QualificationGroup.FACHKRAFT;
import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.QualificationGroup.SONSTIGE;
import static de.dienstplan.rules.QualificationGroup.VERWALTUNG;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import de.dienstplan.rulecheck.ImportSuggestions.Month;
import de.dienstplan.rulecheck.ImportSuggestions.StaffingSuggestion;
import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Category;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.QualificationGroup;
import de.dienstplan.rules.ShiftCode;
import de.dienstplan.rules.TimeRange;

/**
 * Suggestions from imported months (user decision 2026-11-27). February 2027 (28 days) keeps the counts short.
 * Codes as in the legend; people and counts are TEST VALUES.
 */
class ImportSuggestionsTest {

    static final UUID AB = UUID.randomUUID();
    static final ShiftCode F6 = code("F6", Category.FRUEH, "06:15", "13:45", "7.00", true, null);
    static final ShiftCode S = code("S", Category.SPAET, "13:35", "20:45", "6.67", true, null);
    /** N with "who may work it" = Helfer only, as the PDL may set it: a Fachkraft on N counts as Helfer. */
    static final ShiftCode N = code("N", Category.NACHT, "20:00", "06:45", "10.00", true, Set.of(HELFER));
    static final ShiftCode A3 = code("A3", Category.VERWALTUNG, "08:00", "16:30", "8.00", false, null);

    private final Employee fiona = person("Fachkraft, Fiona", FACHKRAFT);
    private final Employee fritz = person("Fachkraft, Fritz", FACHKRAFT);
    private final Employee hans = person("Helfer, Hans", HELFER);
    private final Employee hilde = person("Helfer, Hilde", HELFER);

    @Test
    void lowestAndHighestCountSeenPerShift() {
        List<Assignment> feb = new ArrayList<>();
        everyDay(feb, YearMonth.of(2027, 2), fiona, F6);
        everyDay(feb, YearMonth.of(2027, 2), hans, F6);
        add(feb, fritz, "2027-02-10", F6);   // one day with 2 Fachkräfte
        add(feb, hilde, "2027-02-11", F6);   // one day with 2 Helfer

        assertThat(ImportSuggestions.staffing(List.of(month(2027, 2, feb, true))))
                .containsExactly(new StaffingSuggestion(Category.FRUEH, 1, 1, 2, 2));
    }

    @Test
    void shiftWorkedOnlySomeDaysHasMinimumZeroAndUnworkedShiftsGetNoSuggestion() {
        List<Assignment> feb = new ArrayList<>();
        add(feb, fiona, "2027-02-01", S);

        assertThat(ImportSuggestions.staffing(List.of(month(2027, 2, feb, true))))
                .containsExactly(new StaffingSuggestion(Category.SPAET, 0, 0, 1, 0));
    }

    @Test
    void countedLikeTheStaffingRules() {
        Employee azubi = person("Azubi, Anna", AZUBI);
        List<Assignment> feb = new ArrayList<>();
        everyDay(feb, YearMonth.of(2027, 2), fiona, N);   // Fachkraft on a Helfer code = Helfer
        everyDay(feb, YearMonth.of(2027, 2), azubi, N);   // Azubi = Helfer (switch on)
        everyDay(feb, YearMonth.of(2027, 2), person("Verwaltung, Vera", VERWALTUNG), N);
        everyDay(feb, YearMonth.of(2027, 2), person("Sonstige, Sina", SONSTIGE), N);
        everyDay(feb, YearMonth.of(2027, 2), person("Ohne, Olga", null), N);
        add(feb, fiona, "2027-02-03", N);                 // twice the same shift: still one person

        assertThat(ImportSuggestions.staffing(List.of(month(2027, 2, feb, true))))
                .containsExactly(new StaffingSuggestion(Category.NACHT, 0, 2, 0, 2));
        assertThat(ImportSuggestions.staffing(List.of(month(2027, 2, feb, false))))
                .containsExactly(new StaffingSuggestion(Category.NACHT, 0, 1, 0, 1));
    }

    @Test
    void allImportedMonthsTogetherInShiftOrder() {
        List<Assignment> jan = new ArrayList<>();
        everyDay(jan, YearMonth.of(2027, 1), fiona, S);
        everyDay(jan, YearMonth.of(2027, 1), fritz, F6);
        List<Assignment> feb = new ArrayList<>();
        everyDay(feb, YearMonth.of(2027, 2), fiona, S);
        everyDay(feb, YearMonth.of(2027, 2), fritz, S);
        everyDay(feb, YearMonth.of(2027, 2), hans, F6);

        assertThat(ImportSuggestions.staffing(List.of(month(2027, 2, feb, true), month(2027, 1, jan, true))))
                .containsExactly(new StaffingSuggestion(Category.FRUEH, 0, 0, 1, 1),
                        new StaffingSuggestion(Category.SPAET, 1, 0, 2, 0));
    }

    @Test
    void noImportsNoSuggestion() {
        assertThat(ImportSuggestions.staffing(List.of())).isEmpty();
        assertThat(ImportSuggestions.minShifts(List.of())).isNull();
    }

    @Test
    void minShiftsIsTheAverageOfCareShiftsPerPersonAndMonthRoundedDown() {
        List<Assignment> jan = new ArrayList<>();
        days(jan, fiona, "2027-01", 1, 10, F6);   // 10
        days(jan, hans, "2027-01", 1, 20, S);     // 20
        days(jan, person("Verwaltung, Vera", VERWALTUNG), "2027-01", 1, 20, A3); // no care shift: not counted
        List<Assignment> feb = new ArrayList<>();
        days(feb, fiona, "2027-02", 1, 16, N);    // 16

        // (10 + 20 + 16) / 3 = 15,33 -> 15
        assertThat(ImportSuggestions.minShifts(List.of(month(2027, 1, jan, true), month(2027, 2, feb, true)))).isEqualTo(15);
    }

    // ---- helpers ----

    private static Month month(int year, int month, List<Assignment> entries, boolean azubiCountsAsHelfer) {
        return new Month(YearMonth.of(year, month), entries, azubiCountsAsHelfer);
    }

    private static void everyDay(List<Assignment> list, YearMonth month, Employee e, ShiftCode code) {
        for (int d = 1; d <= month.lengthOfMonth(); d++) {
            list.add(new Assignment(e, month.atDay(d), code, AB));
        }
    }

    private static void days(List<Assignment> list, Employee e, String month, int from, int to, ShiftCode code) {
        for (int d = from; d <= to; d++) {
            list.add(new Assignment(e, YearMonth.parse(month).atDay(d), code, code.countsForCare() ? AB : null));
        }
    }

    private static void add(List<Assignment> list, Employee e, String date, ShiftCode code) {
        list.add(new Assignment(e, LocalDate.parse(date), code, AB));
    }

    private static Employee person(String name, QualificationGroup group) {
        return new Employee(UUID.randomUUID(), name, group, AB, Set.of(AB));
    }

    private static ShiftCode code(String code, Category category, String start, String end, String hours, boolean care,
                                  Set<QualificationGroup> allowed) {
        return new ShiftCode(code, code, category, List.of(new TimeRange(LocalTime.parse(start), LocalTime.parse(end))),
                new BigDecimal(hours), care, allowed, false, false);
    }
}
