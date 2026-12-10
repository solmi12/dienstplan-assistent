package de.dienstplan.balance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Answers and request of /api/soll-formula. */
public final class SollFormulaDtos {

    private SollFormulaDtos() {
    }

    /** The confirmed formulas valid on a day; null = none confirmed (Soll of planned months unknown). */
    public record Current(Confirmed week, Confirmed year) {
    }

    public record Confirmed(String period, String formula, String label, LocalDate validFrom) {
    }

    /** PUT /api/soll-formula/{period}: the formula (name, e.g. WEEKDAYS) from validFrom on. */
    public record Request(String formula, LocalDate validFrom) {
    }

    /** What the imports say, per period. @param months imported months looked at, oldest first */
    public record Suggestion(List<String> months, PeriodSuggestion week, PeriodSuggestion year) {
    }

    /**
     * @param observations person-months with a Soll and one contract of this period for the whole month
     * @param recommended  formula matching the most of them, or null (none matches: the PDL enters Soll)
     */
    public record PeriodSuggestion(int observations, String recommended, List<CandidateDto> candidates,
                                   List<MismatchDto> mismatches) {
    }

    public record CandidateDto(String formula, String label, int matched, int total) {
    }

    /** A person-month the recommended formula misses: Soll as read, Soll by the formula. */
    public record MismatchDto(String name, String month, String contract, BigDecimal soll, BigDecimal computed) {
    }
}
