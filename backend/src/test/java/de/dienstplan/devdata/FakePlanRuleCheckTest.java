package de.dienstplan.devdata;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.dienstplan.rules.RuleChecker;
import de.dienstplan.rules.Violation;

/** The fake months through the real rule check (M2): clean = nothing, "mit Fehlern" = the known errors. */
class FakePlanRuleCheckTest {

    private final RuleChecker checker = new RuleChecker();

    /** docs/shift-codes.csv is git-ignored (real legend): without it (CI, clean checkout) these tests are skipped. */
    @org.junit.jupiter.api.BeforeAll
    static void legendPresent() {
        org.junit.jupiter.api.Assumptions.assumeTrue(db.devdata.LegendCsv.available(),
                "docs/shift-codes.csv not present (git-ignored): tests with the real legend skipped");
    }


    @ParameterizedTest(name = "{0}, seed {1}")
    @CsvSource({"2026-12, 42", "2026-12, 7", "2027-01, 42", "2027-02, 1", "2027-03, 2027"})
    void cleanPlanPassesTheRealRuleCheck(String month, long seed) {
        FakePlan plan = FakeDataGenerator.generate(YearMonth.parse(month), seed);

        assertThat(checker.check(ToRules.plan(plan), ToRules.settings()))
                .extracting(Violation::message).isEmpty();
    }

    /** Every injected error is found on its day, and nothing else. BUILDING = rule ALLOWED_BUILDING. */
    @ParameterizedTest(name = "{0}, seed {1}")
    @CsvSource({"2026-12, 42", "2027-01, 7", "2027-03, 2027"})
    void planWithErrorsGivesExactlyTheKnownViolations(String month, long seed) {
        ErrorInjector.Result injected = ErrorInjector.inject(FakeDataGenerator.generate(YearMonth.parse(month), seed));

        List<Violation> found = checker.check(ToRules.plan(injected.plan()), ToRules.settings());

        assertThat(found).extracting(v -> v.rule() + " " + v.date())
                .containsExactlyElementsOf(injected.expected().stream()
                        .map(v -> (v.type() == de.dienstplan.devdata.Violation.Type.BUILDING ? "ALLOWED_BUILDING"
                                : v.type().name()) + " " + v.date()).toList());
    }
}
