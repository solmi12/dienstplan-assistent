/**
 * Counter row under the plan (backend POST /api/rule-check/staffing-count): per staffing line and day the
 * Fachkräfte and Helfer planned, counted by the backend exactly like the staffing rules.
 */
export type StaffingStatus = 'OK' | 'BELOW_IDEAL' | 'BELOW_MIN';

export interface StaffingCountAnswer {
  lines: {
    buildingId: string | null;
    /** null = all stations together */
    stationCode: string | null;
    shift: 'FRUEH' | 'SPAET' | 'NACHT' | 'GETEILT';
    minFachkraft: number;
    minHelfer: number;
    idealFachkraft: number | null;
    idealHelfer: number | null;
  }[];
  /** counts[i] belongs to lines[i] */
  days: { date: string; counts: { fachkraft: number; helfer: number; status: StaffingStatus }[] }[];
}

/** One footer row of the grid. */
export interface CounterRow {
  /** "Früh AB", "Nacht alle" */
  label: string;
  /** "mindestens 1 Fachkraft + 2 Helfer, besser 2 + 2" */
  title: string;
  /** per day: "1+2" (Fachkräfte + Helfer) and how it stands */
  cells: Map<string, { text: string; status: StaffingStatus; title: string }>;
}

const SHIFT: Record<string, string> = {
  FRUEH: 'Früh',
  SPAET: 'Spät',
  NACHT: 'Nacht',
  GETEILT: 'Geteilt',
};
const STATUS: Record<StaffingStatus, string> = {
  OK: 'erfüllt',
  BELOW_IDEAL: 'Minimum erfüllt, „besser“ nicht',
  BELOW_MIN: 'unter dem Minimum',
};

/** Footer rows; with a station filter only that station's lines and the whole-home lines. */
export function counterRows(
  answer: StaffingCountAnswer,
  station: string | null = null,
): CounterRow[] {
  return answer.lines
    .map((line, i) => ({ line, i }))
    .filter(({ line }) => !station || !line.stationCode || line.stationCode === station)
    .map(({ line, i }) => {
      const better =
        line.idealFachkraft != null || line.idealHelfer != null
          ? `, besser ${line.idealFachkraft ?? line.minFachkraft} + ${line.idealHelfer ?? line.minHelfer}`
          : '';
      const cells = new Map<string, { text: string; status: StaffingStatus; title: string }>();
      for (const d of answer.days) {
        const c = d.counts[i];
        if (!c) continue;
        cells.set(d.date, {
          text: `${c.fachkraft}+${c.helfer}`,
          status: c.status,
          title: `${c.fachkraft} ${c.fachkraft === 1 ? 'Fachkraft' : 'Fachkräfte'}, ${c.helfer} Helfer: ${STATUS[c.status]}`,
        });
      }
      return {
        label: `${SHIFT[line.shift] ?? line.shift} ${line.stationCode ?? 'alle'}`,
        title: `mindestens ${line.minFachkraft} Fachkraft + ${line.minHelfer} Helfer${better}`,
        cells,
      };
    });
}
