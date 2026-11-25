package de.dienstplan.web;

/**
 * A 400 for one field that only the service can check (e.g. "Station nicht gefunden").
 * The answer looks like every other 400: a readable German {@code detail} for the whole request, and
 * {@code errors: [{field, message}]} so a form can show the message next to the input. The technical
 * path (e.g. requirements[0].idealFachkraft) is only in {@code field}, never in the text.
 */
public class FieldProblemException extends RuntimeException {

    private final String field;
    private final String fieldMessage;

    /** One field of the request, e.g. ("homeBuildingId", "Station nicht gefunden"). */
    public FieldProblemException(String field, String message) {
        this(field, message, message);
    }

    private FieldProblemException(String field, String fieldMessage, String detail) {
        super(detail);
        this.field = field;
        this.fieldMessage = fieldMessage;
    }

    /**
     * A field in one row of a list, e.g. inRow("Zeile", "requirements", 0, "idealFachkraft", "…"):
     * field = requirements[0].idealFachkraft, detail = "Zeile 1: …" (counted from 1 for people).
     *
     * @param property the field inside the row, or null for the whole row
     */
    public static FieldProblemException inRow(String rowLabel, String list, int index, String property, String message) {
        String field = "%s[%d]%s".formatted(list, index, property == null ? "" : "." + property);
        return new FieldProblemException(field, message, "%s %d: %s".formatted(rowLabel, index + 1, message));
    }

    public String field() {
        return field;
    }

    public String fieldMessage() {
        return fieldMessage;
    }
}
