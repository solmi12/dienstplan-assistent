package de.dienstplan.planner;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import de.dienstplan.rulecheck.RuleCheckResponse;

/**
 * Answer of POST /api/schedules/{month}/generate: the suggestion saved as status SUGGESTION (the month's plan is
 * not changed).
 *
 * @param score     hard = hard violations of the suggestion (0 = every hard rule kept), soft = soft rules × PDL weight
 * @param generated the new entries only (the fixed ones are in the month's plan)
 * @param openSlots places nobody could take
 * @param ruleCheck the full rule check of the suggestion, as POST /api/rule-check answers
 */
public record GenerateResponse(UUID suggestionId, String month, String status, Score score, List<GeneratedEntry> generated,
                               List<OpenSlotDto> openSlots, RuleCheckResponse ruleCheck) {

    public record Score(int hard, long soft) {
    }

    /** Like an entry of the plan, plus the person. Times "06:15" or null, hours as in the legend. */
    public record GeneratedEntry(UUID assignmentId, UUID employeeId, String name, LocalDate date, UUID shiftCodeId,
                                 String code, String label, String category, String start, String end, String start2,
                                 String end2, String hours, String stationCode, boolean locked) {
    }

    /** @param buildingId the line's station, null = whole home; shift FRUEH/SPAET/NACHT/GETEILT; group FACHKRAFT/HELFER */
    public record OpenSlotDto(LocalDate date, UUID buildingId, String stationCode, String shift, String group) {
    }
}
