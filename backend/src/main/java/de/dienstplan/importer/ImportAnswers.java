package de.dienstplan.importer;

import java.util.List;

/**
 * The PDL's answers to the questions of the preview, part "answers" of POST /api/imports.
 * Exactly one answer per question (MONTH_MISSING is answered by the "month" part instead).
 * All values are plain text, so that a bad value is reported at its question ("code:F9.start"),
 * not as unreadable JSON.
 */
public record ImportAnswers(List<Answer> answers) {

    public ImportAnswers {
        answers = answers == null ? List.of() : answers;
    }

    /**
     * One answer. Only the fields of the action are read, the others are ignored.
     *
     * @param questionId      id of the question, e.g. "person:14"
     * @param action          see {@link ImportPreview.QuestionType}: REPLACE, CREATE, SKIP, MATCH, ACTIVATE, SET,
     *                        LATER, TAKE_FILE, KEEP, DEFINE, USE_CODE, CREATE_STATION, IGNORE, KEEP_APP, EXTEND_DATES,
     *                        SKIP_SHIFTS
     * @param group           CREATE: FACHKRAFT, HELFER, AZUBI, VERWALTUNG, SONSTIGE, or null (später)
     * @param homeStationCode CREATE: station code (existing, or created/activated in this import), or null
     * @param employeeId      MATCH: one of the candidates
     * @param activate        retired 2026-11-30, ignored (days outside the person's dates are asked by OUTSIDE_DATES)
     * @param contract        MATCH: TAKE_FILE or KEEP, needed if the contracts differ
     * @param hours           SET: "38.50"; DEFINE: paid hours "7.00" (or empty)
     * @param period          SET: WOCHE or JAHR
     * @param label           DEFINE: name of the code
     * @param category        DEFINE: FRUEH, SPAET, NACHT, GETEILT, VERWALTUNG, SCHULE, ABWESEND, MARKER
     * @param start           DEFINE: "06:15" or empty; end, start2, end2 the same
     * @param blocksDay       DEFINE: "Ganzer Tag – kein Dienst daneben", required
     * @param name            CREATE_STATION: name of the new station
     * @param code            USE_CODE: an existing code of the legend usable in the month, e.g. "UR"
     */
    public record Answer(String questionId, String action, String group, String homeStationCode, String employeeId,
                         Boolean activate, String contract, String hours, String period, String label,
                         String category, String start, String end, String start2, String end2,
                         Integer breakMinutes, Boolean countsForCare, Boolean blocksDay, String name, String code) {
    }
}
