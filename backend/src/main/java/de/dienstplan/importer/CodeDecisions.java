package de.dienstplan.importer;

import java.util.List;
import java.util.UUID;

/**
 * The PDL's decisions on the legend suggestions of a photo / PDF preview (POST /api/imports/code-suggestions).
 *
 * @param readingId the readingId of the preview
 * @param month     e.g. "2026-12", only if the PDL answered MONTH_MISSING
 * @param decisions one per suggestion the PDL decided; suggestions left out stay open
 */
public record CodeDecisions(UUID readingId, String month, List<Decision> decisions) {

    public CodeDecisions {
        decisions = decisions == null ? List.of() : decisions;
    }

    /**
     * @param code     the suggestion's code
     * @param approve  true = save as a new shift code of the home, false = reject (the old question is left)
     * @param category approve only, optional: another category than suggested (FRUEH, SPAET, NACHT, GETEILT,
     *                 VERWALTUNG, SCHULE, ABWESEND, MARKER); required if the suggestion has none
     * @param hours    approve only, optional: paid hours as in the legend ("7.50"), if the suggestion has none or the
     *                 AI read them wrong
     */
    public record Decision(String code, Boolean approve, String category, String hours) {
    }
}
