package db.devdata;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Time;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32;

/**
 * Reads the home's real legend, docs/shift-codes.csv (copied onto the classpath as legend/shift-codes.csv
 * by Maven), and writes it into shift_code. The CSV is the only source of shift codes.
 *
 * <p>A row is CONFIRMED when no field contains "?". Only confirmed rows are loaded; a "?" means the
 * row (e.g. a code unreadable on the photo) still waits for the user's confirmation.
 */
public final class LegendCsv {

    public static final String RESOURCE = "legend/shift-codes.csv";
    private static final String HEADER = "code,name,start,end,break_min,paid_hours,category,counts_for_care";

    /** One CSV row, every value exactly as written. */
    public record Row(String code, String name, String start, String end, String breakMin, String paidHours,
                      String category, String countsForCare) {

        public boolean confirmed() {
            return Arrays.stream(new String[] {code, name, start, end, breakMin, paidHours, category, countsForCare})
                    .noneMatch(value -> value.contains("?"));
        }

        /** Split shifts are written as "06:45-10:45|15:00-20:45" in the start column. */
        boolean split() {
            return start.contains("|");
        }
    }

    public static List<Row> read() {
        String text = new String(bytes(), StandardCharsets.UTF_8).replace("\r", "");
        List<String> lines = text.lines().filter(line -> !line.isBlank()).toList();
        if (!lines.getFirst().equals(HEADER)) {
            throw new IllegalStateException(RESOURCE + ": unexpected header " + lines.getFirst());
        }
        List<Row> rows = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] f = line.split(",", -1);
            if (f.length != 8) {
                throw new IllegalStateException(RESOURCE + ": expected 8 columns: " + line);
            }
            rows.add(new Row(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7]));
        }
        return rows;
    }

    public static List<Row> confirmedRows() {
        return read().stream().filter(Row::confirmed).toList();
    }

    /** Changes whenever the CSV changes, so Flyway re-runs the dev seed. */
    public static int checksum() {
        CRC32 crc = new CRC32();
        crc.update(bytes());
        return (int) crc.getValue();
    }

    /**
     * Writes the confirmed rows into the home's legend (owner connection, RLS does not apply).
     * Legend fields are updated, settings the PDL makes (allowed qualifications, building, "ganzer Tag")
     * are kept: "ganzer Tag" (blocks_day) is only set when a code is inserted.
     * A code of this version that is no longer in the CSV is retired (active = false), never deleted.
     */
    public static void loadInto(Connection connection, UUID homeId, LocalDate validFrom, List<Row> rows) throws SQLException {
        List<Row> confirmed = rows.stream().filter(Row::confirmed).toList();
        String upsert = """
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time,
                                        start_time_2, end_time_2, break_min, hours, counts_for_care, locked,
                                        active, valid_from, blocks_day)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, true, ?, ?)
                ON CONFLICT (home_id, code, valid_from) DO UPDATE SET
                    label = EXCLUDED.label, category = EXCLUDED.category, kind = EXCLUDED.kind,
                    start_time = EXCLUDED.start_time, end_time = EXCLUDED.end_time,
                    start_time_2 = EXCLUDED.start_time_2, end_time_2 = EXCLUDED.end_time_2,
                    break_min = EXCLUDED.break_min, hours = EXCLUDED.hours,
                    counts_for_care = EXCLUDED.counts_for_care, locked = EXCLUDED.locked, active = true""";
        try (PreparedStatement ps = connection.prepareStatement(upsert)) {
            for (Row row : confirmed) {
                String[] first = row.split() ? row.start().split("\\|")[0].split("-") : new String[] {row.start(), row.end()};
                String[] second = row.split() ? row.start().split("\\|")[1].split("-") : null;
                ps.setObject(1, homeId);
                ps.setString(2, row.code());
                ps.setString(3, row.name());
                ps.setString(4, row.category());
                ps.setString(5, "MARKER".equals(row.category()) ? "MARKER" : "MAIN");
                ps.setTime(6, time(first[0]));
                ps.setTime(7, time(first[1]));
                ps.setTime(8, second == null ? null : time(second[0]));
                ps.setTime(9, second == null ? null : time(second[1]));
                ps.setObject(10, row.breakMin().isEmpty() ? null : Integer.valueOf(row.breakMin()), java.sql.Types.INTEGER);
                ps.setBigDecimal(11, row.paidHours().isEmpty() ? null : new BigDecimal(row.paidHours()));
                ps.setBoolean(12, Boolean.parseBoolean(row.countsForCare()));
                ps.setBoolean(13, locked(row.code(), row.category()));
                ps.setObject(14, validFrom);
                ps.setBoolean(15, blocksDay(row));
                ps.addBatch();
            }
            ps.executeBatch();
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE shift_code SET active = false WHERE home_id = ? AND valid_from = ? AND NOT (code = ANY (?))")) {
            ps.setObject(1, homeId);
            ps.setObject(2, validFrom);
            ps.setArray(3, connection.createArrayOf("varchar", confirmed.stream().map(Row::code).toArray()));
            ps.executeUpdate();
        }
    }

    /** Codes of ABWESEND / SCHULE that may still go together with a shift (user decision 2026-11-25). */
    private static final java.util.Set<String> ALLOWED_WITH_SHIFT = java.util.Set.of("FW");

    /** Markers that are fixed whole-day entries like Urlaub: WF "Wunsch Frei" (user decision 2026-11-27). */
    private static final java.util.Set<String> WHOLE_DAY_MARKERS = java.util.Set.of("WF");

    /**
     * Fixed entry (the planner never changes it). Project plan: Urlaub, Schule and FW (categories ABWESEND,
     * SCHULE); Wunschfrei WF too (user decision 2026-11-27).
     */
    static boolean locked(String code, String category) {
        return "ABWESEND".equals(category) || "SCHULE".equals(category)
                || ("MARKER".equals(category) && WHOLE_DAY_MARKERS.contains(code));
    }

    /** "Ganzer Tag – kein Dienst daneben": Urlaub, Krank, Schule, WF yes; FW no; the PDL may change it. */
    static boolean blocksDay(Row row) {
        return blocksDay(row.code(), row.category());
    }

    /** Same, for a code and its category as in the CSV (also used by the fake-data rule check). */
    public static boolean blocksDay(String code, String category) {
        return locked(code, category) && !ALLOWED_WITH_SHIFT.contains(code);
    }

    private static Time time(String value) {
        return value.isEmpty() ? null : Time.valueOf(LocalTime.parse(value));
    }

    /**
     * Whether docs/shift-codes.csv is on the classpath. It is git-ignored (real legend), so a clean checkout
     * (CI, new worktree) has none: the dev seed and the tests that need it then skip.
     */
    public static boolean available() {
        return LegendCsv.class.getClassLoader().getResource(RESOURCE) != null;
    }

    private static byte[] bytes() {
        try (InputStream in = LegendCsv.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(RESOURCE + " not on the classpath (copied from docs/ by Maven)");
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private LegendCsv() {
    }
}
