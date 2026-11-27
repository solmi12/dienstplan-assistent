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

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(R__dev_legend.class);

    /** Without the CSV a fixed checksum: as soon as the CSV is there, the checksum changes and the seed runs. */
    @Override
    public Integer getChecksum() {
        return LegendCsv.available() ? LegendCsv.checksum() : 0;
    }

    /** Without docs/shift-codes.csv (git-ignored) nothing is loaded and nothing is retired; the backend still starts. */
    @Override
    public void migrate(Context context) throws Exception {
        if (!LegendCsv.available()) {
            LOG.warn("docs/shift-codes.csv fehlt (git-ignored): Dev-Legende nicht geladen, vorhandene Dienste bleiben unverändert");
            return;
        }
        LegendCsv.loadInto(context.getConnection(), DEV_HOME, VALID_FROM, LegendCsv.read());
    }
}
