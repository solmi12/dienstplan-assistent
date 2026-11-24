package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;

class RestTimeRuleTest {

    private final RestTimeRule rule = new RestTimeRule();
    private final Employee tom = employee("Tom Test", HELFER, AB);

    private List<Violation> check(TestPlan plan) {
        return rule.check(plan.build(), RuleSettings.defaults());
    }

    @Test
    void spaetThenFruehNextMorningIsTooShort() {
        // S ends Wed 21:15, F6 starts Thu 06:15 -> 9 h
        List<Violation> violations = check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", S).assign(tom, "2026-12-03", F6));

        assertThat(violations).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("REST_TIME");
            assertThat(v.strength()).isEqualTo(Strength.HARD);
            assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-03"));
            assertThat(v.employeeId()).isEqualTo(tom.id());
            assertThat(v.message()).isEqualTo(
                    "Tom Test: nur 9 h Ruhezeit zwischen S (Mi 02.12.) und F6 (Do 03.12.), mindestens 11 h");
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
        ShiftCode early = TestPlan.code("F", "Früh", Category.FRUEH, "08:15", "14:00", "5.25", true, ALL, false);
        // S ends 21:15, next start 08:15 -> exactly 11 h
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", S).assign(tom, "2026-12-03", early))).isEmpty();
    }

    @Test
    void fruehThenSpaetIsFine() {
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", F6).assign(tom, "2026-12-03", S))).isEmpty();
    }

    @Test
    void nightsInARowAreFine() {
        // N ends 06:45, next N starts 20:45 -> 14 h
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
    void administrationAndSchoolCountAsWorkingTime() {
        // SLa ends 21:30, A1 starts 08:00 -> 10.5 h
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", SLA).assign(tom, "2026-12-03", A1))).hasSize(1);
    }

    @Test
    void daysWithoutTimesAreIgnored() {
        // S, then Urlaub and Frei, then F6 two days later: no rest problem
        assertThat(check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-02", S).assign(tom, "2026-12-03", UR)
                .assign(tom, "2026-12-04", X).assign(tom, "2026-12-05", F6))).isEmpty();
    }

    @Test
    void eachPersonIsCheckedSeparately() {
        Employee anna = employee("Anna Test", HELFER, AB);
        // Tom works S, Anna works F6 next morning: different people, no problem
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

    @Test
    void shiftCodeEndingAfterMidnightEndsNextDay() {
        assertThat(N.endOn(LocalDate.parse("2026-12-02"))).isEqualTo(LocalDate.parse("2026-12-03").atTime(LocalTime.of(6, 45)));
        assertThat(S.endOn(LocalDate.parse("2026-12-02"))).isEqualTo(LocalDate.parse("2026-12-02").atTime(LocalTime.of(21, 15)));
    }
}
