package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.FACHKRAFT;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

/** Codes and hours from the real legend (see TestPlan). */
class MaxHoursPerDayRuleTest {

    private final MaxHoursPerDayRule rule = new MaxHoursPerDayRule();
    private final Employee eva = employee("Eva Test", FACHKRAFT, AB);

    @Test
    void tenHourNightIsAllowed() {
        assertThat(rule.check(plan("2026-12-01", "2026-12-07").assign(eva, "2026-12-02", NFK).build(),
                RuleSettings.defaults())).isEmpty();
    }

    @Test
    void splitShiftCountsItsLegendHours() {
        // GD: 9,75 h as written in the legend
        assertThat(rule.check(plan("2026-12-01", "2026-12-07").assign(eva, "2026-12-02", GD).build(),
                RuleSettings.defaults())).isEmpty();
    }

    @Test
    void twoEntriesOnTheSameDayAreAddedUp() {
        // F6 (7,00 h) + S13 (4,25 h) = 11,25 h
        assertThat(rule.check(plan("2026-12-01", "2026-12-07")
                        .assign(eva, "2026-12-04", F6).assign(eva, "2026-12-04", S13).build(), RuleSettings.defaults()))
                .singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("MAX_HOURS_PER_DAY");
                    assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-04"));
                    assertThat(v.message()).isEqualTo("Eva Test: 11,25 h am Fr 04.12., erlaubt sind höchstens 10 h");
                });
    }

    @Test
    void exactlyTenHoursIsAllowed() {
        // F6 (7,00 h) + S2 (3,00 h) = 10 h
        assertThat(rule.check(plan("2026-12-01", "2026-12-07")
                .assign(eva, "2026-12-02", F6).assign(eva, "2026-12-02", S2).build(), RuleSettings.defaults())).isEmpty();
    }

    @Test
    void codesWithoutHoursAreNotWorkingTime() {
        assertThat(rule.check(plan("2026-12-01", "2026-12-07")
                .assign(eva, "2026-12-02", UR).assign(eva, "2026-12-03", X).build(), RuleSettings.defaults())).isEmpty();
    }

    @Test
    void limitComesFromTheSettings() {
        Plan plan = plan("2026-12-01", "2026-12-07").assign(eva, "2026-12-02", SLA).build(); // 8,00 h
        assertThat(rule.check(plan, RuleSettings.defaults())).isEmpty();
        assertThat(rule.check(plan, RuleSettings.defaults().withMaxHoursPerDay(7.5))).hasSize(1);
    }
}
