package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Codes and times from the real legend (see TestPlan). */
class RestTimeRuleTest {

    private final RestTimeRule rule = new RestTimeRule();
    private final Employee tom = employee("Tom Test", HELFER, AB);

    private List<Violation> check(TestPlan plan) {
        return rule.check(plan.build(), RuleSettings.defaults());
    }

    @Test
    void spaetThenFruehNextMorningIsTooShort() {
        // S ends Wed 20:45, F6 starts Thu 06:15 -> 9.5 h
        List<Violation> violations = check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", S).assign(tom, "2026-12-03", F6));

        assertThat(violations).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("REST_TIME");
            assertThat(v.strength()).isEqualTo(Strength.HARD);
            assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-03"));
            assertThat(v.employeeId()).isEqualTo(tom.id());
            assertThat(v.message()).isEqualTo(
                    "Tom Test: nur 9,5 h Ruhezeit zwischen S (Mi 02.12.) und F6 (Do 03.12.), mindestens 11 h");
        });
    }

    @Test
    void fractionalHoursAreShownWithComma() {
        // SLa ends 21:30, F6 starts 06:15 -> 8.75 h
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", SLA).assign(tom, "2026-12-03", F6)))
                .singleElement().extracting(Violation::message).asString().contains("nur 8,75 h Ruhezeit");
    }

    @Test
    void exactlyElevenHoursIsAllowed() {
        // NFK Wed ends Thu 06:45, S2 starts Thu 17:45 -> exactly 11 h
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", NFK).assign(tom, "2026-12-03", S2))).isEmpty();
    }

    @Test
    void fruehThenSpaetIsFine() {
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", F6).assign(tom, "2026-12-03", S))).isEmpty();
    }

    @Test
    void nightsInARowAreFine() {
        // N ends 06:45, next N starts 20:00 -> 13.25 h
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", N).assign(tom, "2026-12-03", N).assign(tom, "2026-12-04", N))).isEmpty();
    }

    @Test
    void earlyShiftRightAfterANightOverlapsAndIsReported() {
        // N Wed ends Thu 06:45, F6 Thu starts 06:15 -> overlap, shown as 0 h
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", N).assign(tom, "2026-12-03", F6)))
                .singleElement().extracting(Violation::message).asString().contains("nur 0 h Ruhezeit");
    }

    @Test
    void administrationCountsAsWorkingTime() {
        // SLa ends 21:30, A3 starts 08:00 -> 10.5 h
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", SLA).assign(tom, "2026-12-03", A3))).hasSize(1);
    }

    @Test
    void entriesWithoutPaidHoursAreNotWorkingTime() {
        // UR has times 08:00-08:00 in the legend but no hours: a night before it is no rest problem
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", N).assign(tom, "2026-12-03", UR))).isEmpty();
        // X (12:00-12:00, no hours) between two shifts does not count either
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", S).assign(tom, "2026-12-03", X).assign(tom, "2026-12-04", F6))).isEmpty();
    }

    @Test
    void gapInsideASplitShiftIsNotRestTime() {
        // GD 06:45-10:45 | 15:00-20:45: the 4 h 15 min in between are a break, not rest time
        assertThat(check(plan("2026-12-01", "2026-12-07").assign(tom, "2026-12-02", GD))).isEmpty();
    }

    @Test
    void splitShiftEndsWithItsSecondRange() {
        // GD ends Wed 20:45, F6 starts Thu 06:15 -> 9.5 h
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", GD).assign(tom, "2026-12-03", F6)))
                .singleElement().extracting(Violation::message).asString()
                .isEqualTo("Tom Test: nur 9,5 h Ruhezeit zwischen GD (Mi 02.12.) und F6 (Do 03.12.), mindestens 11 h");
    }

    @Test
    void splitShiftStartsWithItsFirstRange() {
        // S ends Tue 20:45, GD starts Wed 06:45 -> 10 h
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-01", S).assign(tom, "2026-12-02", GD)))
                .singleElement().extracting(Violation::message).asString().contains("nur 10 h Ruhezeit");
    }

    @Test
    void twoEntriesOnOneDayAreOneWorkingDay() {
        // F6 and S13 on the same day: the afternoon gap is not rest; the next day is measured from S13's end
        // S13 ends Wed 21:15, F6 Thu 06:15 -> 9 h
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", F6).assign(tom, "2026-12-02", S13).assign(tom, "2026-12-03", F6)))
                .singleElement().extracting(Violation::message).asString()
                .contains("nur 9 h Ruhezeit zwischen S13 (Mi 02.12.) und F6 (Do 03.12.)");
    }

    @Test
    void eachPersonIsCheckedSeparately() {
        Employee anna = employee("Anna Test", HELFER, AB);
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", S).assign(anna, "2026-12-03", F6))).isEmpty();
    }

    @Test
    void restTimeComesFromTheSettings() {
        TestPlan plan = plan("2026-12-01", "2026-12-07").assign(tom, "2026-12-02", F6).assign(tom, "2026-12-03", F6);
        // F6 ends 13:45, next F6 starts 06:15 -> 16.5 h: fine for 11, too short for 17
        assertThat(rule.check(plan.build(), RuleSettings.defaults())).isEmpty();
        assertThat(rule.check(plan.build(), RuleSettings.defaults().withRestTimeHours(17)))
                .singleElement().extracting(Violation::message).asString().endsWith("mindestens 17 h");
    }
}
