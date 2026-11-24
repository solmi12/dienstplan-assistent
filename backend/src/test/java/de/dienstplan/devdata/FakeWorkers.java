package de.dienstplan.devdata;

import static de.dienstplan.devdata.Building.AB;
import static de.dienstplan.devdata.Building.NB;
import static de.dienstplan.devdata.Qualification.*;
import static de.dienstplan.devdata.Worker.Duty.*;

import java.util.EnumSet;
import java.util.List;

/**
 * 30 invented workers (names are made-up combinations, not real employees).
 * 4 leaders, 11 Pflegefachkräfte, 13 Pflegehilfskräfte, 2 Azubis; 7 of them are night staff.
 */
final class FakeWorkers {

    static final List<Worker> ALL = List.of(
            //  id  Nachname     Vorname    Qualifikation      Haus  auch NB/AB  Std/Woche Dienst Saldo-Vortrag
            w(1,  "Brandt",    "Sabine",  PDL,              AB, true,  40.0, ADMIN_ONLY, 6.5),
            w(2,  "Kessler",   "Thomas",  STELLV_PDL,       NB, true,  40.0, DAY,   -2.0),
            w(3,  "Lorenz",    "Petra",   WBL,              AB, false, 38.5, DAY,    4.0),
            w(4,  "Vogel",     "Markus",  WBL,              NB, false, 38.5, DAY,    0.0),
            w(5,  "Hahn",      "Julia",   PFLEGEFACHKRAFT,  AB, false, 38.5, DAY,   12.5),
            w(6,  "Krüger",    "Stefan",  PFLEGEFACHKRAFT,  AB, true,  30.0, DAY,   -4.5),
            w(7,  "Seidel",    "Maria",   PFLEGEFACHKRAFT,  AB, false, 38.5, DAY,    3.0),
            w(8,  "Arnold",    "Katrin",  PFLEGEFACHKRAFT,  AB, false, 20.0, DAY,    0.0),
            w(9,  "Franke",    "Daniel",  PFLEGEFACHKRAFT,  NB, false, 38.5, DAY,   -8.0),
            w(10, "Busch",     "Anja",    PFLEGEFACHKRAFT,  NB, true,  30.0, DAY,    1.5),
            w(11, "Engel",     "Tobias",  PFLEGEFACHKRAFT,  NB, false, 38.5, DAY,   20.0),
            w(12, "Pohl",      "Nicole",  PFLEGEFACHKRAFT,  NB, false, 25.0, DAY,    0.0),
            w(13, "Ludwig",    "Andrea",  PFLEGEFACHKRAFT,  AB, true,  30.0, NIGHT,  5.0),
            w(14, "Winter",    "Frank",   PFLEGEFACHKRAFT,  NB, true,  30.0, NIGHT, -3.0),
            w(15, "Kuhn",      "Monika",  PFLEGEFACHKRAFT,  AB, true,  25.0, NIGHT,  0.0),
            w(16, "Böhm",      "Sandra",  PFLEGEHILFSKRAFT, AB, false, 38.5, DAY,    7.0),
            w(17, "Graf",      "Michael", PFLEGEHILFSKRAFT, AB, false, 30.0, DAY,    0.0),
            w(18, "Roth",      "Claudia", PFLEGEHILFSKRAFT, AB, false, 20.0, DAY,   -1.5),
            w(19, "Beck",      "Sven",    PFLEGEHILFSKRAFT, AB, true,  38.5, DAY,    9.0),
            w(20, "Jung",      "Melanie", PFLEGEHILFSKRAFT, AB, false, 30.0, DAY,    0.0),
            w(21, "Lang",      "Heike",   PFLEGEHILFSKRAFT, NB, false, 38.5, DAY,   -6.0),
            w(22, "Albrecht",  "Jan",     PFLEGEHILFSKRAFT, NB, false, 30.0, DAY,    2.0),
            w(23, "Schulze",   "Ines",    PFLEGEHILFSKRAFT, NB, true,  25.0, DAY,    0.0),
            w(24, "Walter",    "Birgit",  PFLEGEHILFSKRAFT, NB, false, 38.5, DAY,   15.0),
            w(25, "Haas",      "Karin",   PFLEGEHILFSKRAFT, AB, true,  38.5, NIGHT,  0.0),
            w(26, "Sauer",     "Uwe",     PFLEGEHILFSKRAFT, NB, true,  38.5, NIGHT,  4.5),
            w(27, "Pfeiffer",  "Doris",   PFLEGEHILFSKRAFT, AB, true,  30.0, NIGHT, -2.5),
            w(28, "Ziegler",   "Rainer",  PFLEGEHILFSKRAFT, NB, true,  30.0, NIGHT,  0.0),
            w(29, "Möller",    "Lena",    AZUBI,            AB, false, 39.0, DAY,    0.0),
            w(30, "Kraus",     "Jonas",   AZUBI,            NB, false, 39.0, DAY,    0.0));

    private static Worker w(int id, String last, String first, Qualification q, Building home,
                            boolean bothBuildings, double weeklyHours, Worker.Duty duty, double saldo) {
        var buildings = bothBuildings ? EnumSet.of(AB, NB) : EnumSet.of(home);
        return new Worker(id, last, first, q, home, buildings, weeklyHours, duty, saldo);
    }

    static Worker byId(int id) {
        return ALL.get(id - 1);
    }

    private FakeWorkers() {
    }
}
