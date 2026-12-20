package de.dienstplan.importer;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import de.dienstplan.importer.GridAgent.Recheck;
import de.dienstplan.importer.GridAgent.Row;
import de.dienstplan.importer.ImportedMonth.Day;
import de.dienstplan.importer.ImportedMonth.Person;
import de.dienstplan.importer.ImportedMonth.Problem;
import de.dienstplan.importer.PlanChecker.HomeCode;
import de.dienstplan.importer.PlanChecker.Issue;
import de.dienstplan.importer.PlanChecker.RowCheck;
import de.dienstplan.importer.PlanPictureReader.LegendCode;

/**
 * Reads the pictures of one plan with the agents (decision 2026-12-17, part 2): A {@link LegendAgent} and
 * B {@link PeopleAgent} at the same time, then C {@link GridAgent} with the legend's codes, then D
 * {@link PlanChecker}, then E: the grid agent reads the "check me" rows once more with the checker's hints (at most
 * once). The result becomes the same {@link ImportedMonth} as an Excel, so the preview asks the same questions;
 * what the checker still finds is shown to the PDL as "Bitte prüfen". No database here (and so no transaction open
 * during the AI calls).
 */
final class AgentPlanReader {

    static final String SECOND_READ_FAILED = "Die markierten Zeilen konnten nicht ein zweites Mal gelesen werden";

    private final LegendAgent legendAgent;
    private final PeopleAgent peopleAgent;
    private final GridAgent gridAgent;

    AgentPlanReader(PlanVision vision) {
        this.legendAgent = new LegendAgent(vision);
        this.peopleAgent = new PeopleAgent(vision);
        this.gridAgent = new GridAgent(vision);
    }

    /**
     * What the agents read, kept as they answered: the checker runs again in {@link #month} once the month is known
     * (the PDL's answer), without asking the AI again.
     *
     * @param homeCodes the home's codes when the pictures were read (reading help and checker)
     * @param notes     German notes from reading (e.g. the second read did not work)
     * @param failure   why there is nothing (then the readings are null)
     */
    record Outcome(LegendAgent.Reading legend, PeopleAgent.Reading people, GridAgent.Reading grid,
                   Map<String, HomeCode> homeCodes, List<String> notes, String failure) implements PictureReading {

        static Outcome failed(String failure) {
            return new Outcome(null, null, null, Map.of(), List.of(), failure);
        }

        @Override
        public ImportedMonth month(YearMonth monthIfMissing) {
            return failure != null ? PlanPictureReader.failed(failure) : toMonth(this, monthIfMissing);
        }

        @Override
        public List<LegendCode> legendCodes() {
            return legend == null ? List.of() : legend.codes();
        }
    }

    /** @param homeCodes the home's codes by code: a reading help for C and the hours for D */
    Outcome look(List<PlanVision.Picture> pictures, Map<String, HomeCode> homeCodes) {
        LegendAgent.Outcome legend;
        PeopleAgent.Outcome people;
        try (ExecutorService parallel = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<LegendAgent.Outcome> a = parallel.submit(() -> legendAgent.read(pictures));
            Future<PeopleAgent.Outcome> b = parallel.submit(() -> peopleAgent.read(pictures));
            legend = result(a);
            people = result(b);
        }
        if (legend.reading() == null) {
            return Outcome.failed(legend.message());
        }
        if (people.reading() == null) {
            return Outcome.failed(people.message());
        }

        List<String> legendCodes = legend.reading().codes().stream().map(LegendCode::code).toList();
        List<String> known = homeCodes.keySet().stream().sorted().toList();
        GridAgent.Outcome grid = gridAgent.read(pictures, legendCodes, known);
        if (grid.reading() == null) {
            return Outcome.failed(grid.message());
        }

        List<String> notes = new ArrayList<>();
        GridAgent.Reading read = grid.reading();
        List<Recheck> rechecks = PlanChecker.check(PlanPictureReader.month(read.month()), read, people.reading(),
                legend.reading().codes(), homeCodes).rechecks();
        if (!rechecks.isEmpty()) {
            GridAgent.Outcome again = gridAgent.reRead(pictures, legendCodes, known, rechecks);
            if (again.reading() == null) {
                notes.add(SECOND_READ_FAILED + ": " + again.message());
            } else {
                read = merge(read, again.reading(), rechecks);
            }
        }
        return new Outcome(legend.reading(), people.reading(), read, Map.copyOf(homeCodes), List.copyOf(notes), null);
    }

