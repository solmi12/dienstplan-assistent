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
        ShiftCode longDay = TestPlan.code("LD", "Langer Dienst", Category.GETEILT, "06:00", "17:30", "10.50", true, ALL, false);

        List<Violation> violations = checker.check(plan("2026-12-01", "2026-12-07")
                .assign(tom, "2026-12-05", longDay)                       // too long (Sat)
                .assign(tom, "2026-12-02", S).assign(tom, "2026-12-03", F6) // rest too short (Thu)
                .build(), RuleSettings.defaults());

        assertThat(violations).extracting(Violation::rule).containsExactly("REST_TIME", "MAX_HOURS_PER_DAY");
    }

    @Test
    void planMustNotEndBeforeItStarts() {
        assertThatThrownBy(() -> plan("2026-12-07", "2026-12-01").build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void qualificationsFromTheDatabaseAreMapped() {
        assertThat(QualificationGroup.of("WBL")).isEqualTo(QualificationGroup.FACHKRAFT);
        assertThat(QualificationGroup.of("STELLV_PDL")).isEqualTo(QualificationGroup.FACHKRAFT);
        assertThat(QualificationGroup.of("PFLEGEHILFSKRAFT")).isEqualTo(QualificationGroup.HELFER);
        assertThat(QualificationGroup.of("AZUBI")).isEqualTo(QualificationGroup.AZUBI);
        assertThatThrownBy(() -> QualificationGroup.of("ARZT")).isInstanceOf(IllegalArgumentException.class);
    }
}
