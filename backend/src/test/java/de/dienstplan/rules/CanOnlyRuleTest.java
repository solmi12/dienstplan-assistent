package de.dienstplan.rules;

import static de.dienstplan.rules.Category.*;
import static de.dienstplan.rules.QualificationGroup.FACHKRAFT;
import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** 2026-12-17 is a Thursday. */
class CanOnlyRuleTest {

    private final CanOnlyRule rule = new CanOnlyRule();

    private final Employee onlyFrueh = employee("Anna Test", HELFER, AB).withCanOnly(new CanOnly(Set.of(FRUEH), true));
    private final Employee onlyNacht = employee("Nina Test", FACHKRAFT, AB).withCanOnly(new CanOnly(Set.of(NACHT), true));
    private final Employee learnedFrueh = employee("Lena Test", HELFER, AB).withCanOnly(new CanOnly(Set.of(FRUEH), false));
    private final Employee fruehSpaet = employee("Eva Test", HELFER, AB).withCanOnly(new CanOnly(Set.of(FRUEH, SPAET), true));
    private final Employee noLimit = employee("Tom Test", HELFER, AB);

    private List<Violation> check(Employee e, ShiftCode code) {
        return rule.check(plan("2026-12-17", "2026-12-17").assign(e, "2026-12-17", code).build(),
                RuleSettings.defaults());
    }

    @Test
    void shiftInsideTheLimitPasses() {
        assertThat(check(onlyFrueh, F6)).isEmpty();
        assertThat(check(onlyNacht, NFK)).isEmpty();
        assertThat(check(fruehSpaet, F1)).isEmpty();
        assertThat(check(fruehSpaet, SLA)).isEmpty();
    }

    @Test
    void confirmedLimitIsAHardViolation() {
        assertThat(check(onlyFrueh, S)).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("CAN_ONLY");
            assertThat(v.strength()).isEqualTo(Strength.HARD);
            assertThat(v.employeeId()).isEqualTo(onlyFrueh.id());
            assertThat(v.message()).isEqualTo("Anna Test: Spät (S) am Do 17.12., kann nur Früh");
            assertThat(v.hint()).isNull();
        });
    }

    @Test
    void nightWorksTheSameWay() {
        assertThat(check(onlyNacht, F6)).extracting(Violation::message)
                .containsExactly("Nina Test: Früh (F6) am Do 17.12., kann nur Nacht");
        assertThat(check(onlyFrueh, N)).extracting(Violation::message)
                .containsExactly("Anna Test: Nacht (N) am Do 17.12., kann nur Früh");
    }

    @Test
    void learnedLimitAsksThePdl() {
        assertThat(check(learnedFrueh, S)).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("CAN_ONLY");
            assertThat(v.strength()).isEqualTo(Strength.HARD);
            assertThat(v.message()).isEqualTo("Lena Test arbeitet sonst nur Früh – Spät (S) am Do 17.12.?");
            assertThat(v.hint()).isEqualTo("Bitte bestätigen: Kann Lena Test auch Spät?");
        });
    }

    @Test
    void severalShiftsAreNamedInOrder() {
        assertThat(check(fruehSpaet, NFK)).extracting(Violation::message)
                .containsExactly("Eva Test: Nacht (NFK) am Do 17.12., kann nur Früh und Spät");
    }

    @Test
    void splitShiftIsItsOwnShift() {
        assertThat(check(fruehSpaet, GD)).hasSize(1);
    }

    @Test
    void verwaltungAbsencesAndMarkersAreNotChecked() {
        assertThat(check(onlyNacht, A1)).isEmpty();
        assertThat(check(onlyNacht, UR)).isEmpty();
        assertThat(check(onlyNacht, X)).isEmpty();
    }

    @Test
    void noLimitMeansEveryShift() {
        assertThat(check(noLimit, NFK)).isEmpty();
        assertThat(check(noLimit, S)).isEmpty();
    }

    @Test
    void invalidLimitsAreRejected() {
        assertThatThrownBy(() -> new CanOnly(Set.of(), true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CanOnly(Set.of(VERWALTUNG), true)).isInstanceOf(IllegalArgumentException.class);
    }
}
