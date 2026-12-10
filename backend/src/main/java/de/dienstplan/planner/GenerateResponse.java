package de.dienstplan.planner;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import de.dienstplan.rulecheck.RuleCheckResponse;

/**
 * Answer of POST /api/schedules/{month}/generate: up to three suggestions saved as status SUGGESTION (the month's
 * plan is not changed). The top-level fields are the best one (variant 1, as before there were variants);
 * variants = all of them, best first.
 *
 * @param score     hard = hard violations of the suggestion without the questions (0 = every hard rule kept);
 *                  ask = questions for the PDL in it ("kann nur" not confirmed, "Gruppe fehlt": HARD in ruleCheck);
 *                  soft = soft rules × PDL weight
 * @param generated the new entries only (the fixed ones are in the month's plan)
 * @param openSlots places nobody could take
 * @param ruleCheck the full rule check of the suggestion, as POST /api/rule-check answers
 * @param variants  every suggestion, variant 1 (best) first; fewer than three when no other plan was as good
 */
public record GenerateResponse(UUID suggestionId, String month, String status, Score score, List<GeneratedEntry> generated,
                               List<OpenSlotDto> openSlots, RuleCheckResponse ruleCheck, List<Variant> variants) {

    static GenerateResponse of(String month, List<Variant> variants) {
        Variant best = variants.get(0);
        return new GenerateResponse(best.suggestionId(), month, "SUGGESTION", best.score(), best.generated(),
                best.openSlots(), best.ruleCheck(), variants);
    }

    /** One suggestion; variant 1 = best. */
    public record Variant(int variant, UUID suggestionId, Score score, List<GeneratedEntry> generated,
                          List<OpenSlotDto> openSlots, RuleCheckResponse ruleCheck) {
    }

    public record Score(int hard, int ask, long soft) {
    }

    /**
     * Like an entry of the plan, plus the person. Times "06:15" or null, hours as in the legend.
     * againstLikes = the shift kind is not one of the person's confirmed "lieber"; otherStation = not on the person's
     * home station (HOME_STATION on). Both only hints for the PDL.
     */
    public record GeneratedEntry(UUID assignmentId, UUID employeeId, String name, LocalDate date, UUID shiftCodeId,
                                 String code, String label, String category, String start, String end, String start2,
                                 String end2, String hours, String stationCode, boolean locked, boolean againstLikes,
                                 boolean otherStation) {
    }

    /** @param buildingId the line's station, null = whole home; shift FRUEH/SPAET/NACHT/GETEILT; group FACHKRAFT/HELFER */
    public record OpenSlotDto(LocalDate date, UUID buildingId, String stationCode, String shift, String group) {
    }
}
