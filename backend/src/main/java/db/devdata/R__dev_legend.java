package db.devdata;

import java.time.LocalDate;
import java.util.UUID;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Dev profile only (location classpath:db/devdata): loads the real legend from docs/shift-codes.csv into
 * the dev home. Repeatable: runs again whenever the CSV changes (checksum = CSV content).
 */
public class R__dev_legend extends BaseJavaMigration {

    static final UUID DEV_HOME = UUID.fromString("a0000000-0000-4000-8000-000000000001");

    /**
     * The CSV has no "valid from" date. Technical start date meaning "valid before any plan in the app";
     * a later change by the PDL creates a new version with its own date.
     */
    static final LocalDate VALID_FROM = LocalDate.of(2000, 1, 1);

    @Override
    public Integer getChecksum() {
        return LegendCsv.checksum();
    }

    @Override
    public void migrate(Context context) throws Exception {
        LegendCsv.loadInto(context.getConnection(), DEV_HOME, VALID_FROM, LegendCsv.read());
    }
}
