package de.dienstplan.rulecheck;

import java.math.BigDecimal;

import de.dienstplan.rules.Strength;

/**
 * The fixed rule catalogue ("rules are data, not code"): the program knows these types, the PDL sets
 * numbers, on/off, hard/soft (+ weight) and a valid-from date. Without a row in table rule a type has
 * its default: on, its default strength, numbers as below. The ArbZG numbers are the law; the PDL may
 * still change them (user decision 2026-11-25), the settings page shows {@link #lawHours} next to them.
 * A soft default has no weight yet: the weight is set by the PDL (not given in the project plan).
 */
enum RuleType {

    REST_TIME("Ruhezeit zwischen zwei Diensten", Kind.RULE, Strength.HARD, new BigDecimal("11"), new BigDecimal("11")),
    MAX_HOURS_PER_DAY("Höchstens Stunden pro Tag", Kind.RULE, Strength.HARD, new BigDecimal("10"), new BigDecimal("10")),
    MIN_FACHKRAFT("Mindestens Fachkräfte pro Dienst (Zahlen unter Besetzung)", Kind.RULE, Strength.HARD, null, null),
    MIN_STAFF("Mindestens Helfer pro Dienst (Zahlen unter Besetzung)", Kind.RULE, Strength.HARD, null, null),
    IDEAL_STAFF("Besser-Besetzung pro Dienst (Zahlen unter Besetzung)", Kind.RULE, Strength.SOFT, null, null),
    ALLOWED_GROUP("Dienst nur für erlaubte Gruppen", Kind.RULE, Strength.HARD, null, null),
    ALLOWED_BUILDING("Arbeit nur auf erlaubten Stationen", Kind.RULE, Strength.HARD, null, null),
    GROUP_MISSING("Gruppe fehlt melden", Kind.RULE, Strength.HARD, null, null),
    CAN_ONLY("Kann nur (Früh / Spät / Nacht)", Kind.RULE, Strength.HARD, null, null),
    FIXED_ENTRY("Ganzer Tag (Urlaub, Krank, Schule): kein Dienst daneben", Kind.RULE, Strength.HARD, null, null),
    AZUBI_COUNTS_AS_HELFER("Azubi zählt als Helfer", Kind.SWITCH, null, null, null),
    PREFERENCE_LEARNING("Kann nur / lieber aus den Plänen lernen", Kind.LEARNING, null, null, null),
    WEEKENDS("Wochenenden: frei und gearbeitet", Kind.RULE, Strength.HARD, null, null),
    ACTIVE_DATES("Arbeit nur zwischen Aktiv ab und Aktiv bis", Kind.RULE, Strength.HARD, null, null),
    /** hours = allowed deviation of the new Saldo from 0; no default number (set by the PDL), unset = nothing checked. */
    HOURS_NEAR_SOLL("Monatsstunden nahe am Soll (erlaubte Abweichung vom Saldo 0)", Kind.RULE, Strength.SOFT, null, null),
    /**
     * "Lieber" (user decision 2026-11-27): always soft, never reported by the rule check; the planner avoids places
     * against a person's confirmed "lieber" with the PDL's weight (none set = 1). Off = the planner ignores "lieber".
     */
    LIKES("„Lieber“ im Planvorschlag beachten", Kind.RULE, Strength.SOFT, null, null),
    /**
     * Stay in the home station (user decision 2026-11-25: soft planner rule): always soft, never reported by the rule
     * check; the planner avoids putting people on another station with the PDL's weight (none set = 1).
     */
    HOME_STATION("Auf der eigenen Station bleiben (Planvorschlag)", Kind.RULE, Strength.SOFT, null, null);

    /** Wishes only the planner follows: always soft, never reported by the rule check. */
    boolean plannerOnly() {
        return this == LIKES || this == HOME_STATION;
    }

    /** Defaults of PREFERENCE_LEARNING (user decision 2026-11-27): "kann nur" from 80 % (was 90), "lieber" from 70 %. */
    static final int DEFAULT_ONLY_PERCENT = 80;
    static final int DEFAULT_LIKES_PERCENT = 70;

    /** Defaults of WEEKENDS (user decision 2026-11-27): per care worker and month at least 1 free and 1 worked weekend. */
    static final int DEFAULT_MIN_FREE_WEEKENDS = 1;
    static final int DEFAULT_MIN_WORKED_WEEKENDS = 1;
    /** Every month has at least 4 Saturdays, so free + worked above 4 can never be kept (coordinator choice). */
    static final int MAX_WEEKENDS_TOGETHER = 4;

    /**
     * RULE = reports violations (hard or soft). SWITCH = only on/off, changes how others count.
     * LEARNING = on/off plus two percentages; learns suggestions at import, reports nothing.
     */
    enum Kind { RULE, SWITCH, LEARNING }

    final String label;
    final Kind kind;
    /** Strength without a saved setting; null for a SWITCH. */
    final Strength defaultStrength;
    /** Default number in hours, or null = the rule has no number. */
    final BigDecimal defaultHours;
    /** The legal value (ArbZG), or null. */
    final BigDecimal lawHours;

    RuleType(String label, Kind kind, Strength defaultStrength, BigDecimal defaultHours, BigDecimal lawHours) {
        this.label = label;
        this.kind = kind;
        this.defaultStrength = defaultStrength;
        this.defaultHours = defaultHours;
        this.lawHours = lawHours;
    }

    boolean hasHours() {
        return defaultHours != null || this == HOURS_NEAR_SOLL;
    }

    boolean hasPercents() {
        return kind == Kind.LEARNING;
    }

    /** WEEKENDS: minFreeWeekends and minWorkedWeekends. */
    boolean hasWeekends() {
        return this == WEEKENDS;
    }
}
