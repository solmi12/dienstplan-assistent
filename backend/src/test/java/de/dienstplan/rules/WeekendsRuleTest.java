package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.AZUBI;
import static de.dienstplan.rules.QualificationGroup.FACHKRAFT;
import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.QualificationGroup.SONSTIGE;
import static de.dienstplan.rules.QualificationGroup.VERWALTUNG;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * December 2026 has the weekends Sa 05./12./19./26. (Sundays 06./13./20./27.).
 * Defaults N = 1 free, M = 1 worked (user decision 2026-11-27); other numbers here are TEST VALUES.
 */
class WeekendsRuleTest {

    private static final String[] SATURDAYS = {"2026-12-05", "2026-12-12", "2026-12-19", "2026-12-26"};

    private final WeekendsRule rule = new WeekendsRule();
    private final Employee anna = employee("Anna Test", HELFER, AB);

    private List<Violation> check(TestPlan plan) {
        return check(plan, RuleSettings.defaults());
    }

    private List<Violation> check(TestPlan plan, RuleSettings settings) {
        return rule.check(plan.build(), settings);
    }

    private static TestPlan december() {
        return plan("2026-12-01", "2026-12-31");
    }

    /** Works Saturday of the given weekends (index 0-3). */
    private static TestPlan worksSaturdays(TestPlan plan, Employee e, int... weekends) {
        for (int w : weekends) {
            plan.assign(e, SATURDAYS[w], F6);
        }
        return plan;
    }

    @Test
    void oneFreeAndOneWorkedWeekendIsFine() {
        assertThat(check(worksSaturdays(december(), anna, 0, 1, 2))).isEmpty();
    }

