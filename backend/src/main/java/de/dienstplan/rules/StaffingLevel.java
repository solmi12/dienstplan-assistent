package de.dienstplan.rules;

/**
 * How one shift line stands on one day, counted exactly like {@link StaffingRule}: extra Fachkräfte above the minimum
 * fill Helfer places; "better" is looked at only when the minimum is reached. For the plan's counter row.
 *
 * @param helferPlaces Helfer places filled for the minimum (Helfer + Fachkräfte above the Fachkraft minimum)
 */
public record StaffingLevel(int fachkraft, int helfer, int helferPlaces, Status status) {

    public enum Status {
        /** minimum (and "better", if set) reached */
        OK,
        /** minimum reached, "better" not (soft) */
        BELOW_IDEAL,
        /** below the minimum of Fachkräfte or Helfer (hard) */
        BELOW_MIN
    }

    public static StaffingLevel of(StaffCount count, Requirement req) {
        int fachkraft = count.fachkraft();
        int helfer = count.helfer();
        int helferPlaces = helfer + Math.max(0, fachkraft - req.minFachkraft());
        Status status;
        if (fachkraft < req.minFachkraft() || helferPlaces < req.minHelfer()) {
            status = Status.BELOW_MIN;
        } else if (req.hasIdeal() && (fachkraft < req.idealFachkraftOrMin()
                || helfer + Math.max(0, fachkraft - req.idealFachkraftOrMin()) < req.idealHelferOrMin())) {
            status = Status.BELOW_IDEAL;
        } else {
            status = Status.OK;
        }
        return new StaffingLevel(fachkraft, helfer, helferPlaces, status);
    }
}
