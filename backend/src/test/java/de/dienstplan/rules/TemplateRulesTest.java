package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.FACHKRAFT;
import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Rules the PDL adds from templates. Numbers here are TEST VALUES (the PDL sets the real ones).
 * December 2026: Tue 01.12., Sat 05./12./19./26.12.
 */
class TemplateRulesTest {

    private final TemplateRules rule = new TemplateRules();
    private final Employee anna = employee("Anna Test", HELFER, AB);
    private final Employee nina = employee("Nina Test", FACHKRAFT, AB);

    private List<Violation> check(TestPlan plan, TemplateRule... rules) {
        return rule.check(plan.build(), RuleSettings.defaults().withTemplateRules(List.of(rules)));
    }

    /** Works F6 on every given day of December 2026. */
    private static TestPlan december(Employee e, int... days) {
        TestPlan plan = plan("2026-12-01", "2026-12-31").with(e);
        for (int d : days) {
            plan.assign(e, "2026-12-%02d".formatted(d), F6);
        }
        return plan;
    }

    // ---- max days in a row ----

    private final TemplateRule maxSixDays = new TemplateRule.MaxDaysInRow(null, null, Strength.SOFT, 6);

    @Test
    void sixDaysInARowAreFine() {
        assertThat(check(december(anna, 7, 8, 9, 10, 11, 12), maxSixDays)).isEmpty();
    }

