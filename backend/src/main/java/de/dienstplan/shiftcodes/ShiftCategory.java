package de.dienstplan.shiftcodes;

/** Categories from the project plan, in legend order (used for sorting), with the German name. */
public enum ShiftCategory {
    FRUEH("Früh"), SPAET("Spät"), NACHT("Nacht"), GETEILT("Geteilt"),
    VERWALTUNG("Verwaltung"), SCHULE("Schule"), ABWESEND("Abwesend"), MARKER("Marker");

    public final String label;

    ShiftCategory(String label) {
        this.label = label;
    }
}
