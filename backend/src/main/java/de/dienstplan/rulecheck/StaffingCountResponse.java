package de.dienstplan.rulecheck;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The plan's counter row (POST /api/staffing-count): per staffing line and day the Fachkräfte and Helfer planned.
 *
 * @param lines the staffing lines valid on the plan start, sorted by station ("alle" first) and shift
 * @param days  every day; counts[i] belongs to lines[i]
 */
public record StaffingCountResponse(List<Line> lines, List<Day> days) {

    /** @param stationCode null = all stations together; ideal* null = no "better" number */
    public record Line(UUID buildingId, String stationCode, String shift, int minFachkraft, int minHelfer,
                       Integer idealFachkraft, Integer idealHelfer) {
    }

    public record Day(LocalDate date, List<Count> counts) {
    }

    /** @param status OK, BELOW_IDEAL (soft) or BELOW_MIN (hard), as the staffing rules see it */
    public record Count(int fachkraft, int helfer, String status) {
    }
}
