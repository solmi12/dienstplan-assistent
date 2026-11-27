package de.dienstplan.replacement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Ersatz finden: one result per requested day, in date order. */
record ReplacementResponse(List<DayResult> results) {

    /**
     * @param shift      the absent person's shift that day, or null (then {@code note} says why, e.g. "Kein Dienst (X)")
     * @param candidates ranked, best first (rank 1)
     * @param excluded   people who cannot take it, by name
     */
    record DayResult(LocalDate date, Shift shift, String note, List<CandidateDto> candidates, List<ExcludedDto> excluded) {
    }

    /**
     * @param start  "06:45"; split shifts have a second range start2-end2 (else null)
     * @param hours  paid hours as in the legend, e.g. "7.00"
     * @param stationCode station of the saved entry (e.g. "AB"), or null
     */
    record Shift(UUID assignmentId, String code, String label, String category, String start, String end,
                 String start2, String end2, BigDecimal hours, String stationCode) {
    }

    /**
     * @param group         FACHKRAFT, HELFER, AZUBI, ... or null = "Gruppe fehlt"
     * @param penalty       sum of the new soft violations × the PDL's weight (0 = none)
     * @param newSaldo      the month's Saldo as read from the export + the shift's paid hours; null = no balance
     * @param fillsStaffing after the change the day's minimum staffing is as good as before the absence
     * @param lastResort    the only hard violation is a confirmed "kann nur": emergency only, listed last
     */
    record CandidateDto(UUID employeeId, String name, String group, int rank, int penalty, BigDecimal newSaldo,
                        boolean fillsStaffing, boolean lastResort, List<ReasonDto> reasons) {
    }

    /** @param kind OK (speaks for), MINUS (speaks against), ASK (the PDL has to decide or set something) */
    record ReasonDto(String kind, String text) {
    }

    record ExcludedDto(UUID employeeId, String name, List<String> reasons) {
    }
}
