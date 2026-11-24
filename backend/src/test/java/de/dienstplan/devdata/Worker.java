package de.dienstplan.devdata;

import java.util.Set;

/** An invented worker. {@code buildings} = where they may work (home building included). */
record Worker(int id, String lastName, String firstName, Qualification qualification, Building home,
              Set<Building> buildings, double weeklyHours, Duty duty, double saldoCarryOver) {

    /** DAY = Früh/Spät, NIGHT = Dauernachtwache, ADMIN_ONLY = no care shifts (the PDL). */
    enum Duty { DAY, NIGHT, ADMIN_ONLY }

    /** "Nachname, Vorname" as on the printed plan. */
    String name() {
        return lastName + ", " + firstName;
    }

    boolean isFachkraft() {
        return qualification.fachkraft;
    }

    double dailyTargetHours() {
        return weeklyHours / 5;
    }
}
