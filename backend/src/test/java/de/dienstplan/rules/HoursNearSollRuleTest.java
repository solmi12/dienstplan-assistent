package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.FACHKRAFT;
import static de.dienstplan.rules.TestPlan.AB;
import static de.dienstplan.rules.TestPlan.F6;
import static de.dienstplan.rules.TestPlan.UR;
import static de.dienstplan.rules.TestPlan.employee;
import static de.dienstplan.rules.TestPlan.plan;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** December 2026; Soll, Saldo VM and the allowed deviation are TEST VALUES (the PDL sets the deviation). */
class HoursNearSollRuleTest {

    static final YearMonth DECEMBER = YearMonth.of(2026, 12);

    private final HoursNearSollRule rule = new HoursNearSollRule();
    private final Employee anna = employee("Anna Test", FACHKRAFT, AB);

    /** Anna: 3 × F6 (21,00) and Urlaub (no paid hours in this legend). */
    private TestPlan december() {
        return plan("2026-12-01", "2026-12-31").with(anna)
                .assign(anna, "2026-12-01", F6).assign(anna, "2026-12-02", F6).assign(anna, "2026-12-03", F6)
                .assign(anna, "2026-12-04", UR);
    }

    private RuleSettings settings(String deviation, String soll, String saldoVm) {
        return RuleSettings.defaults().withSollDeviation(deviation == null ? null : new BigDecimal(deviation))
                .withHoursTargets(Map.of(anna.id(), new HoursTarget(DECEMBER,
                        soll == null ? null : new BigDecimal(soll), saldoVm == null ? null : new BigDecimal(saldoVm))));
    }

    @Test
    void newSaldoOutsideTheAllowedDeviationIsReported() {
        // Saldo = -2,50 + 21,00 - 40,00 = -21,50
        List<Violation> v = rule.check(december().build(), settings("10", "40", "-2.5"));

        assertThat(v).singleElement().satisfies(x -> {
            assertThat(x.rule()).isEqualTo("HOURS_NEAR_SOLL");
            assertThat(x.strength()).isEqualTo(Strength.SOFT);
            assertThat(x.employeeId()).isEqualTo(anna.id());
            assertThat(x.message()).isEqualTo(
                    "Dezember 2026: Saldo −21,50 Std. (Saldo VM −2,50 + Ist 21,00 − Soll 40,00), erlaubt ± 10,00 Std.");
        });
        // too many hours count the same way: 30,00 + 21,00 - 40,00 = 11,00
        assertThat(rule.check(december().build(), settings("10", "40", "30"))).hasSize(1);
    }

    @Test
    void withinTheDeviationNothing() {
        // -2,50 + 21,00 - 25,00 = -6,50; exactly at the border is fine too
        assertThat(rule.check(december().build(), settings("10", "25", "-2.5"))).isEmpty();
        assertThat(rule.check(december().build(), settings("6.5", "25", "-2.5"))).isEmpty();
        assertThat(rule.check(december().build(), settings("6.49", "25", "-2.5"))).hasSize(1);
    }

    @Test
    void nothingWithoutDeviationTargetsOrTheWholeMonth() {
        assertThat(rule.check(december().build(), settings(null, "40", "0"))).isEmpty();      // PDL set no number
        assertThat(rule.check(december().build(), settings("10", null, "0"))).isEmpty();      // Soll unknown
        assertThat(rule.check(december().build(), settings("10", "40", null))).isEmpty();     // Saldo VM unknown
        TestPlan half = plan("2026-12-01", "2026-12-15").with(anna).assign(anna, "2026-12-01", F6);
        assertThat(rule.check(half.build(), settings("10", "40", "0"))).isEmpty();
    }

    @Test
    void thePdlMayMakeItHardAndTheExcessIsTheWayToGo() {
        RuleSettings hard = settings("10", "40", "-2.5").withStrengths(Map.of("HOURS_NEAR_SOLL", Strength.HARD));
        assertThat(rule.check(december().build(), hard)).singleElement()
                .satisfies(x -> assertThat(x.strength()).isEqualTo(Strength.HARD));

        HoursTarget t = new HoursTarget(DECEMBER, new BigDecimal("40"), new BigDecimal("-2.5"));
        assertThat(HoursNearSollRule.excess(t, new BigDecimal("21"), new BigDecimal("10"))).isEqualByComparingTo("11.5");
        assertThat(HoursNearSollRule.excess(t, new BigDecimal("40"), new BigDecimal("10"))).isEqualByComparingTo("0");
    }

    @Test
    void theRuleCheckerRunsIt() {
        assertThat(new RuleChecker().check(december().build(), settings("10", "40", "-2.5")))
                .extracting(Violation::rule).contains("HOURS_NEAR_SOLL");
    }
}
