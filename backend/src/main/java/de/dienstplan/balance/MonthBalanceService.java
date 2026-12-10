package de.dienstplan.balance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Soll and Saldo VM for person-months without a stored balance (months the app plans itself, user decision
 * 2026-11-30): Soll = the confirmed formula of the contract's period × the contract valid on the 1st (else the
 * latest valid in the month); Saldo VM = Saldo of the month before, as stored (imported) or calculated the same
 * way from that month's plan (Saldo = Saldo VM + Ist - Soll). Unknown stays null, never guessed.
 */
@Service
public class MonthBalanceService {

    /** How far back a chain of planned months is followed to find a stored Saldo. */
    static final int MAX_MONTHS_BACK = 36;

    /** @param soll null = no contract or no confirmed formula; saldoVm null = no Saldo of the month before known */
    public record Start(BigDecimal soll, BigDecimal saldoVm) {
    }

    private final JdbcTemplate jdbc;
    private final SollFormulaService formulas;

    MonthBalanceService(JdbcTemplate jdbc, SollFormulaService formulas) {
        this.jdbc = jdbc;
        this.formulas = formulas;
    }

    /** For each person: Soll and Saldo VM of the month (also for people with a stored balance: then as stored). */
    @Transactional(readOnly = true)
    public Map<UUID, Start> start(YearMonth month, Collection<UUID> employees) {
        Map<UUID, Start> result = new HashMap<>();
        for (UUID e : employees) {
            result.put(e, start(e, month, 0));
        }
        return result;
    }

    /** Ist of a month = paid hours of the entries of its plan (latest CHOSEN or PLANNING schedule); 0 without. */
    BigDecimal planIst(UUID employee, YearMonth month) {
        BigDecimal ist = jdbc.queryForObject("""
                SELECT coalesce(sum(c.hours), 0) FROM assignment a JOIN shift_code c ON c.id = a.shift_code_id
                WHERE a.employee_id = ? AND a.schedule_id = (
                    SELECT id FROM schedule s WHERE s.home_id = a.home_id AND s.month = ? AND s.status IN ('CHOSEN', 'PLANNING')
                    ORDER BY created_at DESC LIMIT 1)""", BigDecimal.class, employee, month.atDay(1));
        return ist == null ? BigDecimal.ZERO : ist;
    }

    private Start start(UUID employee, YearMonth month, int depth) {
        Optional<Stored> stored = stored(employee, month);
        if (stored.isPresent()) {
            return new Start(stored.get().soll(), stored.get().saldoVm());
        }
        return new Start(soll(employee, month), saldoBefore(employee, month, depth));
    }

    /** Saldo of the month before: stored, or calculated from its plan; null if unknown. */
    private BigDecimal saldoBefore(UUID employee, YearMonth month, int depth) {
        YearMonth before = month.minusMonths(1);
        Optional<Stored> stored = stored(employee, before);
        if (stored.isPresent()) {
            return stored.get().saldo();
        }
        if (depth >= MAX_MONTHS_BACK || !hasPlan(employee, before)) {
            return null;
        }
        Start s = start(employee, before, depth + 1);
        if (s.soll() == null || s.saldoVm() == null) {
            return null;
        }
        return s.saldoVm().add(planIst(employee, before)).subtract(s.soll());
    }

    private record Stored(BigDecimal soll, BigDecimal saldoVm, BigDecimal saldo) {
    }

    private Optional<Stored> stored(UUID employee, YearMonth month) {
        return jdbc.query("SELECT soll_hours, saldo_vm, saldo FROM month_balance WHERE employee_id = ? AND month = ?",
                (rs, n) -> new Stored(rs.getBigDecimal("soll_hours"), rs.getBigDecimal("saldo_vm"), rs.getBigDecimal("saldo")),
                employee, month.atDay(1)).stream().findFirst();
    }

    private boolean hasPlan(UUID employee, YearMonth month) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM schedule s JOIN employee e ON e.home_id = s.home_id
                               WHERE e.id = ? AND s.month = ? AND s.status IN ('CHOSEN', 'PLANNING'))""",
                Boolean.class, employee, month.atDay(1)));
    }

    /** Soll by the confirmed formula of the contract valid on the 1st (else the latest one valid in the month). */
    private BigDecimal soll(UUID employee, YearMonth month) {
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();
        List<Object[]> contract = jdbc.query("""
                SELECT hours, period FROM contract
                WHERE employee_id = ? AND valid_from <= ? AND (valid_to IS NULL OR valid_to >= ?)
                ORDER BY (valid_from <= ?) DESC, valid_from DESC LIMIT 1""",
                (rs, n) -> new Object[] {rs.getBigDecimal("hours"), rs.getString("period")}, employee, last, first, first);
        if (contract.isEmpty()) {
            return null;
        }
        return SollFormulaService.soll(formulas.validOn(first), SollFormula.Period.valueOf((String) contract.get(0)[1]),
                (BigDecimal) contract.get(0)[0], month).orElse(null);
    }
}
