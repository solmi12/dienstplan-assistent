import { ImportResult } from './import-answers';
import { ImportPreview, monthLabel } from './import-preview';

/** One file of a multi-file import. */
export interface QueueItem {
  /** stable key in the list (the file name may repeat) */
  key: number;
  file: File;
  /** first read: still running */
  reading: boolean;
  /** month named in the file, or null */
  fileMonth: string | null;
  /** the PDL's month for a file without one ("2026-12"), sent with every call for that file */
  chosenMonth: string;
  /** why the file cannot be imported (upload refused or an ERROR problem), or '' */
  problem: string;
  status: 'waiting' | 'done' | 'skipped' | 'cancelled';
  /** the app did not understand the file's layout: the PDL shows it during the run */
  needsLayout?: boolean;
  result: ImportResult | null;
}

export function newItem(key: number, file: File): QueueItem {
  return {
    key,
    file,
    reading: true,
    fileMonth: null,
    chosenMonth: '',
    problem: '',
    status: 'waiting',
    result: null,
  };
}

/** What the first read (preview only to learn the month) tells about a file. */
export function afterFirstRead(item: QueueItem, preview: ImportPreview): QueueItem {
  const error = preview.problems.find((p) => p.level === 'ERROR');
  // the PDL shows the layout when the file's turn comes
  const needsLayout = preview.questions.some((q) => q.type === 'LAYOUT_MISSING');
  return {
    ...item,
    reading: false,
    fileMonth: preview.month,
    needsLayout,
    problem:
      preview.canImport || needsLayout
        ? ''
        : (error?.message ?? 'Die Datei kann nicht importiert werden.'),
  };
}

/** The month a file is imported as: from the file, else the PDL's choice ('' = still missing). */
export function monthOf(item: QueueItem): string {
  return item.fileMonth ?? item.chosenMonth;
}

/** The month to send with the calls: only when the file names none. */
export function monthParam(item: QueueItem): string | undefined {
  return item.fileMonth ? undefined : item.chosenMonth || undefined;
}

/** Files that will be imported: readable, with a month. */
export function importable(items: QueueItem[]): QueueItem[] {
  return items.filter((i) => !i.reading && !i.problem && monthOf(i));
}

/**
 * Oldest month first, so people created in an earlier month are known in the later ones.
 * Files without a month next, files that cannot be imported last.
 */
export function sortByMonth(items: QueueItem[]): QueueItem[] {
  return [...items].sort((a, b) => {
    if (!!a.problem !== !!b.problem) return a.problem ? 1 : -1;
    const ma = monthOf(a) || '9999-99';
    const mb = monthOf(b) || '9999-99';
    return ma.localeCompare(mb) || a.key - b.key;
  });
}

/** Months that appear in more than one file: the later file would replace the earlier import. */
export function duplicateMonths(items: QueueItem[]): Set<string> {
  const seen = new Set<string>();
  const twice = new Set<string>();
  for (const i of items) {
    const m = monthOf(i);
    if (!m || i.problem) continue;
    if (seen.has(m)) twice.add(m);
    seen.add(m);
  }
  return twice;
}

/** What the order list may start with; '' = ready. */
export function startBlocker(items: QueueItem[]): string {
  if (items.some((i) => i.reading)) return 'Die Dateien werden noch gelesen …';
  const missing = items.filter((i) => !i.problem && !monthOf(i)).length;
  if (missing) {
    return missing === 1
      ? 'Bei einer Datei fehlt der Monat.'
      : `Bei ${missing} Dateien fehlt der Monat.`;
  }
  if (importable(items).length === 0) return 'Keine Datei kann importiert werden.';
  return '';
}

/** "November 2026", or "Monat fehlt". */
export function itemMonthLabel(item: QueueItem): string {
  const m = monthOf(item);
  return m ? monthLabel(m) : 'Monat fehlt';
}
