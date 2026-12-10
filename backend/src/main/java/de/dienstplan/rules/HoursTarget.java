package de.dienstplan.rules;

import java.math.BigDecimal;
import java.time.YearMonth;

/**
 * One person's hours for a month, for HOURS_NEAR_SOLL: Soll and Saldo VM (as read from the import, or calculated
 * by the app for planned months). Both must be known for the rule to check anything.
 */
public record HoursTarget(YearMonth month, BigDecimal soll, BigDecimal saldoVm) {

    public boolean known() {
        return month != null && soll != null && saldoVm != null;
    }
}
