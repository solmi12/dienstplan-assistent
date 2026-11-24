package de.dienstplan.rules;

/**
 * What a person counts as for staffing. PDL, stellv. PDL, WBL and Pflegefachkraft are FACHKRAFT,
 * Pflegehilfskraft is HELFER. Azubis count as Helfer or not at all, as the PDL decides (RuleSettings).
 */
public enum QualificationGroup {
    FACHKRAFT, HELFER, AZUBI;

    /** Maps the qualification stored for an employee (Flyway V1 CHECK values). */
    public static QualificationGroup of(String qualification) {
        return switch (qualification) {
            case "PDL", "STELLV_PDL", "WBL", "PFLEGEFACHKRAFT" -> FACHKRAFT;
            case "PFLEGEHILFSKRAFT" -> HELFER;
            case "AZUBI" -> AZUBI;
            default -> throw new IllegalArgumentException("Unknown qualification: " + qualification);
        };
    }
}
