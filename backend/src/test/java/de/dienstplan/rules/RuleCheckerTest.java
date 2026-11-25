package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

class RuleCheckerTest {

    private final RuleChecker checker = new RuleChecker();

    @Test
    void cleanPlanHasNoViolations() {
        Employee tom = employee("Tom Test", HELFER, AB);

        assertThat(checker.check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-01", F6).assign(tom, "2026-12-02", F6).assign(tom, "2026-12-03", S)
                .build(), RuleSettings.defaults())).isEmpty();
    }

    @Test
    void runsAllRulesAndSortsByDate() {
        Employee tom = employee("Tom Test", HELFER, AB);
        List<Violation> violations = checker.check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-05", F6).assign(tom, "2026-12-05", S13) // 11,25 h on Sat: too long
                .assign(tom, "2026-12-02", S).assign(tom, "2026-12-03", F6)   // rest too short (Thu)
                .build(), RuleSettings.defaults());

        assertThat(violations).extracting(Violation::rule).containsExactly("REST_TIME", "MAX_HOURS_PER_DAY");
    }

    @Test
    void planMustNotEndBeforeItStarts() {
        assertThatThrownBy(() -> plan("2026-12-07", "2026-12-01").build())
                .isInstanceOf(IllegalArgumentException.class);
    }
}
