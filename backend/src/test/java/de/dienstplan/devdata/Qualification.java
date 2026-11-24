package de.dienstplan.devdata;

/** Qualifications from the project plan. In the fake home, Azubis count as Helfer. */
enum Qualification {
    PDL("PDL", true),
    STELLV_PDL("stellv. PDL", true),
    WBL("WBL", true),
    PFLEGEFACHKRAFT("Pflegefachkraft", true),
    PFLEGEHILFSKRAFT("Pflegehilfskraft", false),
    AZUBI("Azubi", false);

    final String label;
    final boolean fachkraft;

    Qualification(String label, boolean fachkraft) {
        this.label = label;
        this.fachkraft = fachkraft;
    }
}