    @Test
    void everyWeekendWorkedBreaksMinFree() {
        assertThat(check(worksSaturdays(december(), anna, 0, 1, 2, 3))).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("WEEKENDS");
            assertThat(v.strength()).isEqualTo(Strength.HARD);
            assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-05"));
            assertThat(v.employeeId()).isEqualTo(anna.id());
            assertThat(v.buildingId()).isEqualTo(AB.id());
            assertThat(v.message()).isEqualTo("Anna Test: im Dezember 2026 kein freies Wochenende (4 von 4 gearbeitet), mindestens 1");
        });
    }

    @Test
    void sundayAloneMakesTheWeekendWorked() {
        TestPlan plan = worksSaturdays(december(), anna, 0, 1, 2).assign(anna, "2026-12-27", S);
        assertThat(check(plan)).extracting(Violation::message)
                .containsExactly("Anna Test: im Dezember 2026 kein freies Wochenende (4 von 4 gearbeitet), mindestens 1");
    }

    @Test
    void noWeekendWorkedBreaksMinWorked() {
        TestPlan plan = december().assign(anna, "2026-12-02", F6);
        assertThat(check(plan)).extracting(Violation::message)
                .containsExactly("Anna Test: im Dezember 2026 kein Wochenende gearbeitet (4 von 4 frei), mindestens 1");
    }

    @Test
    void pdlNumbersAreUsedAndCountsAreSpelledOut() {
        RuleSettings twoAndTwo = RuleSettings.defaults().withWeekends(2, 2);
        assertThat(check(worksSaturdays(december(), anna, 0, 1, 2), twoAndTwo)).extracting(Violation::message)
                .containsExactly("Anna Test: im Dezember 2026 nur 1 freies Wochenende (3 von 4 gearbeitet), mindestens 2");
        assertThat(check(worksSaturdays(december(), anna, 0), twoAndTwo)).extracting(Violation::message)
                .containsExactly("Anna Test: im Dezember 2026 nur 1 Wochenende gearbeitet (3 von 4 frei), mindestens 2");
        assertThat(check(worksSaturdays(december(), anna, 0, 1), twoAndTwo)).isEmpty();
    }

    @Test
    void zeroMeansNoMinimum() {
        assertThat(check(worksSaturdays(december(), anna, 0, 1, 2, 3), RuleSettings.defaults().withWeekends(0, 1))).isEmpty();
        assertThat(check(december().assign(anna, "2026-12-02", F6), RuleSettings.defaults().withWeekends(1, 0))).isEmpty();
    }

    @Test
    void urlaubOnAWeekendCountsAsFree() {
        TestPlan plan = worksSaturdays(december(), anna, 0, 1, 2).assign(anna, "2026-12-26", UR).assign(anna, "2026-12-27", UR);
        assertThat(check(plan)).isEmpty();
    }

    @Test
    void markersAndAbsencesWithoutHoursAreNotWork() {
        TestPlan plan = worksSaturdays(december(), anna, 0, 1, 2).assign(anna, "2026-12-26", X).assign(anna, "2026-12-27", FW);
        assertThat(check(plan)).isEmpty();
    }

    @Test
    void verwaltungCodeOnAWeekendIsWorkToo() {
        Employee fachkraft = employee("Fritz Test", FACHKRAFT, AB);
        TestPlan plan = worksSaturdays(december(), fachkraft, 0, 1, 2).assign(fachkraft, "2026-12-26", A3);
        assertThat(check(plan)).extracting(Violation::rule).containsExactly("WEEKENDS");
    }

    @Test
    void azubiIsACareWorker() {
        Employee azubi = employee("Azubi Test", AZUBI, AB);
        assertThat(check(worksSaturdays(december(), azubi, 0, 1, 2, 3))).hasSize(1);
    }

    @Test
    void verwaltungSonstigeAndMissingGroupAreNotChecked() {
        Employee verwaltung = employee("Vera Test", VERWALTUNG, AB);
        Employee sonstige = employee("Sonja Test", SONSTIGE, AB);
        Employee noGroup = employee("Nina Test", null, AB);
        TestPlan plan = december();
        for (Employee e : List.of(verwaltung, sonstige, noGroup)) {
            worksSaturdays(plan, e, 0, 1, 2, 3);
        }
        assertThat(check(plan)).isEmpty();
    }

    @Test
    void minWorkedIsNotReportedWithoutACareShiftInTheMonth() {
        Employee fachkraft = employee("Fritz Test", FACHKRAFT, AB);
        TestPlan plan = december().assign(fachkraft, "2026-12-02", A3).assign(fachkraft, "2026-12-03", UR);
        assertThat(check(plan)).isEmpty();
    }

    @Test
    void minWorkedIsNotReportedWhenAbsentOnAllWeekendDays() {
        TestPlan plan = december().assign(anna, "2026-12-02", F6);
        for (String saturday : SATURDAYS) {
            LocalDate sat = LocalDate.parse(saturday);
            plan.assign(anna, saturday, UR).assign(anna, sat.plusDays(1).toString(), KAL);
        }
        assertThat(check(plan)).isEmpty();
    }

    @Test
    void oneWeekendDayNotAbsentMeansSheCouldHaveWorked() {
        TestPlan plan = december().assign(anna, "2026-12-02", F6);
        for (String saturday : SATURDAYS) {
            plan.assign(anna, saturday, UR);
        }
        // Sundays have no entry: she could have worked them
        assertThat(check(plan)).extracting(Violation::message)
                .containsExactly("Anna Test: im Dezember 2026 kein Wochenende gearbeitet (4 von 4 frei), mindestens 1");
    }

    @Test
    void nightShiftCountsOnTheDayItStarts() {
        // Friday night ends Saturday morning: that weekend stays free
        TestPlan plan = worksSaturdays(december(), anna, 0, 1, 2).assign(anna, "2026-12-25", N);
        assertThat(check(plan)).isEmpty();
    }

    @Test
    void weekendBelongsToTheMonthOfItsSaturday() {
        // Sa 30.01.2027 / So 31.01.; Sa 27.02. / So 28.02. – and Sa 31.10.2026 / So 01.11.
        TestPlan october = plan("2026-10-01", "2026-11-01");
        String[] octoberSaturdays = {"2026-10-03", "2026-10-10", "2026-10-17", "2026-10-24"};
        for (String saturday : octoberSaturdays) {
            october.assign(anna, saturday, F6);
        }
        october.assign(anna, "2026-11-01", F6); // Sunday of the weekend 31.10./01.11.
        assertThat(check(october)).extracting(Violation::message)
                .containsExactly("Anna Test: im Oktober 2026 kein freies Wochenende (5 von 5 gearbeitet), mindestens 1");
    }

    @Test
    void sundayAfterThePlanCountsAsNotWorked() {
        // Plan ends on Sa 31.10.: the Sunday 01.11. is not known, so that weekend is free unless Saturday is worked
        TestPlan october = plan("2026-10-01", "2026-10-31");
        for (String saturday : List.of("2026-10-03", "2026-10-10", "2026-10-17", "2026-10-24")) {
            october.assign(anna, saturday, F6);
        }
        assertThat(check(october)).isEmpty();
    }

    @Test
    void monthIsOnlyCheckedWhenThePlanHasAllItsSaturdays() {
        // one week only (e.g. a replacement search): every weekend worked, but the month is not complete
        TestPlan week = plan("2026-12-07", "2026-12-13").assign(anna, "2026-12-12", F6).assign(anna, "2026-12-13", F6);
        assertThat(check(week)).isEmpty();
    }

    @Test
    void eachMonthOfALongerPlanIsCheckedOnItsOwn() {
        TestPlan twoMonths = plan("2026-12-01", "2027-01-31");
        worksSaturdays(twoMonths, anna, 0, 1, 2, 3);
        for (String saturday : List.of("2027-01-02", "2027-01-09", "2027-01-16")) {
            twoMonths.assign(anna, saturday, F6);
        }
        assertThat(check(twoMonths)).extracting(Violation::message)
                .containsExactly("Anna Test: im Dezember 2026 kein freies Wochenende (4 von 4 gearbeitet), mindestens 1");
    }
}
