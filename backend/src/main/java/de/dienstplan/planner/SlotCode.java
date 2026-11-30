package de.dienstplan.planner;

import java.util.UUID;

import de.dienstplan.rules.ShiftCode;

/** The code a slot is filled with on its day: the version valid that day (id for saving) and the code itself. */
public record SlotCode(UUID versionId, ShiftCode code) {
}
