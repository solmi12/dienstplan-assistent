package de.dienstplan.devdata;

import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import db.devdata.LegendCsv;

/**
 * The real legend of the home, read from docs/shift-codes.csv (the only source of shift codes).
 * Only confirmed rows are used.
 * The constants are the codes the generator plans with; which code fills which slot is a test choice.
 */
final class CsvLegend {

    static final List<ShiftCode> ALL = List.copyOf(load().values());

    // Codes the fake plan uses (all real, from the CSV).
    static final ShiftCode F6 = code("F6");    // Frühdienst 06:15-13:45
    static final ShiftCode F1 = code("F1");    // Frühdienst 07:00-12:00
    static final ShiftCode S = code("S");      // Spätdienst 13:35-20:45
    static final ShiftCode SLA = code("SLa");  // Spät Lang 13:00-21:30
    static final ShiftCode N = code("N");      // Nachtdienst Hilfskraft 20:00-06:45
    static final ShiftCode NFK = code("NFK");  // Nacht Fachkraft 20:45-06:45
    static final ShiftCode A3 = code("A3");    // Administration Normal 08:00-16:30
    static final ShiftCode QB = code("QB");    // Qualitätsbeauftragter 07:30-13:30
    static final ShiftCode ABS = code("ABS");  // Schule Augusta-Bender (test choice for the Azubis' school days)
    static final ShiftCode FW = code("FW");    // Fort- und Weiterbildung (intern)
    static final ShiftCode UR = code("UR");    // Urlaub (GW)
    static final ShiftCode WF = code("WF");    // Wunsch Frei
    static final ShiftCode X = code("X");      // Frei

    static ShiftCode code(String code) {
        return ALL.stream().filter(c -> c.code().equals(code)).findFirst()
                .orElseThrow(() -> new IllegalStateException(code + " is not (or not yet confirmed) in docs/shift-codes.csv"));
    }

    /** Only confirmed rows (LegendCsv: no "?" in any field), via the same reader the Flyway dev seed uses. */
    private static Map<String, ShiftCode> load() {
        Map<String, ShiftCode> codes = new LinkedHashMap<>();
        for (LegendCsv.Row row : LegendCsv.confirmedRows()) {
            ShiftCategory category = ShiftCategory.valueOf(row.category());
            boolean split = row.start().contains("|");  // GD: never planned by the generator
            codes.put(row.code(), new ShiftCode(row.code(), row.name(), category,
                    split || row.start().isEmpty() ? null : LocalTime.parse(row.start()),
                    split || row.end().isEmpty() ? null : LocalTime.parse(row.end()),
                    row.start(), row.end(), row.breakMin(),
                    row.paidHours().isEmpty() ? null : Double.valueOf(row.paidHours()), row.paidHours(),
                    Boolean.parseBoolean(row.countsForCare()),
                    category == ShiftCategory.ABWESEND || category == ShiftCategory.SCHULE));
        }
        return codes;
    }

    private CsvLegend() {
    }
}
