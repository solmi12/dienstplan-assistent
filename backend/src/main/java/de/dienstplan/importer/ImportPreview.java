package de.dienstplan.importer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Answer of POST /api/imports/preview: what the file says, how it fits the app, and what the PDL must
 * answer before importing. Nothing is saved. No rule check yet (unknown codes or people would make it
 * wrong); it runs after the import.
 *
 * @param month     "2026-12", or null if the file names none (then there is a MONTH_MISSING question)
 * @param canImport false if the file has an ERROR problem; questions do not block, they are answered at import
 */
public record ImportPreview(String month, List<LocalDate> holidays, List<PersonPreview> people,
                            List<Question> questions, List<ProblemDto> problems, boolean canImport) {

    /** How a person of the file fits the app. */
    public enum Match {
        /** Same name as one employee in the app. */
        KNOWN,
        /** Close to one or more employees: the PDL decides (question SIMILAR_PERSON). */
        SIMILAR,
        /** Not in the app yet (question NEW_PERSON). */
        NEW
    }

    /**
     * One person of the file, as written.
     *
     * @param row        first row of the person in the sheet (1-based, as Excel shows it); also the person's key
     * @param match      KNOWN / SIMILAR / NEW
     * @param employeeId the employee for KNOWN, else null
     * @param contract   understood from contractText, or null
     */
    public record PersonPreview(int row, String name, String title, String contractText, ContractDto contract,
                                BigDecimal soll, BigDecimal saldoVm, BigDecimal ist, BigDecimal saldo,
                                Match match, UUID employeeId, List<DayDto> days) {
    }

    /**
     * @param hours  as text with two decimals, e.g. "38.50" (same as the employee and shift code forms)
     * @param period WOCHE or JAHR
     */
    public record ContractDto(String hours, String period) {
    }

    /** @param code shift code as written, or null if empty; marks = station (AB/NB) or mark (FW) from the rows below */
    public record DayDto(LocalDate date, String code, List<String> marks, String cell) {
    }

    /** @param level ERROR (cannot import) or WARNING; cell like "B13", or null for the whole file */
    public record ProblemDto(String level, String cell, String message) {
    }

    /** Question types. Each says which fields of {@link Question} are filled. */
    public enum QuestionType {
        /** The file names no month. Answer: send the file again with ?month=2026-12. */
        MONTH_MISSING,
        /** This month was imported before (the month is the preview's top-level month). No extra fields. Answer: replace or cancel. */
        MONTH_EXISTS,
        /** Person not in the app. Fields: row, name, title. Answer: create (with group, or "später") or skip. */
        NEW_PERSON,
        /** Close to existing employees. Fields: row, name, candidates. Answer: which one, or new person. */
        SIMILAR_PERSON,
        /** Known but deactivated. Fields: row, name, candidates (the one). Answer: activate or skip. */
        INACTIVE_PERSON,
        /** Contract hours missing or not understood. Fields: row, name, contractText. Answer: hours + period. */
        CONTRACT_MISSING,
        /** File and app differ. Fields: row, name, contractText, currentContract. Answer: take file's or keep. */
        CONTRACT_CHANGED,
        /** Shift code not in the legend (or retired). Fields: code, cells. Answer: times, paid hours, kind; or skip cells. */
        UNKNOWN_CODE,
        /** Mark that is no station and no code. Fields: code, cells. Answer: new station (name), or ignore. */
        UNKNOWN_MARK,
        /** Mark is a deactivated station. Fields: code, cells. Answer: activate or ignore. */
        INACTIVE_STATION
    }

    /**
     * Something the PDL must decide. Only the fields named at the type are filled, the others are null.
     *
     * @param id   stable key for the answer: "month", "month-exists", "person:6", "contract:6", "code:F9", "mark:XB"
     * @param text the question in German, ready to show
     */
    public record Question(String id, QuestionType type, String text, Integer row, String name, String title,
                           List<Candidate> candidates, String contractText, ContractDto currentContract,
                           String code, List<String> cells) {
    }

    /**
     * An employee the file's person may be.
     *
     * @param contract        the employee's contract in the app on the 1st of the month, or null
     * @param contractDiffers true if the file has a contract and it is not this one: then MATCH needs
     *                        contract TAKE_FILE or KEEP. No contract in the app or in the file = false.
     */
    public record Candidate(UUID employeeId, String name, boolean active, ContractDto contract,
                            boolean contractDiffers) {
    }
}
