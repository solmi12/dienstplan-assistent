package de.dienstplan.rules;

/** Shift categories from the project plan, with the German word used in messages. */
public enum Category {
    FRUEH("Früh"), SPAET("Spät"), NACHT("Nacht"), GETEILT("Geteilt"),
    VERWALTUNG("Verwaltung"), SCHULE("Schule"), ABWESEND("Abwesend"), MARKER("Marker");

    public final String label;

    Category(String label) {
        this.label = label;
    }
}
