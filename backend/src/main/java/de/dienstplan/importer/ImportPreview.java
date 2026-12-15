package de.dienstplan.importer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Answer of POST /api/imports/preview: what the file says, how it fits the app, and what the PDL must
 * answer before importing. Nothing is saved. No rule check yet (unknown codes or people would make it
 * wrong); it runs after the import.
 *
 * @param month     "2026-12", or null if the file names none (then there is a MONTH_MISSING question)
 * @param canImport false if the file has an ERROR problem; questions do not block, they are answered at import
 * @param layout    where the app read everything (found by the app, or as the PDL showed it), or null if it
 *                  found nothing; the PDL corrects it and sends it back as part "layout"
 * @param sheet     the top of the sheet that was read, for showing the PDL where things are; null if the file is
 *                  no readable Excel
 * @param savedLayout the saved layout the app read the file with (the app could not read it itself, step C), or
 *                  null; the import uses it again without part "layout"
 * @param codeSuggestions photos / PDF only: unknown codes the AI found in the document's legend, for the PDL to
 *                  approve or reject (POST /api/imports/code-suggestions); empty otherwise. The code's UNKNOWN_CODE
 *                  question stays (it applies if the PDL decides nothing); after approval the code is known and the
 *                  question is gone, after rejection only the question is left.
 */
