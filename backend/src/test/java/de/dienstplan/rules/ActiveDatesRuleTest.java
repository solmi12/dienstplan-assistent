package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Work only between "Aktiv ab" and "Aktiv bis" (user decision 2026-11-30). 2026-12-24 is a Thursday. */
class ActiveDatesRuleTest {

    private final ActiveDatesRule rule = new ActiveDatesRule();
    /** Starts on 10.12., leaves after 24.12. */
    private final Employee lena = employee("Lang, Lena", HELFER, AB)
            .withActiveDates(LocalDate.parse("2026-12-10"), LocalDate.parse("2026-12-24"));

    private List<Violation> check(TestPlan plan) {
        return rule.check(plan.build(), RuleSettings.defaults());
    }

    private static TestPlan december() {
        return plan("2026-12-01", "2026-12-31");
    }

    @Test
    void workBetweenTheDatesIsFine() {
        assertThat(check(december().assign(lena, "2026-12-10", F6).assign(lena, "2026-12-24", S))).isEmpty();
    }

    @Test
    void workAfterTheLastDayIsAHardViolation() {
        assertThat(check(december().assign(lena, "2026-12-25", F6))).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("ACTIVE_DATES");
            assertThat(v.strength()).isEqualTo(Strength.HARD);
            assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-25"));
            assertThat(v.employeeId()).isEqualTo(lena.id());
            assertThat(v.message()).isEqualTo("Lang, Lena: F6 am Fr 25.12., ist dann nicht mehr aktiv (Aktiv bis 24.12.2026)");
        });
    }

    @Test
    void workBeforeTheFirstDayIsAHardViolation() {
        assertThat(check(december().assign(lena, "2026-12-09", N))).extracting(Violation::message)
                .containsExactly("Lang, Lena: N am Mi 09.12., ist dann noch nicht aktiv (Aktiv ab 10.12.2026)");
    }

    @Test
    void absencesAndMarksOutsideTheDatesAreNotReported() {
        assertThat(check(december().assign(lena, "2026-12-28", UR).assign(lena, "2026-12-29", X)
                .assign(lena, "2026-12-01", WF))).isEmpty();
    }

    @Test
    void schoolAndAdministrationAreWorkingTime() {
        assertThat(check(december().assign(lena, "2026-12-28", SAF).assign(lena, "2026-12-29", A3)))
                .extracting(Violation::date)
                .containsExactly(LocalDate.parse("2026-12-28"), LocalDate.parse("2026-12-29"));
    }

    @Test
    void oneViolationPerDayEvenWithSeveralEntries() {
        assertThat(check(december().assign(lena, "2026-12-30", F1).assign(lena, "2026-12-30", S2))).hasSize(1);
    }

    @Test
    void personWithoutDatesIsAlwaysActive() {
        Employee always = employee("Immer, Ida", HELFER, AB);
        assertThat(check(december().assign(always, "2026-12-01", F6).assign(always, "2026-12-31", F6))).isEmpty();
    }

    @Test
    void openEndedPersonIsActiveFromTheFirstDayOn() {
        Employee neu = employee("Neu, Nina", HELFER, AB).withActiveDates(LocalDate.parse("2026-12-15"), null);
        assertThat(check(december().assign(neu, "2026-12-14", F6).assign(neu, "2026-12-31", F6)))
                .extracting(Violation::date).containsExactly(LocalDate.parse("2026-12-14"));
    }

    @Test
    void runsWithTheWholeCatalogue() {
        Plan plan = december().assign(lena, "2026-12-25", F6).build();
        assertThat(new RuleChecker().check(plan, RuleSettings.defaults())).extracting(Violation::rule).contains("ACTIVE_DATES");
    }
}
