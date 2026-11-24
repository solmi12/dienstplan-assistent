package de.dienstplan.shiftcodes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** A shift code as other modules and the API see it. hours null = the worker's daily target (Urlaub). */
public record ShiftCodeDto(UUID id, String code, String label, ShiftCategory category, String kind,
                           LocalTime start, LocalTime end, int breakMinutes, BigDecimal hours,
                           boolean countsForCare, List<String> allowedQualifications, boolean locked,
                           UUID buildingId, LocalDate validFrom, LocalDate validTo) {

    static ShiftCodeDto of(ShiftCode s) {
        return new ShiftCodeDto(s.getId(), s.getCode(), s.getLabel(), s.getCategory(), s.getKind().name(),
                s.getStartTime(), s.getEndTime(), s.getBreakMinutes(), s.getHours(), s.isCountsForCare(),
                List.copyOf(s.getAllowedQualifications()), s.isLocked(), s.getBuildingId(),
                s.getValidFrom(), s.getValidTo());
    }
}
