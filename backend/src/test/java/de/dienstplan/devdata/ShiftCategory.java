package de.dienstplan.devdata;

/** Shift categories from the project plan ("Dienste" screen). */
enum ShiftCategory {
    FRUEH("Früh"),
    SPAET("Spät"),
    NACHT("Nacht"),
    VERWALTUNG("Verwaltung"),
    SCHULE("Schule"),
    ABWESEND("Abwesend"),
    MARKER("Marker");

    final String label;

    ShiftCategory(String label) {
        this.label = label;
    }
}
