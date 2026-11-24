package de.dienstplan;

import java.util.function.Consumer;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Superuser access to the test database, for test setup across homes (bypasses row-level security).
 * The application itself runs as the app user, like in production.
 */
public record AdminDb(JdbcTemplate jdbc, TransactionTemplate tx) {

    /** Runs the work in a transaction that is always rolled back. */
    public void inRollback(Consumer<JdbcTemplate> work) {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            work.accept(jdbc);
        });
    }
}