    @Test
    void sevenDaysInARowAreReportedOnce() {
        assertThat(check(december(anna, 7, 8, 9, 10, 11, 12, 13), maxSixDays)).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("MAX_DAYS_IN_ROW");
            assertThat(v.strength()).isEqualTo(Strength.SOFT);
            assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-13"));
            assertThat(v.employeeId()).isEqualTo(anna.id());
            assertThat(v.message()).isEqualTo("Anna Test: 7 Tage am Stück (Mo 07.12. – So 13.12.), höchstens 6");
        });
    }

    @Test
    void aFreeDayEndsTheRow() {
        assertThat(check(december(anna, 1, 2, 3, 4, 5, 6, 8, 9, 10, 11, 12, 13), maxSixDays)).isEmpty();
    }

    @Test
    void freeAndAbsenceEntriesAreNotWorkingDays() {
        TestPlan plan = december(anna, 7, 8, 9, 11, 12, 13).assign(anna, "2026-12-10", UR);
        assertThat(check(plan, maxSixDays)).isEmpty();
    }

    @Test
    void ruleForOnePersonOnly() {
        TemplateRule onlyNina = new TemplateRule.MaxDaysInRow(null, nina.id(), Strength.HARD, 3);
        assertThat(check(december(anna, 7, 8, 9, 10), onlyNina)).isEmpty();
        assertThat(check(december(nina, 7, 8, 9, 10), onlyNina)).extracting(Violation::strength)
                .containsExactly(Strength.HARD);
    }

    @Test
    void theSameTemplateMayBeAddedTwice() {
        TemplateRule everybodySix = maxSixDays;
        TemplateRule ninaThree = new TemplateRule.MaxDaysInRow(null, nina.id(), Strength.HARD, 3);
        assertThat(check(december(nina, 7, 8, 9, 10), everybodySix, ninaThree)).extracting(Violation::message)
                .containsExactly("Nina Test: 4 Tage am Stück (Mo 07.12. – Do 10.12.), höchstens 3");
    }

    // ---- max nights in a row ----

    @Test
    void fiveNightsInARowWithLimitFour() {
        TestPlan plan = plan("2026-12-01", "2026-12-31");
        for (int d = 7; d <= 11; d++) {
            plan.assign(nina, "2026-12-%02d".formatted(d), NFK);
        }
        assertThat(check(plan, new TemplateRule.MaxNightsInRow(null, null, Strength.SOFT, 4)))
                .extracting(Violation::message)
                .containsExactly("Nina Test: 5 Nächte am Stück (Mo 07.12. – Fr 11.12.), höchstens 4");
    }

    @Test
    void dayShiftsDoNotCountAsNights() {
        assertThat(check(december(anna, 7, 8, 9, 10, 11), new TemplateRule.MaxNightsInRow(null, null, Strength.SOFT, 1)))
                .isEmpty();
    }

    // ---- max Saturdays / Sundays per month (each counted alone) ----

    private final TemplateRule maxTwo = new TemplateRule.MaxWeekendsPerMonth(null, null, Strength.SOFT, 2);

    @Test
    void threeSaturdaysWithLimitTwo() {
        // Saturdays 05., 12., 19.12.
        assertThat(check(december(anna, 5, 12, 19), maxTwo)).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("MAX_WEEKENDS_PER_MONTH");
            assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-19"));
            assertThat(v.message()).isEqualTo("Anna Test: 3 Samstage im Dezember 2026 gearbeitet, höchstens 2");
        });
    }

    @Test
    void saturdaysAndSundaysAreCountedSeparately() {
        // 2 Saturdays and 2 Sundays: each within the limit
        assertThat(check(december(anna, 5, 6, 12, 13), maxTwo)).isEmpty();
        // 3 Sundays (06., 13., 20.12.), only 1 Saturday
        assertThat(check(december(anna, 5, 6, 13, 20), maxTwo)).extracting(Violation::message)
                .containsExactly("Anna Test: 3 Sonntage im Dezember 2026 gearbeitet, höchstens 2");
    }

    @Test
    void eachDayCountsInItsOwnMonth() {
        // Sat 30.01.2027 counts in January, Sun 31.01. too; February has its own count
        TestPlan plan = plan("2027-01-01", "2027-02-28").assign(anna, "2027-01-30", F6).assign(anna, "2027-01-31", F6)
                .assign(anna, "2027-02-06", F6).assign(anna, "2027-02-13", F6);
        assertThat(check(plan, maxTwo)).isEmpty();
        TestPlan third = plan.assign(anna, "2027-02-20", F6);
        assertThat(check(third, maxTwo)).extracting(Violation::message)
                .containsExactly("Anna Test: 3 Samstage im Februar 2027 gearbeitet, höchstens 2");
    }

    // ---- never on weekdays ----

    @Test
    void neverOnWednesday() {
        TemplateRule annaNotWednesday = new TemplateRule.NeverOnWeekdays(null, anna.id(), Strength.HARD,
                Set.of(DayOfWeek.WEDNESDAY));
        assertThat(check(december(anna, 15, 16, 17).assign(anna, "2026-12-23", X), annaNotWednesday))
                .singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("NEVER_ON_WEEKDAYS");
                    assertThat(v.strength()).isEqualTo(Strength.HARD);
                    assertThat(v.message()).isEqualTo("Anna Test: F6 am Mi 16.12., arbeitet nie am Mittwoch");
                });
    }

    // ---- not next day ----

    private final TemplateRule noFruehAfterNacht = new TemplateRule.NotNextDay(null, null, Strength.HARD,
            Category.NACHT, Category.FRUEH);

    @Test
    void fruehRightAfterANight() {
        TestPlan plan = plan("2026-12-01", "2026-12-31").assign(nina, "2026-12-17", NFK).assign(nina, "2026-12-18", F6);
        assertThat(check(plan, noFruehAfterNacht)).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("NOT_NEXT_DAY");
            assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-18"));
            assertThat(v.message()).isEqualTo("Nina Test: Früh (F6) am Fr 18.12. direkt nach Nacht (NFK) am Do 17.12.");
        });
    }

    @Test
    void otherOrderOrADayBetweenIsFine() {
        assertThat(check(plan("2026-12-01", "2026-12-31").assign(nina, "2026-12-17", F6)
                .assign(nina, "2026-12-18", NFK), noFruehAfterNacht)).isEmpty();
        assertThat(check(plan("2026-12-01", "2026-12-31").assign(nina, "2026-12-17", NFK)
                .assign(nina, "2026-12-19", F6), noFruehAfterNacht)).isEmpty();
    }

    // ---- free days after nights ----

    private final TemplateRule twoFreeAfterNights = new TemplateRule.FreeDaysAfterNights(null, null, Strength.SOFT, 2);

    @Test
    void onlyOneFreeDayAfterNights() {
        // nights 14.-16., free 17., work 18.
        TestPlan plan = plan("2026-12-01", "2026-12-31").assign(nina, "2026-12-14", NFK).assign(nina, "2026-12-15", NFK)
                .assign(nina, "2026-12-16", NFK).assign(nina, "2026-12-18", F6);
        assertThat(check(plan, twoFreeAfterNights)).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("FREE_DAYS_AFTER_NIGHTS");
            assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-18"));
            assertThat(v.message()).isEqualTo(
                    "Nina Test: nach Nachtdiensten bis Mi 16.12. nur 1 freier Tag vor F6 am Fr 18.12., mindestens 2");
        });
    }

    @Test
    void twoFreeDaysAfterNightsAreFine() {
        TestPlan plan = plan("2026-12-01", "2026-12-31").assign(nina, "2026-12-16", NFK)
                .assign(nina, "2026-12-17", X).assign(nina, "2026-12-18", WF).assign(nina, "2026-12-19", F6);
        assertThat(check(plan, twoFreeAfterNights)).isEmpty();
    }

    @Test
    void noWorkAfterTheNightsInThePlanIsFine() {
        assertThat(check(plan("2026-12-01", "2026-12-31").assign(nina, "2026-12-30", NFK), twoFreeAfterNights)).isEmpty();
    }

    // ---- invalid ----

    @Test
    void invalidTemplateRulesAreRejected() {
        assertThatThrownBy(() -> new TemplateRule.MaxDaysInRow(null, null, Strength.SOFT, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TemplateRule.NeverOnWeekdays(null, anna.id(), Strength.HARD, Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TemplateRule.NotNextDay(null, null, Strength.HARD, Category.VERWALTUNG, Category.FRUEH))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ruleCheckerRunsTemplateRules() {
        assertThat(new RuleChecker().check(december(anna, 7, 8, 9, 10, 11, 12, 13).build(),
                RuleSettings.defaults().withTemplateRules(List.of(maxSixDays))))
                .extracting(Violation::rule).contains("MAX_DAYS_IN_ROW");
    }
}
