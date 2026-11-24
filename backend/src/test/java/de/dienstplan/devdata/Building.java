package de.dienstplan.devdata;

/** The two buildings of the fake home. The code (AB/NB) is the place marker used in plan cells. */
enum Building {
    AB("Altbau"),
    NB("Neubau");

    final String label;

    Building(String label) {
        this.label = label;
    }
}
