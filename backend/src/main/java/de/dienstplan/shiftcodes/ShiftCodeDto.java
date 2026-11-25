package de.dienstplan.shiftcodes;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A shift code as other modules and the API see it.
 *
 * @param hours        paid hours exactly as in the legend ("7.00", "6.67"); null = the legend shows none
 * @param start2       second range of a split shift (GD), else null
 * @param missingSetup what the PDL still has to set: ALLOWED_QUALIFICATIONS and/or BUILDING. Only for codes
 *                     where people work; absences and marks (ABWESEND, MARKER) never need it (user decision)
 * @param needsSetup   true if missingSetup is not empty (the screen shows a warning)
 * @param blocksDay    "Ganzer Tag – kein Dienst daneben": nobody with this entry gets another shift that day
 * @param usedInPlans  true if any plan uses this version: then it can only be retired, not deleted
 */
public record ShiftCodeDto(UUID id, String code, String label, ShiftCategory category, String kind,
                           LocalTime start, LocalTime end, LocalTime start2, LocalTime end2,
                           Integer breakMinutes, String hours, boolean countsForCare,
                           List<String> allowedQualifications, UUID buildingId, boolean allBuildings,
                           boolean locked, boolean blocksDay, boolean active, LocalDate validFrom, LocalDate validTo,
                           List<String> missingSetup, boolean needsSetup, boolean usedInPlans) {

    /** Who may work it and in which building only matter where people work (user decision 2026-11-25). */
    static boolean needsQualificationsAndBuilding(ShiftCategory category) {
        return category != ShiftCategory.ABWESEND && category != ShiftCategory.MARKER;
    }

    static ShiftCodeDto of(ShiftCode s, boolean usedInPlans) {
        List<String> missing = new ArrayList<>();
        if (needsQualificationsAndBuilding(s.getCategory())) {
            if (s.getAllowedQualifications() == null) {
                missing.add("ALLOWED_QUALIFICATIONS");
            }
            if (s.getBuildingId() == null && !s.isAllBuildings()) {
                missing.add("BUILDING");
            }
        }
        return new ShiftCodeDto(s.getId(), s.getCode(), s.getLabel(), s.getCategory(), s.getKind().name(),
                s.getStartTime(), s.getEndTime(), s.getStartTime2(), s.getEndTime2(),
                s.getBreakMinutes(), s.getHours() == null ? null : s.getHours().toPlainString(), s.isCountsForCare(),
                s.getAllowedQualifications() == null ? null : List.copyOf(s.getAllowedQualifications()),
                s.getBuildingId(), s.isAllBuildings(), s.isLocked(), s.isBlocksDay(), s.isActive(), s.getValidFrom(), s.getValidTo(),
                List.copyOf(missing), !missing.isEmpty(), usedInPlans);
    }
}
