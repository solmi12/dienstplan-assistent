package de.dienstplan.balance;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Finds the Soll formula of a home from its imported months (pure): every formula of a period is tried on every
 * person-month with a Soll and one contract of that period for the whole month; the formula matching the most
 * (difference at most 0,01) is recommended. The PDL confirms it; nothing is chosen silently.
 */
public final class SollLearner {

    /** Largest difference that still counts as the same Soll (rounding). */
    static final BigDecimal TOLERANCE = new BigDecimal("0.01");
    static final int MAX_MISMATCHES = 20;

    private SollLearner() {
    }

    /** One imported person-month: the Soll as read and the contract valid the whole month. */
    public record Observation(String name, YearMonth month, String contractName, BigDecimal hours,
                              SollFormula.Period period, BigDecimal soll) {
    }

    /** How often a formula gives the Soll as read. */
    public record Candidate(SollFormula formula, int matched, int total) {
    }

    /** A person-month the recommended formula does not give: shown to the PDL. */
    public record Mismatch(String name, YearMonth month, String contractName, BigDecimal soll, BigDecimal computed) {
    }

    /**
     * @param recommended the formula with the most matches, or null if none matches any person-month
     * @param candidates  every formula of the period, most matches first (same count: catalogue order)
     * @param mismatches  person-months the recommended formula misses (at most {@link #MAX_MISMATCHES})
     */
    public record Result(SollFormula.Period period, int observations, SollFormula recommended, List<Candidate> candidates,
                         List<Mismatch> mismatches) {
    }

    public static Result learn(SollFormula.Period period, List<Observation> all) {
        List<Observation> own = all.stream().filter(o -> o.period() == period).toList();
        List<Candidate> candidates = new ArrayList<>();
        for (SollFormula f : SollFormula.values()) {
            if (f.period != period) {
                continue;
            }
            int matched = (int) own.stream().filter(o -> matches(f, o)).count();
            candidates.add(new Candidate(f, matched, own.size()));
        }
        candidates.sort(Comparator.comparingInt(Candidate::matched).reversed()
                .thenComparing(c -> c.formula().ordinal()));
        SollFormula best = candidates.isEmpty() || candidates.get(0).matched() == 0 ? null : candidates.get(0).formula();
        List<Mismatch> mismatches = best == null ? List.of() : own.stream()
                .filter(o -> !matches(best, o))
                .sorted(Comparator.comparing(Observation::month).thenComparing(Observation::name))
                .limit(MAX_MISMATCHES)
                .map(o -> new Mismatch(o.name(), o.month(), o.contractName(), o.soll(), best.soll(o.hours(), o.month())))
                .toList();
        return new Result(period, own.size(), best, candidates, mismatches);
    }

    static boolean matches(SollFormula f, Observation o) {
        return f.soll(o.hours(), o.month()).subtract(o.soll()).abs().compareTo(TOLERANCE) <= 0;
    }
}
