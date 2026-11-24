package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.FACHKRAFT;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

class MaxHoursPerDayRuleTest {

    private final MaxHoursPerDayRule rule = new MaxHoursPerDayRule();
    private final Employee eva = employee("Eva Test", FACHKRAFT, AB);

    @Test
    void tenHourNightIsAllowed() {
        assertThat(rule.check(plan("2026-12-01", "2026-12-07").assign(eva, "2026-12-02", NFK).build(),
                RuleSettings.defaults())).isEmpty();
    }

    @Test
    void codeWithMoreThanTenHoursIsReported() {
        ShiftCode longDay = TestPlan.code("LD", "Langer Dienst", Category.GETEILT, "06:00", "17:30", "10.50", true, ALL, false);

        assertThat(rule.check(plan("2026-12-01", "2026-12-07").assign(eva, "2026-12-04", longDay).build(),
                RuleSettings.defaults())).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("MAX_HOURS_PER_DAY");
            assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-04"));
            assertThat(v.message()).isEqualTo("Eva Test: 10,5 h am Fr 04.12., erlaubt sind höchstens 10 h");
        });
    }

    @Test
    void twoEntriesOnTheSameDayAreAddedUp() {
        // F6 (7 h) + A1 (8 h) on the same day = 15 h
        assertThat(rule.check(plan("2026-12-01", "2026-12-07")
                        .assign(eva, "2026-12-02", F6).assign(eva, "2026-12-02", A1).build(), RuleSettings.defaults()))
                .singleElement().extracting(Violation::message).asString().contains("15 h am Mi 02.12.");
    }

    @Test
    void urlaubIsNotWorkingTime() {
        assertThat(rule.check(plan("2026-12-01", "2026-12-07").assign(eva, "2026-12-02", UR).build(),
                RuleSettings.defaults())).isEmpty();
    }

    @Test
    void limitComesFromTheSettings() {
        Plan plan = plan("2026-12-01", "2026-12-07").assign(eva, "2026-12-02", SLA).build(); // 8 h
        assertThat(rule.check(plan, RuleSettings.defaults())).isEmpty();
        assertThat(rule.check(plan, RuleSettings.defaults().withMaxHoursPerDay(7.5))).hasSize(1);
    }
}
