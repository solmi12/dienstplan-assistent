package de.dienstplan.importer;

import java.util.List;
import java.util.UUID;

import de.dienstplan.rulecheck.RuleCheckResponse;

/**
 * Answer of POST /api/imports: what was saved, what was left out, which app entries stayed instead of the
 * file's cell, and the rule check of the saved month (app entries included).

 * @param month  "2026-12"
 * @param layout the saved layout used or remembered (step C), or null if the app read the file itself
 */
public record ImportResult(UUID scheduleId, String month, Created created, Skipped skipped,
                           List<KeptAppEntry> keptAppEntries, List<PreferenceSuggestion> preferenceSuggestions,
                           RuleCheckResponse ruleCheck, LayoutSaved layout) {

    /**
     * The layout the import was read with, as saved for the next file.
     *
     * @param created true = saved now for the first time (default name, the PDL may rename it later); false = it
     *                was saved before and is now marked as used
     */
    public record LayoutSaved(UUID id, String name, boolean created) {
    }

    /**
     * A cell of the file that was not taken because the PDL's entry in the app stays (KEEP_APP).
     *
     * @param name     the person as written in the file
     * @param appCode  the code that stays, e.g. "UR"
     * @param fileCode the file's code that was not taken
     */
    public record KeptAppEntry(String cell, String name, java.time.LocalDate date, String appCode, String fileCode) {
    }

    /**
     * A "kann nur" (ONLY) or "lieber" (LIKES) learned after this import (from all imported months) and
     * written or changed by it; unconfirmed until the PDL confirms.
     *
     * @param percent    share of the suggested kinds among the person's care shifts, rounded down
     * @param shiftCount the care shifts counted
     */
    public record PreferenceSuggestion(UUID employeeId, String name, String type, List<String> shifts, int percent,
                                       int shiftCount) {
    }

    public record Created(List<NewEmployee> employees, List<NewStation> stations, List<NewCode> codes) {
    }

    public record NewEmployee(UUID id, String name) {
    }

    public record NewStation(UUID id, String code, String name) {
    }

    public record NewCode(UUID id, String code) {
    }

    /**
     * @param cells cells not saved: skipped or unusable codes, colours left frei, days outside the person's dates; a
     *              skipped person's cells are not listed
     */
    public record Skipped(List<SkippedPerson> people, List<SkippedCell> cells) {
    }

    public record SkippedPerson(int row, String name) {
    }

    /** @param code the cell's text as written, or "#RRGGBB" for a cell with only a colour; name = the person */
    public record SkippedCell(String cell, String code, String name) {
    }
}
