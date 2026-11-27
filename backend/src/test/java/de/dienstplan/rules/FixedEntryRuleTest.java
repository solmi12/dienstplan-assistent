package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.AZUBI;
import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Codes from the real legend (see TestPlan). 2026-12-17 is a Thursday. */
class FixedEntryRuleTest {

    private final FixedEntryRule rule = new FixedEntryRule();
    private final Employee anna = employee("Anna Test", HELFER, AB);
    private final Employee azubi = employee("Azubi Test", AZUBI, AB);

    private List<Violation> check(TestPlan plan) {
        return rule.check(plan.build(), RuleSettings.defaults());
    }

    private static TestPlan thursday() {
        return plan("2026-12-17", "2026-12-17");
    }

    @Test
    void urlaubAloneIsFine() {
        assertThat(check(thursday().assign(anna, "2026-12-17", UR))).isEmpty();
    }

    @Test
    void urlaubAndAShiftIsAViolation() {
        assertThat(check(thursday().assign(anna, "2026-12-17", UR).assign(anna, "2026-12-17", F6)))
                .singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("FIXED_ENTRY");
                    assertThat(v.strength()).isEqualTo(Strength.HARD);
                    assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-17"));
                    assertThat(v.employeeId()).isEqualTo(anna.id());
                    assertThat(v.buildingId()).isEqualTo(AB.id());
                    assertThat(v.message()).isEqualTo("Anna Test: UR am Do 17.12. ist ein ganzer Tag, aber auch F6 eingetragen");
                });
    }

    @Test
    void krankAndAShiftIsAViolation() {
        assertThat(check(thursday().assign(anna, "2026-12-17", KAL).assign(anna, "2026-12-17", NFK)))
                .extracting(Violation::message)
                .containsExactly("Anna Test: Kal am Do 17.12. ist ein ganzer Tag, aber auch NFK eingetragen");
    }

    @Test
    void schoolDayAndAShiftIsAViolation() {
        assertThat(check(thursday().assign(azubi, "2026-12-17", SAF).assign(azubi, "2026-12-17", S)))
                .extracting(Violation::message)
                .containsExactly("Azubi Test: SAF am Do 17.12. ist ein ganzer Tag, aber auch S eingetragen");
    }

    @Test
    void verwaltungCodesCountAsAShiftToo() {
        assertThat(check(thursday().assign(anna, "2026-12-17", UR).assign(anna, "2026-12-17", A3))).hasSize(1);
    }

    @Test
    void allOtherShiftsAreNamedOnce() {
        assertThat(check(thursday().assign(anna, "2026-12-17", UR).assign(anna, "2026-12-17", F1)
                .assign(anna, "2026-12-17", S2))).extracting(Violation::message)
                .containsExactly("Anna Test: UR am Do 17.12. ist ein ganzer Tag, aber auch F1, S2 eingetragen");
    }

    @Test
    void twoWholeDayEntriesReportEachOther() {
        assertThat(check(thursday().assign(anna, "2026-12-17", UR).assign(anna, "2026-12-17", SAF)))
                .extracting(Violation::message).containsExactlyInAnyOrder(
                        "Anna Test: UR am Do 17.12. ist ein ganzer Tag, aber auch SAF eingetragen",
                        "Anna Test: SAF am Do 17.12. ist ein ganzer Tag, aber auch UR eingetragen");
    }

    @Test
    void fortbildungMayGoWithAShift() {
        assertThat(check(thursday().assign(anna, "2026-12-17", FW).assign(anna, "2026-12-17", F6))).isEmpty();
    }

    @Test
    void markersAreFine() {
        assertThat(check(thursday().assign(anna, "2026-12-17", UR).assign(anna, "2026-12-17", X))).isEmpty();
        assertThat(check(thursday().assign(anna, "2026-12-17", UR).assign(anna, "2026-12-17", FW))).isEmpty();
    }

    @Test
    void wunschfreiAndAShiftIsAViolation() {
        assertThat(check(thursday().assign(anna, "2026-12-17", WF).assign(anna, "2026-12-17", F6)))
                .singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("FIXED_ENTRY");
                    assertThat(v.strength()).isEqualTo(Strength.HARD);
                    assertThat(v.message()).isEqualTo("Anna Test: WF am Do 17.12. ist ein ganzer Tag, aber auch F6 eingetragen");
                });
    }

    @Test
    void sameCodeTwiceIsNoConflict() {
        assertThat(check(thursday().assign(anna, "2026-12-17", UR).assign(anna, "2026-12-17", UR))).isEmpty();
    }

    @Test
    void shiftOnAnotherDayIsFine() {
        assertThat(check(plan("2026-12-17", "2026-12-18").assign(anna, "2026-12-17", UR)
                .assign(anna, "2026-12-18", F6))).isEmpty();
    }

    @Test
    void pdlDecidesPerCode() {
        // the PDL turned "ganzer Tag" off for UR: no violation
        assertThat(check(thursday().assign(anna, "2026-12-17", notWholeDay(UR)).assign(anna, "2026-12-17", F6))).isEmpty();
    }
}
