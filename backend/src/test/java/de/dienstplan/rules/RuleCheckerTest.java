package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import java.util.Map;
import java.util.Set;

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
    void rulesThePdlTurnedOffAreNotReported() {
        Employee tom = employee("Tom Test", HELFER, AB);
        Plan plan = plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-05", F6).assign(tom, "2026-12-05", S13)
                .assign(tom, "2026-12-02", S).assign(tom, "2026-12-03", F6)
                .build();

        assertThat(checker.check(plan, RuleSettings.defaults().withInactiveRules(Set.of("REST_TIME"))))
                .extracting(Violation::rule).containsExactly("MAX_HOURS_PER_DAY");
        assertThat(checker.check(plan, RuleSettings.defaults()
                .withInactiveRules(Set.of("REST_TIME", "MAX_HOURS_PER_DAY")))).isEmpty();
    }

    @Test
    void pdlMayMakeARuleSoft() {
        Employee tom = employee("Tom Test", HELFER, AB);
        Plan plan = plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-05", F6).assign(tom, "2026-12-05", S13)
                .assign(tom, "2026-12-02", S).assign(tom, "2026-12-03", F6)
                .build();

        assertThat(checker.check(plan, RuleSettings.defaults().withStrengths(Map.of("REST_TIME", Strength.SOFT))))
                .extracting(Violation::rule, Violation::strength)
                .containsExactly(tuple("REST_TIME", Strength.SOFT), tuple("MAX_HOURS_PER_DAY", Strength.HARD));
    }

    @Test
    void planMustNotEndBeforeItStarts() {
        assertThatThrownBy(() -> plan("2026-12-07", "2026-12-01").build())
                .isInstanceOf(IllegalArgumentException.class);
    }
}
