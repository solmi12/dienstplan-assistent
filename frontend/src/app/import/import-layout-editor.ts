import { Component, computed, input, output, signal } from '@angular/core';
import {
  CellRole,
  LayoutDraft,
  PLAIN_FIELDS,
  PlainKey,
  SheetPreview,
  TARGETS,
  Target,
  VALUE_FIELDS,
  ValueKey,
  cellRoles,
  columnLetter,
  fillFromCell,
  nextTarget,
  valueLabels,
} from './import-layout';

const ROLE_TEXT: Record<CellRole, string> = {
  day1: 'Tag 1',
  days: 'Tage',
  weekdays: 'Wochentage',
  firstName: 'Erste Person',
  names: 'Name',
  value: '',
};

/**
 * "Aufbau der Datei": the top of the sheet as in Excel (row numbers, column letters) and where the names,
 * days and values are. The PDL clicks the cells (day 1, first name, …) or types rows and columns; the page
 * reads the file again with it. Holds only the click target: the draft lives on the page.
 */
@Component({
  selector: 'app-import-layout-editor',
  templateUrl: './import-layout-editor.html',
  styleUrl: './import-layout-editor.scss',
})
export class ImportLayoutEditor {
  readonly sheet = input.required<SheetPreview>();
  readonly draft = input.required<LayoutDraft>();
  /** keyed like the backend's 400 fields: "layout.nameColumn", "layout.contract.row", "sheet" */
  readonly errors = input<Record<string, string>>({});
  readonly busy = input(false);
  /** The app found a layout itself: the PDL only corrects it and may close the form. */
  readonly canClose = input(false);
  readonly draftChange = output<LayoutDraft>();
  readonly apply = output<void>();
  readonly sheetChange = output<string>();
  readonly closed = output<void>();

  protected readonly plainFields = PLAIN_FIELDS;
  protected readonly valueFields = VALUE_FIELDS;
  protected readonly targets = TARGETS;
  protected readonly letter = columnLetter;

  /** What the next click in the sheet fills in; starts with the first empty step. */
  private readonly picked = signal<Target | null | undefined>(undefined);
  protected readonly target = computed(() => {
    const p = this.picked();
    return p === undefined ? nextTarget(this.draft(), null) : p;
  });
  protected readonly targetLabel = computed(
    () => TARGETS.find((t) => t.target === this.target())?.label ?? '',
  );

  protected readonly width = computed(() => Math.max(1, ...this.sheet().rows.map((r) => r.length)));
  protected readonly columns = computed(() => Array.from({ length: this.width() }, (_, i) => i));
  protected readonly roles = computed(() =>
    cellRoles(this.draft(), this.sheet().rows.length, this.width()),
  );
  private readonly labels = computed(() => valueLabels(this.draft()));

  protected role(r: number, c: number): CellRole | undefined {
    return this.roles().get(`${r}:${c}`);
  }

  protected cellTitle(r: number, c: number, value: string): string {
    const where = `${columnLetter(c)}${r + 1}`;
    const role = this.role(r, c);
    const what = role === 'value' ? this.labels().get(`${r}:${c}`) : role ? ROLE_TEXT[role] : '';
    return [where, what, value].filter(Boolean).join(' · ');
  }

  protected pick(t: Target): void {
    this.picked.set(this.target() === t ? null : t);
  }

  protected onCell(r: number, c: number): void {
    const t = this.target();
    if (!t) return;
    const next = fillFromCell(this.draft(), t, r, c);
    this.draftChange.emit(next);
    this.picked.set(nextTarget(next, t));
  }

  protected setPlain(key: PlainKey, event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.draftChange.emit({ ...this.draft(), plain: { ...this.draft().plain, [key]: value } });
  }

  protected setValue(key: ValueKey, part: 'column' | 'row', event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    const values = {
      ...this.draft().values,
      [key]: { ...this.draft().values[key], [part]: value },
    };
    this.draftChange.emit({ ...this.draft(), values });
  }

  protected onSheet(event: Event): void {
    this.sheetChange.emit((event.target as HTMLSelectElement).value);
  }

  protected errorOf(key: string): string {
    return this.errors()[key] ?? '';
  }

  /** Backend messages without an input here (e.g. "layout" itself): shown above the button. */
  protected readonly otherErrors = computed(() => {
    const own = new Set([
      'sheet',
      ...PLAIN_FIELDS.map((f) => `layout.${f.key}`),
      ...VALUE_FIELDS.flatMap((f) => [`layout.${f.key}.column`, `layout.${f.key}.row`]),
    ]);
    return Object.entries(this.errors())
      .filter(([k]) => !own.has(k))
      .map(([, m]) => m);
  });
}
