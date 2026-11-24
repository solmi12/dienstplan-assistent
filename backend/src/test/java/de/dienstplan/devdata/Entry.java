package de.dienstplan.devdata;

/**
 * One cell of the plan: a shift code, the building for care shifts (null otherwise),
 * and whether it is locked (fixed entries like Urlaub or Schule).
 */
record Entry(ShiftCode code, Building building, boolean locked) {

    static Entry fixed(ShiftCode code) {
        return new Entry(code, null, true);
    }

    static Entry planned(ShiftCode code, Building building) {
        return new Entry(code, building, false);
    }

    /** Text in the Excel cell, e.g. "F6 AB" or "UR". */
    String cellText() {
        return building == null ? code.code() : code.code() + " " + building.name();
    }
}
