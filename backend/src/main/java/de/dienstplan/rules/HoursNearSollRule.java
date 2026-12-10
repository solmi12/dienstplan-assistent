package de.dienstplan.rules;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * HOURS_NEAR_SOLL (soft by default; CLAUDE.md "monthly hours close to Soll, allowed deviation set by the PDL"):
 * per person and month the new Saldo = Saldo VM + Ist - Soll should stay within ± the allowed deviation, so the
 * plan evens out the balance carried over (coordinator choice 2026-12-09). Ist = paid hours of all the person's
 * entries in the month (as in the legend). Checked only when the PDL set the deviation, for months the plan covers
 * completely, and for people whose Soll and Saldo VM are known.
 */
public final class HoursNearSollRule implements Rule {

    public static final String HOURS_NEAR_SOLL = "HOURS_NEAR_SOLL";

    @Override
    public List<Violation> check(Plan plan, RuleSettings settings) {
        BigDecimal deviation = settings.sollDeviation();
        if (deviation == null || settings.hoursTargets().isEmpty()) {
            return List.of();
        }
        Strength strength = settings.strengthOf(HOURS_NEAR_SOLL, Strength.SOFT);
        List<Violation> violations = new ArrayList<>();
        for (Map.Entry<UUID, HoursTarget> e : settings.hoursTargets().entrySet()) {
            HoursTarget t = e.getValue();
            if (!t.known() || plan.from().isAfter(t.month().atDay(1)) || plan.to().isBefore(t.month().atEndOfMonth())) {
                continue;
            }
            BigDecimal ist = ist(plan, e.getKey(), t);
            BigDecimal saldo = t.saldoVm().add(ist).subtract(t.soll());
            if (saldo.abs().compareTo(deviation) > 0) {
                violations.add(new Violation(HOURS_NEAR_SOLL, strength, t.month().atDay(1), e.getKey(), null,
                        "%s: Saldo %s Std. (Saldo VM %s + Ist %s − Soll %s), erlaubt ± %s Std.".formatted(
                                GermanText.month(t.month()), number(saldo), number(t.saldoVm()), number(ist),
                                number(t.soll()), number(deviation))));
            }
        }
        return violations;
    }

    /** Hours outside the allowed band (0 = within): how far the planner still has to go. */
    public static BigDecimal excess(HoursTarget t, BigDecimal ist, BigDecimal deviation) {
        BigDecimal saldo = t.saldoVm().add(ist).subtract(t.soll());
        return saldo.abs().subtract(deviation).max(BigDecimal.ZERO);
    }

    /** Paid hours of the person's entries in the target month. */
    public static BigDecimal ist(Plan plan, UUID employee, HoursTarget t) {
        return ist(plan.assignments().stream().filter(a -> a.employee().id().equals(employee)).toList(), t);
    }

    public static BigDecimal ist(List<Assignment> own, HoursTarget t) {
        return own.stream()
                .filter(a -> !a.date().isBefore(t.month().atDay(1)) && !a.date().isAfter(t.month().atEndOfMonth()))
                .map(a -> a.code().hours() == null ? BigDecimal.ZERO : a.code().hours())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** -12.5 -> "−12,50". */
    private static String number(BigDecimal v) {
        String text = v.setScale(2, RoundingMode.HALF_UP).abs().toPlainString().replace('.', ',');
        return v.signum() < 0 ? "−" + text : text;
    }
}
