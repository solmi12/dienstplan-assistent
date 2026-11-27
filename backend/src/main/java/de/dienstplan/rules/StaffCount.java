package de.dienstplan.rules;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * How many Fachkräfte and Helfer work one shift on one day: the counting of the staffing rules
 * (also used for staffing suggestions from imported plans, so both always count the same way).
 * <ul>
 *   <li>Only care codes of the shift's category; a night counts on the day it starts.</li>
 *   <li>Each person once per shift, even with two entries.</li>
 *   <li>Fachkraft on a code open to Fachkräfte (or not set up yet) = Fachkraft; on a Helfer code (allowed
 *       groups set, without FACHKRAFT) = Helfer. Helfer = Helfer. Azubi = Helfer if the PDL says so.
 *       VERWALTUNG, SONSTIGE and a missing group never count.</li>
 * </ul>
 *
 * @param helfer people counting as Helfer (without extra Fachkräfte filling Helfer places)
 */
public record StaffCount(int fachkraft, int helfer) {

    /**
     * @param buildingId the station, or null = all stations together
     */
    public static StaffCount of(List<Assignment> entries, LocalDate day, Category category, UUID buildingId,
                                boolean azubiCountsAsHelfer) {
        Map<UUID, Boolean> asFachkraft = new LinkedHashMap<>();
        for (Assignment a : entries) {
            if (a.date().equals(day) && a.code().countsForCare() && a.code().category() == category
                    && (buildingId == null || buildingId.equals(a.buildingId()))
                    && counts(a.employee(), azubiCountsAsHelfer)) {
                asFachkraft.merge(a.employee().id(), countsAsFachkraft(a.employee(), a.code()), Boolean::logicalOr);
            }
        }
        int fachkraft = (int) asFachkraft.values().stream().filter(Boolean::booleanValue).count();
        return new StaffCount(fachkraft, asFachkraft.size() - fachkraft);
    }

    /** Fachkraft on a code open to Fachkräfte (or not set up yet). On a Helfer code she counts as Helfer. */
    private static boolean countsAsFachkraft(Employee e, ShiftCode code) {
        return e.qualification() == QualificationGroup.FACHKRAFT
                && (code.allowed() == null || code.allowed().contains(QualificationGroup.FACHKRAFT));
    }

    private static boolean counts(Employee e, boolean azubiCountsAsHelfer) {
        QualificationGroup group = e.qualification();
        if (group == null) {
            return false;
        }
        return switch (group) {
            case FACHKRAFT, HELFER -> true;
            case AZUBI -> azubiCountsAsHelfer;
            case VERWALTUNG, SONSTIGE -> false;
        };
    }
}
