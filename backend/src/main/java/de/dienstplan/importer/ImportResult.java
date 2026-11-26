package de.dienstplan.importer;

import java.util.List;
import java.util.UUID;

import de.dienstplan.rulecheck.RuleCheckResponse;

/**
 * Answer of POST /api/imports: what was saved, what was left out, and the rule check of the saved month.
 *
 * @param month "2026-12"
 */
public record ImportResult(UUID scheduleId, String month, Created created, Skipped skipped,
                           RuleCheckResponse ruleCheck) {

    public record Created(List<NewEmployee> employees, List<NewStation> stations, List<NewCode> codes) {
    }

    public record NewEmployee(UUID id, String name) {
    }

    public record NewStation(UUID id, String code, String name) {
    }

    public record NewCode(UUID id, String code) {
    }

    /** @param cells cells of skipped codes; a skipped person's cells are not listed */
    public record Skipped(List<SkippedPerson> people, List<SkippedCell> cells) {
    }

    public record SkippedPerson(int row, String name) {
    }

    /** @param name the person of that cell */
    public record SkippedCell(String cell, String code, String name) {
    }
}
