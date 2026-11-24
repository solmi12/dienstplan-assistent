package de.dienstplan.rules;

import java.util.UUID;

/** e.g. AB Altbau, NB Neubau. */
public record Building(UUID id, String code, String name) {
}