public record ImportPreview(String month, List<LocalDate> holidays, List<PersonPreview> people,
                            List<Question> questions, List<ProblemDto> problems, boolean canImport,
                            LayoutDto layout, SheetPreview sheet, SavedLayout savedLayout, UUID readingId,
                            List<CodeSuggestion> codeSuggestions) {

    /** An Excel preview: no reading kept. */
    public ImportPreview(String month, List<LocalDate> holidays, List<PersonPreview> people, List<Question> questions,
                         List<ProblemDto> problems, boolean canImport, LayoutDto layout, SheetPreview sheet,
                         SavedLayout savedLayout) {
        this(month, holidays, people, questions, problems, canImport, layout, sheet, savedLayout, null, List.of());
    }

    /** The same preview for photos / PDF: readingId names the kept reading (send it instead of the pictures). */
    public ImportPreview withReadingId(UUID id) {
        return new ImportPreview(month, holidays, people, questions, problems, canImport, layout, sheet, savedLayout, id,
                codeSuggestions);
    }

    /** The same preview with the legend suggestions, and the warnings about suggestions that were dropped. */
    ImportPreview withCodeSuggestions(List<CodeSuggestion> suggestions, List<ProblemDto> warnings) {
        List<ProblemDto> all = new ArrayList<>(problems);
        all.addAll(warnings);
        return new ImportPreview(month, holidays, people, questions, List.copyOf(all), canImport, layout, sheet,
                savedLayout, readingId, List.copyOf(suggestions));
    }

    /**
     * An unknown code of the plan as the document's legend explains it (read by the AI, checked by the app).
     * Nothing is saved until the PDL approves it.
     *
     * @param kind       WORK, ABSENCE or FREE, as the AI read it
     * @param category   FRUEH, SPAET, NACHT, ABWESEND or MARKER from kind and times; null = the PDL must choose
     * @param start      null if the legend gives no times (then end too)
     * @param hours      paid hours as in the legend ("7.50"), or null: the PDL enters them at approval
     * @param blocksDay  "Ganzer Tag – kein Dienst daneben": yes for ABSENCE and FREE
     * @param night      end before start (overnight): category NACHT
     * @param legendText the legend line as written, shown for checking; never stored
     */
    public record CodeSuggestion(String code, String name, String kind, String category, LocalTime start,
                                 LocalTime end, String hours, boolean blocksDay, boolean night, String legendText) {
    }

    /** A layout the PDL showed for an earlier file, saved with a name (default "Aufbau aus <file>"). */
    public record SavedLayout(UUID id, String name) {
    }

    /**
     * The first rows of a sheet as the text Excel shows ("" for an empty cell). Trailing empty cells are left
     * out, so rows may differ in length.
     *
     * @param name       the sheet shown
     * @param sheetNames every sheet of the file, in order (for picking another one)
     * @param rowCount   rows in the sheet (may be more than shown)
     * @param rows       rows 1..n (index 0 = row 1), at most {@link #MAX_ROWS} rows and {@link #MAX_COLUMNS} columns
     */
    public record SheetPreview(String name, List<String> sheetNames, int rowCount, List<List<String>> rows) {

        public static final int MAX_ROWS = 200;
        public static final int MAX_COLUMNS = 60;
    }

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

    /**
     * @param code   shift code as written, or null if empty; marks = station (AB/NB) or mark (FW) from the rows below
     * @param colour fill "RRGGBB" of a cell without text whose colour may mean something (question UNKNOWN_COLOUR),
     *               else null
     */
    public record DayDto(LocalDate date, String code, List<String> marks, String cell, String colour) {
    }

    /** @param level ERROR (cannot import) or WARNING; cell like "B13", or null for the whole file */
    public record ProblemDto(String level, String cell, String message) {
    }

    /** Question types. Each says which fields of {@link Question} are filled. */
    public enum QuestionType {
        /** The file names no month. Answer: send the file again with ?month=2026-12. */
        MONTH_MISSING,
        /**
         * The app could not read the file with the layout it found (or the one the PDL showed): the preview's
         * problems say why, its sheet shows the rows. Answer: send the file again with part "layout" ({@link
         * LayoutDto}; the preview's layout, if any, as a start). No other fields.
         */
        LAYOUT_MISSING,
        /** This month was imported before (the month is the preview's top-level month). No extra fields. Answer: replace or cancel. */
        MONTH_EXISTS,
        /** Person not in the app. Fields: row, name, title. Answer: create (with group, or "später") or skip. */
        NEW_PERSON,
        /** Close to existing employees. Fields: row, name, candidates. Answer: which one, or new person. */
        SIMILAR_PERSON,
        /**
         * Retired 2026-11-30, no longer asked: "inactive" now means outside "Aktiv ab"/"Aktiv bis", see
         * {@link #OUTSIDE_DATES}. Kept so old clients still parse.
         */
        INACTIVE_PERSON,
        /** Contract hours missing or not understood. Fields: row, name, contractText. Answer: hours + period. */
        CONTRACT_MISSING,
        /** File and app differ. Fields: row, name, contractText, currentContract. Answer: take file's or keep. */
        CONTRACT_CHANGED,
        /**
         * Text in a day cell that is no code of the legend (or a retired one). Fields: code, cells. Answer: DEFINE
         * (times, paid hours, kind), USE_CODE (an existing code, field code, e.g. "Urlaub" -> UR) or SKIP (the
         * cells stay frei; the dialog's default, user decision 2026-11-30).
         */
        UNKNOWN_CODE,
        /**
         * Day cells without text but with a fill colour (step D), one question per colour; colours that only
         * decorate rows, the header or a whole day are left out. Fields: code (the colour "RRGGBB"), cells.
         * Answer: SKIP (the cells stay frei; the dialog's default) or USE_CODE (an existing code, field code).
         */
        UNKNOWN_COLOUR,
        /** Mark that is no station and no code. Fields: code, cells. Answer: new station (name), or ignore. */
        UNKNOWN_MARK,
        /** Mark is a deactivated station. Fields: code, cells. Answer: activate or ignore. */
        INACTIVE_STATION,
        /**
         * The file's cell differs from an entry the PDL made in the app (source MANUAL, e.g. Urlaub) for that
         * employee and day. Fields: row, name (as in the file), code (the file's code), cells, conflict.
         * Answer: KEEP_APP (recommended) or TAKE_FILE. For a SIMILAR person there is one question per
         * candidate with app entries; only those of the candidate the PDL matches need an answer.
         */
        ENTRY_CONFLICT,
        /**
         * The file has entries for an employee on days outside their "Aktiv ab"/"Aktiv bis" (user decision
         * 2026-11-30). Fields: row, name (as in the file), cells (those days), activeDates. Answer: EXTEND_DATES
         * (the dates are widened to activeDates.proposedFrom/proposedUntil) or SKIP_SHIFTS (those cells are not
         * imported). No recommendation: the PDL must pick. For a SIMILAR person there is one question per
         * candidate; only those of the candidate the PDL matches need an answer.
         */
        OUTSIDE_DATES
    }

    /**
     * Something the PDL must decide. Only the fields named at the type are filled, the others are null.
     *
     * @param id       stable key for the answer: "month", "layout", "month-exists", "person:6", "contract:6", "code:F9",
     *                 "colour:FFC000", "mark:XB",
     *                 "entry:6:2027-02-03:<employeeId>", "dates:6:<employeeId>"
     * @param text     the question in German, ready to show
     * @param conflict ENTRY_CONFLICT only, else null
     * @param activeDates OUTSIDE_DATES only, else null
     */
    public record Question(String id, QuestionType type, String text, Integer row, String name, String title,
                           List<Candidate> candidates, String contractText, ContractDto currentContract,
                           String code, List<String> cells, EntryConflict conflict, ActiveDates activeDates) {

        /** Every question but OUTSIDE_DATES. */
        public Question(String id, QuestionType type, String text, Integer row, String name, String title,
                        List<Candidate> candidates, String contractText, ContractDto currentContract,
                        String code, List<String> cells, EntryConflict conflict) {
            this(id, type, text, row, name, title, candidates, contractText, currentContract, code, cells, conflict, null);
        }
    }

    /**
     * An employee's dates and the file's days outside them.
     *
     * @param activeUntil   null = open-ended
     * @param firstDay      earliest file day outside the dates
     * @param lastDay       latest file day outside the dates
     * @param proposedFrom  Aktiv ab after EXTEND_DATES (activeFrom or firstDay, whichever is earlier)
     * @param proposedUntil Aktiv bis after EXTEND_DATES (null stays null, else the later of activeUntil and lastDay)
     */
    public record ActiveDates(UUID employeeId, String employeeName, LocalDate activeFrom, LocalDate activeUntil,
                              LocalDate firstDay, LocalDate lastDay, LocalDate proposedFrom, LocalDate proposedUntil) {
    }

    /**
     * An app entry the file would overwrite.
     *
     * @param employeeId   the employee in the app (for a SIMILAR person: one of the candidates)
     * @param appCode      the code the PDL entered in the app, e.g. "UR"
     * @param fileCode     the code in the file's cell, e.g. "F6"
     * @param recommended  always KEEP_APP (the PDL entered it on purpose)
     */
    public record EntryConflict(UUID employeeId, String employeeName, LocalDate date, String appCode, String appLabel,
                                String fileCode, String recommended) {
    }

    /**
     * An employee the file's person may be.
     *
     * @param active          active today (from the dates); kept for old clients
     * @param activeUntil     null = open-ended
     * @param contract        the employee's contract in the app on the 1st of the month, or null
     * @param contractDiffers true if the file has a contract and it is not this one: then MATCH needs
     *                        contract TAKE_FILE or KEEP. No contract in the app or in the file = false.
     */
    public record Candidate(UUID employeeId, String name, boolean active, LocalDate activeFrom, LocalDate activeUntil,
                            ContractDto contract, boolean contractDiffers) {
    }
}
