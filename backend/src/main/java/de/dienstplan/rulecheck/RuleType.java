package de.dienstplan.rulecheck;

import java.math.BigDecimal;

/**
 * The fixed rule catalogue ("rules are data, not code"): the program knows these types, the PDL sets
 * numbers, on/off, hard/soft (+ weight) and a valid-from date. Without a row in table rule a type has
 * its default: on, hard, numbers as below. The ArbZG numbers are the law; the PDL may still change them
 * (user decision 2026-11-25), the settings page shows {@link #lawHours} next to them.
 */
enum RuleType {

    REST_TIME("Ruhezeit zwischen zwei Diensten", Kind.RULE, new BigDecimal("11"), new BigDecimal("11")),
    MAX_HOURS_PER_DAY("Höchstens Stunden pro Tag", Kind.RULE, new BigDecimal("10"), new BigDecimal("10")),
    MIN_STAFF("Mindestbesetzung pro Dienst (Zahlen unter Besetzung)", Kind.RULE, null, null),
    MIN_FACHKRAFT("Mindestens Fachkräfte pro Dienst (Zahlen unter Besetzung)", Kind.RULE, null, null),
    ALLOWED_GROUP("Dienst nur für erlaubte Gruppen", Kind.RULE, null, null),
    ALLOWED_BUILDING("Arbeit nur in erlaubten Häusern", Kind.RULE, null, null),
    GROUP_MISSING("Gruppe fehlt melden", Kind.RULE, null, null),
    CAN_ONLY("Kann nur (Früh / Spät / Nacht)", Kind.RULE, null, null),
    FIXED_ENTRY("Ganzer Tag (Urlaub, Krank, Schule): kein Dienst daneben", Kind.RULE, null, null),
    AZUBI_COUNTS_AS_HELFER("Azubi zählt als Helfer", Kind.SWITCH, null, null);

    /** RULE = reports violations (hard or soft). SWITCH = only on/off, changes how others count. */
    enum Kind { RULE, SWITCH }

    final String label;
    final Kind kind;
    /** Default number in hours, or null = the rule has no number. */
    final BigDecimal defaultHours;
    /** The legal value (ArbZG), or null. */
    final BigDecimal lawHours;

    RuleType(String label, Kind kind, BigDecimal defaultHours, BigDecimal lawHours) {
        this.label = label;
        this.kind = kind;
        this.defaultHours = defaultHours;
        this.lawHours = lawHours;
    }

    boolean hasHours() {
        return defaultHours != null;
    }
}
