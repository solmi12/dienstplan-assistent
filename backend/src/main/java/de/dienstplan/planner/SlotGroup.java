package de.dienstplan.planner;

import de.dienstplan.rules.QualificationGroup;

/** Which place a slot fills: a Fachkraft place, or a Helfer place (a Fachkraft or Azubi may fill it too). */
public enum SlotGroup {
    FACHKRAFT, HELFER;

    /** The group whose codes fill this place in the imports: Fachkraft, or Helfer/Azubi. Others = null. */
    static SlotGroup of(QualificationGroup group) {
        if (group == null) {
            return null;
        }
        return switch (group) {
            case FACHKRAFT -> FACHKRAFT;
            case HELFER, AZUBI -> HELFER;
            default -> null;
        };
    }
}
