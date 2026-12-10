package de.dienstplan.balance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.balance.SollFormulaDtos.CandidateDto;
import de.dienstplan.balance.SollFormulaDtos.Confirmed;
import de.dienstplan.balance.SollFormulaDtos.Current;
import de.dienstplan.balance.SollFormulaDtos.MismatchDto;
import de.dienstplan.balance.SollFormulaDtos.PeriodSuggestion;
import de.dienstplan.balance.SollFormulaDtos.Request;
import de.dienstplan.balance.SollFormulaDtos.Suggestion;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;

/** Suggests the Soll formula from the imported months, keeps the formulas the PDL confirmed (versioned). */
@Service
public class SollFormulaService {

    static final String AUDIT_ENTITY = "soll_formula";

    private final JdbcTemplate jdbc;
    private final AuditLog audit;

    SollFormulaService(JdbcTemplate jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** Read-only: imported Soll values (month_balance) against every formula. */
    @Transactional(readOnly = true)
    public Suggestion suggestion() {
        UUID home = home();
        List<SollLearner.Observation> seen = new ArrayList<>();
        jdbc.query("""
                SELECT e.name, m.month, m.soll_hours, c.name AS contract, c.hours, c.period
                FROM month_balance m
                JOIN employee e ON e.id = m.employee_id
                JOIN contract c ON c.employee_id = m.employee_id
                     AND c.valid_from <= m.month
                     AND (c.valid_to IS NULL OR c.valid_to >= (m.month + INTERVAL '1 month - 1 day')::date)
                WHERE m.home_id = ?
                  AND (SELECT count(*) FROM contract c2 WHERE c2.employee_id = m.employee_id
                         AND c2.valid_from <= (m.month + INTERVAL '1 month - 1 day')::date
                         AND (c2.valid_to IS NULL OR c2.valid_to >= m.month)) = 1
                ORDER BY m.month, e.name""", rs -> {
            seen.add(new SollLearner.Observation(rs.getString("name"), YearMonth.from(rs.getObject("month", LocalDate.class)),
                    rs.getString("contract"), rs.getBigDecimal("hours"), SollFormula.Period.valueOf(rs.getString("period")),
                    rs.getBigDecimal("soll_hours")));
        }, home);
        List<String> months = jdbc.queryForList("""
                SELECT DISTINCT month FROM month_balance WHERE home_id = ? ORDER BY month""", LocalDate.class, home)
                .stream().map(d -> YearMonth.from(d).toString()).toList();
        return new Suggestion(months, dto(SollLearner.learn(SollFormula.Period.WOCHE, seen)),
                dto(SollLearner.learn(SollFormula.Period.JAHR, seen)));
    }

    /** The formulas valid on this day. */
    @Transactional(readOnly = true)
    public Current current(LocalDate day) {
        return new Current(confirmed(SollFormula.Period.WOCHE, day), confirmed(SollFormula.Period.JAHR, day));
    }

    /** Formula per period valid on this day (missing = not confirmed). For the balance of planned months. */
    @Transactional(readOnly = true)
    public Map<SollFormula.Period, SollFormula> validOn(LocalDate day) {
        UUID home = home();
        Map<SollFormula.Period, SollFormula> valid = new EnumMap<>(SollFormula.Period.class);
        jdbc.query("""
                SELECT period, formula FROM soll_formula
                WHERE home_id = ? AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)""", rs -> {
            valid.put(SollFormula.Period.valueOf(rs.getString("period")), SollFormula.valueOf(rs.getString("formula")));
        }, home, day, day);
        return valid;
    }

    /** The PDL confirms (or changes) the formula of a period from validFrom on. */
    @Transactional
    public Confirmed set(String periodText, Request request) {
        UUID home = home();
        SollFormula.Period period = period(periodText);
        if (request == null || request.formula() == null || request.formula().isBlank()) {
            throw new FieldProblemException("formula", "Bitte eine Formel wählen");
        }
        SollFormula formula;
        try {
            formula = SollFormula.valueOf(request.formula());
        } catch (IllegalArgumentException e) {
            throw new FieldProblemException("formula", "Unbekannte Formel „%s“".formatted(request.formula()));
        }
        if (formula.period != period) {
            throw new FieldProblemException("formula", period == SollFormula.Period.WOCHE
                    ? "Diese Formel gilt für Verträge mit Std./Jahr, nicht Std./Woche"
                    : "Diese Formel gilt für Verträge mit Std./Woche, nicht Std./Jahr");
        }
        if (request.validFrom() == null) {
            throw new FieldProblemException("validFrom", "„Gültig ab“ fehlt");
        }
        record Row(UUID id, LocalDate validFrom, String formula) {
        }
        Optional<Row> latest = jdbc.query("""
                SELECT id, valid_from, formula FROM soll_formula WHERE home_id = ? AND period = ?
                ORDER BY valid_from DESC LIMIT 1""", (rs, n) -> new Row(rs.getObject("id", UUID.class),
                rs.getObject("valid_from", LocalDate.class), rs.getString("formula")), home, period.name()).stream().findFirst();
        if (latest.isPresent() && request.validFrom().isBefore(latest.get().validFrom())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Es gibt schon eine Soll-Formel ab %s. Gültig ab darf nicht davor liegen.".formatted(latest.get().validFrom()));
        }
        Confirmed before = confirmed(period, request.validFrom());
        UUID id;
        if (latest.isPresent() && latest.get().validFrom().equals(request.validFrom())) {
            id = latest.get().id();
            jdbc.update("UPDATE soll_formula SET formula = ? WHERE id = ?", formula.name(), id);
        } else {
            latest.ifPresent(row -> jdbc.update("UPDATE soll_formula SET valid_to = ? WHERE id = ?",
                    request.validFrom().minusDays(1), row.id()));
            id = jdbc.queryForObject("""
                    INSERT INTO soll_formula (home_id, period, formula, valid_from) VALUES (?, ?, ?, ?) RETURNING id""",
                    UUID.class, home, period.name(), formula.name(), request.validFrom());
        }
        Confirmed after = confirmed(period, request.validFrom());
        audit.record("UPDATE", AUDIT_ENTITY, id, before, after);
        return after;
    }

    private Confirmed confirmed(SollFormula.Period period, LocalDate day) {
        return jdbc.query("""
                SELECT formula, valid_from FROM soll_formula
                WHERE home_id = ? AND period = ? AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)""",
                (rs, n) -> {
                    SollFormula f = SollFormula.valueOf(rs.getString("formula"));
                    return new Confirmed(period.name(), f.name(), f.label, rs.getObject("valid_from", LocalDate.class));
                }, home(), period.name(), day, day).stream().findFirst().orElse(null);
    }

    private static PeriodSuggestion dto(SollLearner.Result r) {
        return new PeriodSuggestion(r.observations(), r.recommended() == null ? null : r.recommended().name(),
                r.candidates().stream().map(c -> new CandidateDto(c.formula().name(), c.formula().label, c.matched(), c.total())).toList(),
                r.mismatches().stream().map(m -> new MismatchDto(m.name(), m.month().toString(), m.contractName(), m.soll(), m.computed())).toList());
    }

    static SollFormula.Period period(String text) {
        try {
            return SollFormula.Period.valueOf(text.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new FieldProblemException("period", "Zeitraum bitte „WOCHE“ oder „JAHR“");
        }
    }

    private static UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
    }

    /** Soll of a month for a contract, if a formula is confirmed for its period. */
    public static Optional<BigDecimal> soll(Map<SollFormula.Period, SollFormula> formulas, SollFormula.Period period,
                                            BigDecimal hours, YearMonth month) {
        SollFormula f = formulas.get(period);
        return f == null || hours == null ? Optional.empty() : Optional.of(f.soll(hours, month));
    }
}
