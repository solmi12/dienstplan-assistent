package de.dienstplan.devdata;

import static de.dienstplan.devdata.Building.AB;
import static de.dienstplan.devdata.Building.NB;
import static de.dienstplan.devdata.ShiftCategory.*;

import java.util.EnumSet;
import java.util.List;

/**
 * Staffing rules of the fake home. TEST VALUES, NOT REAL staffing numbers: they only make the fake
 * plan plausible. Real numbers are set by the PDL. Night is one rule for both buildings, as the plan allows.
 */
final class FakeStaffing {

    //                                                    category  buildings            Mo-Fr Sa/So  min FK
    static final List<Requirement> REQUIREMENTS = List.of(
            new Requirement(FRUEH, EnumSet.of(AB),     3, 3, 1),
            new Requirement(FRUEH, EnumSet.of(NB),     3, 3, 1),
            new Requirement(SPAET, EnumSet.of(AB),     2, 2, 1),
            new Requirement(SPAET, EnumSet.of(NB),     2, 2, 1),
            new Requirement(NACHT, EnumSet.of(AB, NB), 3, 3, 1));

    static Requirement find(ShiftCategory category, Building building) {
        return REQUIREMENTS.stream()
                .filter(r -> r.category() == category && r.buildings().contains(building))
                .findFirst().orElseThrow();
    }

    private FakeStaffing() {
    }
}
