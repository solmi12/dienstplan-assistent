package de.dienstplan.rules;

import java.time.LocalDate;
import java.util.UUID;

/** One cell of a plan: who works which code on which day, and in which building (null if none). */
public record Assignment(Employee employee, LocalDate date, ShiftCode code, UUID buildingId) {
}