    private static <T> T result(Future<T> future) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Lesen unterbrochen", e);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof RuntimeException r ? r : new IllegalStateException(e.getCause());
        }
    }

    /** The rows read again replace the first reading of the same name; every other row stays as first read. */
    static GridAgent.Reading merge(GridAgent.Reading first, GridAgent.Reading again, List<Recheck> asked) {
        Set<String> askedNames = new HashSet<>();
        asked.forEach(r -> askedNames.add(name(r.rowName())));
        Map<String, Row> reread = new LinkedHashMap<>();
        for (Row r : again.rows()) {
            if (askedNames.contains(name(r.rowName()))) {
                reread.putIfAbsent(name(r.rowName()), r);
            }
        }
        List<Row> rows = new ArrayList<>();
        for (Row r : first.rows()) {
            Row better = reread.remove(name(r.rowName()));
            rows.add(better == null ? r : new Row(r.row(), r.rowName(), better.days()));
        }
        return new GridAgent.Reading(first.month(), first.daysInHeader(), first.holidays(), rows, first.problems());
    }

    // ---- into the import's structure ----

    static ImportedMonth toMonth(Outcome o, YearMonth monthIfMissing) {
        List<Problem> problems = new ArrayList<>();
        for (List<String> texts : List.of(o.legend().problems(), o.people().problems(), o.grid().problems(), o.notes())) {
            texts.forEach(p -> problems.add(new Problem(Problem.Level.WARNING, null, "KI: " + p)));
        }
        YearMonth month = PlanPictureReader.month(o.grid().month());
        if (month == null) {
            month = monthIfMissing;
        }
        if (month == null) {
            problems.addFirst(new Problem(Problem.Level.ERROR, null, StandardLayoutReader.MONTH_NOT_FOUND));
            return new ImportedMonth(null, List.of(), List.of(), problems);
        }
        if (o.people().people().isEmpty() && o.grid().rows().isEmpty()) {
            problems.addFirst(new Problem(Problem.Level.ERROR, null, PlanPictureReader.NO_PLAN));
            return new ImportedMonth(month, List.of(), List.of(), problems);
        }

        PlanChecker.Result check = PlanChecker.check(month, o.grid(), o.people(), o.legend().codes(), o.homeCodes());
        check.problems().forEach(p -> problems.add(new Problem(Problem.Level.WARNING, null, "Bitte prüfen: " + p)));

        List<Person> people = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (PeopleAgent.Person p : o.people().people()) {
            if (!names.add(name(p.name()))) {
                continue; // the checker already says the name is there twice
            }
            int row = people.size() + 1;
            RowCheck found = check.rows().stream().filter(r -> r.person() == p).findFirst().orElse(null);
            List<Day> days = found == null ? List.of() : days(rowOf(o.grid(), found), row, month);
            if (found != null) {
                issues(p.name(), row, found.issues(), problems);
            }
            people.add(new Person(p.name(), p.qualificationText(), p.contractText(),
                    GridReader.contractOf(p.contractText()),
                    PlanPictureReader.number(p.soll(), p.name(), "Soll", row, problems),
                    PlanPictureReader.number(p.saldoVm(), p.name(), "Saldo VM", row, problems),
                    PlanPictureReader.number(p.ist(), p.name(), "Ist", row, problems),
                    PlanPictureReader.number(p.saldo(), p.name(), "Saldo", row, problems), days, row));
        }
        // a grid row that matches no person is not dropped: the PDL sees it and the reason
        for (RowCheck r : check.rows()) {
            if (r.person() == null && names.add(name(r.rowName()))) {
                int row = people.size() + 1;
                issues(r.rowName(), row, r.issues(), problems);
                people.add(new Person(r.rowName(), null, null, null, null, null, null, null,
                        days(rowOf(o.grid(), r), row, month), row));
            }
        }
        YearMonth m = month;
        List<LocalDate> holidays = o.grid().holidays().stream().filter(d -> d >= 1 && d <= m.lengthOfMonth())
                .distinct().sorted().map(m::atDay).toList();
        return new ImportedMonth(month, holidays, people, problems);
    }

    private static Row rowOf(GridAgent.Reading grid, RowCheck check) {
        return grid.rows().stream().filter(r -> r.row() == check.row() && r.rowName().equals(check.rowName()))
                .findFirst().orElseThrow();
    }

    /** The days in the month, the first reading of a day counts; an unclear cell keeps only its marks. */
    private static List<Day> days(Row row, int person, YearMonth month) {
        Map<Integer, Day> days = new LinkedHashMap<>();
        for (GridAgent.Day d : row.days()) {
            if (d.day() < 1 || d.day() > month.lengthOfMonth() || days.containsKey(d.day())
                    || d.code() == null && d.marks().isEmpty()) {
                continue; // the checker's issues say why
            }
            days.put(d.day(), new Day(month.atDay(d.day()), d.code(), d.marks(),
                    PlanPictureReader.ref(person, d.day())));
        }
        return days.values().stream().sorted((a, b) -> a.date().compareTo(b.date())).toList();
    }

    private static void issues(String name, int row, List<Issue> issues, List<Problem> problems) {
        issues.forEach(i -> problems.add(new Problem(Problem.Level.WARNING, PlanPictureReader.ref(row, null),
                "Bitte prüfen – %s: %s".formatted(name, i.text()))));
    }

    private static String name(String name) {
        return name.strip().replaceAll("\\s+", " ");
    }
}
