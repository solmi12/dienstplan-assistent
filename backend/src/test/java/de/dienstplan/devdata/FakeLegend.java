package de.dienstplan.devdata;

import static de.dienstplan.devdata.ShiftCategory.*;

import java.time.LocalTime;
import java.util.List;

/**
 * Invented legend of the fake home. F6, SLa and NFK use the example times from the project plan;
 * the other codes are invented in the same style. Real homes load their own legend (M1).
 */
final class FakeLegend {

    //                                              code   label                    category    start       end         break hours  care   FK only fixed
    static final ShiftCode F6  = new ShiftCode("F6",  "Frühdienst",             FRUEH,      t(6, 15),  t(13, 45), 30, 7.00,  true,  false, false);
    static final ShiftCode F8  = new ShiftCode("F8",  "Frühdienst kurz",        FRUEH,      t(8, 0),   t(13, 0),  0,  5.00,  true,  false, false);
    static final ShiftCode S   = new ShiftCode("S",   "Spätdienst",             SPAET,      t(13, 45), t(21, 15), 30, 7.00,  true,  false, false);
    static final ShiftCode SLA = new ShiftCode("SLa", "Spätdienst lang",        SPAET,      t(13, 0),  t(21, 30), 30, 8.00,  true,  false, false);
    static final ShiftCode NFK = new ShiftCode("NFK", "Nachtdienst Fachkraft",  NACHT,      t(20, 45), t(6, 45),  0,  10.00, true,  true,  false);
    static final ShiftCode N   = new ShiftCode("N",   "Nachtdienst",            NACHT,      t(20, 45), t(6, 45),  0,  10.00, true,  false, false);
    static final ShiftCode A1  = new ShiftCode("A1",  "Verwaltung PDL",         VERWALTUNG, t(8, 0),   t(16, 30), 30, 8.00,  false, false, false);
    static final ShiftCode QB  = new ShiftCode("QB",  "Qualitätsbeauftragte",   VERWALTUNG, t(8, 0),   t(16, 30), 30, 8.00,  false, false, false);
    static final ShiftCode SCH = new ShiftCode("SCH", "Schule (Azubi)",         SCHULE,     t(8, 0),   t(15, 30), 30, 7.00,  false, false, true);
    static final ShiftCode FW  = new ShiftCode("FW",  "Fortbildung",            SCHULE,     t(8, 0),   t(16, 0),  30, 7.50,  false, false, true);
    static final ShiftCode UR  = new ShiftCode("UR",  "Urlaub",                 ABWESEND,   null,      null,      0,  null,  false, false, true);
    static final ShiftCode WF  = new ShiftCode("WF",  "Wunschfrei",             MARKER,     null,      null,      0,  0.0,   false, false, false);
    static final ShiftCode X   = new ShiftCode("X",   "Frei",                   MARKER,     null,      null,      0,  0.0,   false, false, false);

    static final List<ShiftCode> ALL = List.of(F6, F8, S, SLA, NFK, N, A1, QB, SCH, FW, UR, WF, X);

    private static LocalTime t(int hour, int minute) {
        return LocalTime.of(hour, minute);
    }

    private FakeLegend() {
    }
}
