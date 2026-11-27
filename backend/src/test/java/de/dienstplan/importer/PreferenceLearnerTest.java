package de.dienstplan.importer;

import static de.dienstplan.employees.ShiftKind.FRUEH;
import static de.dienstplan.employees.ShiftKind.GETEILT;
import static de.dienstplan.employees.ShiftKind.NACHT;
import static de.dienstplan.employees.ShiftKind.SPAET;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.dienstplan.employees.PreferenceType;
import de.dienstplan.importer.PreferenceLearner.Suggestion;

/** 90 / 70 are TEST VALUES (the defaults are 80 / 70, user 2026-11-27); the minimum 10 is only a test value too. */
class PreferenceLearnerTest {

    private final PreferenceLearner learner = new PreferenceLearner(90, 70, null);

    @Test
    void ninetyPercentOneKindIsKannNur() {
        assertThat(learner.learn(Map.of(SPAET, 18, FRUEH, 2)))
                .isEqualTo(new Suggestion(PreferenceType.ONLY, Set.of(SPAET), 90, 20));
    }

    @Test
    void halfFruehHalfSpaetIsKannNurBoth() {
        assertThat(learner.learn(Map.of(FRUEH, 10, SPAET, 10)))
                .isEqualTo(new Suggestion(PreferenceType.ONLY, Set.of(FRUEH, SPAET), 100, 20));
    }

    @Test
    void seventyPercentIsLieber() {
        // Spät 75 %: "kann nur" needs Spät + Früh (90 %)? 15+3 = 18 of 20 = 90 % -> ONLY Spät, Früh
        assertThat(learner.learn(Map.of(SPAET, 15, FRUEH, 3, NACHT, 2)).type()).isEqualTo(PreferenceType.ONLY);
        // spread so that 90 % needs all four, 70 % only two
        assertThat(learner.learn(Map.of(SPAET, 8, FRUEH, 6, NACHT, 3, GETEILT, 3)))
                .isEqualTo(new Suggestion(PreferenceType.LIKES, Set.of(SPAET, FRUEH), 70, 20));
    }

    @Test
    void allFourKindsNeededMeansNothing() {
        assertThat(learner.learn(Map.of(FRUEH, 5, SPAET, 5, NACHT, 5, GETEILT, 5))).isNull();
        // Früh 30 %, then Spät + Nacht together (tie): 80 % -> "lieber" for three kinds
        assertThat(learner.learn(Map.of(FRUEH, 6, SPAET, 5, NACHT, 5, GETEILT, 4)))
                .isEqualTo(new Suggestion(PreferenceType.LIKES, Set.of(FRUEH, SPAET, NACHT), 80, 20));
    }

    @Test
    void noCareShiftsMeansNothing() {
        assertThat(learner.learn(Map.of())).isNull();
    }

    @Test
    void kindsWorkedEquallyOftenAreTakenTogether() {
        // 45 / 45 / 10: Früh and Spät together reach 90 %
        assertThat(learner.learn(Map.of(NACHT, 2, SPAET, 9, FRUEH, 9)).shifts()).containsExactlyInAnyOrder(FRUEH, SPAET);
        // a tie is never split by chance: 50 % would be enough, but Früh and Spät are equal
        PreferenceLearner likes = new PreferenceLearner(95, 50, null);
        assertThat(likes.learn(Map.of(SPAET, 5, FRUEH, 5)))
                .isEqualTo(new Suggestion(PreferenceType.ONLY, Set.of(FRUEH, SPAET), 100, 10));
        // three equal kinds plus a smaller one: 70 % needs the three together (75 %)
        assertThat(learner.learn(Map.of(FRUEH, 6, SPAET, 6, NACHT, 6, GETEILT, 2)))
                .isEqualTo(new Suggestion(PreferenceType.ONLY, Set.of(FRUEH, SPAET, NACHT), 90, 20));
    }

    @Test
    void belowTheMinimumNothingIsSuggested() {
        PreferenceLearner withMinimum = new PreferenceLearner(90, 70, 10);
        assertThat(withMinimum.learn(Map.of(SPAET, 9))).isNull();
        assertThat(withMinimum.learn(Map.of(SPAET, 10)).shifts()).containsExactly(SPAET);
    }

    @Test
    void thresholdsSetByThePdl() {
        PreferenceLearner strict = new PreferenceLearner(100, 80, null);
        assertThat(strict.learn(Map.of(SPAET, 19, FRUEH, 1)))
                .isEqualTo(new Suggestion(PreferenceType.ONLY, Set.of(SPAET, FRUEH), 100, 20));
    }
}
