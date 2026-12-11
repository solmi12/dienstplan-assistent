package de.dienstplan.schedules;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Answers of /api/schedules. */
public final class ScheduleDtos {

    private ScheduleDtos() {
    }

    /** One saved month in the list. @param people persons with an entry or a balance; entries = all entries */
    public record ScheduleSummary(UUID scheduleId, String month, String status, OffsetDateTime createdAt, int people,
                                  int entries) {
    }

    /**
     * One month: every day and every person with their entries.
     *
     * @param status CHOSEN (imported) or PLANNING (opened in the app, no import yet)
     */
    public record MonthPlan(UUID scheduleId, String month, String status, List<LocalDate> days, List<PersonPlan> people) {
    }

    /**
     * @param group       null = "Gruppe fehlt"; balance as read from the export, else calculated (see Balance)
     * @param active      active today (from the dates)
     * @param activeFrom  "Aktiv ab"; days before it are greyed out in the plan
     * @param activeUntil "Aktiv bis", or null = open-ended; days after it are greyed out
     */
    public record PersonPlan(UUID employeeId, String name, String group, String homeStationCode, boolean active,
                             LocalDate activeFrom, LocalDate activeUntil, Balance balance, List<Entry> entries) {
    }

    /**
     * @param calculated false = as read from the import; true = calculated by the app (a month without import: Soll
     *                   from the confirmed formula, Saldo VM = Saldo of the month before, Ist = hours of the entries,
     *                   Saldo = Saldo VM + Ist - Soll; unknown parts null)
     */
    public record Balance(BigDecimal soll, BigDecimal saldoVm, BigDecimal ist, BigDecimal saldo, boolean calculated) {

        /** As read from the import. */
        public Balance(BigDecimal soll, BigDecimal saldoVm, BigDecimal ist, BigDecimal saldo) {
            this(soll, saldoVm, ist, saldo, false);
        }
    }

    /**
     * One entry; times "06:15" or null, hours as in the legend ("7.00") or null.
     *
     * @param mark false = the day's entry (at most one per day, listed first); true = a mark next to it, e.g.
     *             "PA" Praxisanleitung read from the plan file (V23)
     */
    public record Entry(UUID assignmentId, LocalDate date, UUID shiftCodeId, String code, String label, String category,
                        String start, String end, String start2, String end2, String hours, String stationCode,
                        boolean locked, boolean mark) {
    }
}
