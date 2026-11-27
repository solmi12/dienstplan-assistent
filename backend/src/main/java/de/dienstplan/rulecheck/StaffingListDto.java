package de.dienstplan.rulecheck;

import java.time.LocalDate;
import java.util.List;

/**
 * The staffing list as valid on a day.
 *
 * @param validFrom    since when this list applies; null = the PDL never saved staffing for that day
 * @param validTo      last day of this list, or null = open (no later list saved)
 * @param requirements the lines; empty = no staffing set (e.g. the PDL saved an empty list)
 */
record StaffingListDto(LocalDate validFrom, LocalDate validTo, List<StaffingDto> requirements) {
}
