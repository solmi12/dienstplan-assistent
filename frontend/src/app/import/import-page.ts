import { HttpErrorResponse, httpResource } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { CurrentUser } from '../auth/current-user';
import { Building } from '../employees/employee';
import { fieldErrors } from '../employees/employee-api';
import { APP_SETTINGS } from '../settings';
import { Names } from '../rulecheck/violations';
import { orderCodes } from '../plan/plan-edit';
import { ShiftCode } from '../shiftcodes/shift-code';
import { Icon } from '../shared/icon';
import { ImportApi } from './import-api';
import {
  Action,
  AnswerDraft,
  AnswerErrors,
  Drafts,
  ImportResult,
  draftsFor,
  isHidden,
  serverErrors,
  stationOptions,
  toAnswers,
  validateAnswers,
} from './import-answers';
import { ImportPlanTable } from './import-plan-table';
import { ImportLayoutEditor } from './import-layout-editor';
import { ImportLayouts } from './import-layouts';
import { Layout, LayoutDraft, draftFrom, toLayout, validateLayout } from './import-layout';
import {
  CONFLICT_GROUP,
  OWN_INPUT,
  CodeDecision,
  ImportPreview,
  ImportQuestion,
  PersonPreview,
  conflictsByPerson,
  groupQuestions,
  monthLabel,
  uploadErrorMessage,
} from './import-preview';
import { CodeOption, ImportQuestionCard } from './import-question';
import { ImportResultView } from './import-result';
import { ImportQueueView } from './import-queue-view';
import { ImportCodeSuggestions } from './import-code-suggestions';
import { ImportRunBar } from './import-run-bar';
import {
  QueueItem,
  afterFirstRead,
  importable,
  itemMonthLabel,
  monthParam,
  newItem,
  sortByMonth,
} from './import-queue';
import { isPlanPicture, shrinkPhoto } from './plan-pictures';

/**
 * Import of a plan, for the PDL: an Excel file, or photos / PDF of one plan (collected first: picked, dropped or
 * taken with the camera, then "Plan lesen"; the backend's AI reads them once, the preview's readingId is sent
 * instead of the pictures afterwards):
 * 1. upload -> preview (POST /api/imports/preview): problems, questions and the plan, nothing saved;
 * 2. the PDL answers every question, then "Importieren" (POST /api/imports) saves all or nothing;
 * 3. the result shows what was created and skipped, and the rule check of the month.
 */
@Component({
  selector: 'app-import-page',
  imports: [
    NgTemplateOutlet,
    Icon,
    ImportPlanTable,
    ImportLayoutEditor,
    ImportCodeSuggestions,
    ImportLayouts,
    ImportQuestionCard,
    ImportResultView,
    ImportQueueView,
    ImportRunBar,
  ],
  templateUrl: './import-page.html',
  styleUrl: './import-page.scss',
})
export class ImportPage {
  private readonly api = inject(ImportApi);
  private readonly settings = inject(APP_SETTINGS);
  protected readonly user = inject(CurrentUser);

  protected readonly file = signal<File | null>(null);
  /** Photos / PDF collected for one plan, before "Plan lesen". */
  protected readonly pictures = signal<File[]>([]);
  /** The pictures of the plan being read / shown (empty for an Excel). */
  private readonly readFiles = signal<File[]>([]);
  /** The backend's kept reading of those pictures (from the preview). */
  private readingId: string | undefined;
  protected readonly readingPictures = computed(() => this.readFiles().length > 0);
  /** What is being read / shown: the Excel's name, or the pictures. */
  protected readonly fileName = computed(() => {
    const pics = this.readFiles();
    if (pics.length > 1) return `${pics.length} Bilder`;
    return pics[0]?.name ?? this.file()?.name ?? '';
  });
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly preview = signal<ImportPreview | null>(null);
  protected readonly dragging = signal(false);
  /** The PDL's answer to "Monat fehlt" ("2026-12"), while typing. */
  protected readonly month = signal('');
  /** The month the shown preview was read with; sent again with the import. */
  private previewMonth: string | undefined;
  /** The layout the PDL showed for the shown preview (undefined = the app read it itself); sent again with the import. */
  private previewLayout: Layout | undefined;

  /** "Aufbau der Datei": the PDL's form, shown when the app asks for it or the PDL opens it. */
  protected readonly layoutDraft = signal<LayoutDraft | null>(null);
  protected readonly layoutOpen = signal(false);
  private readonly layoutTried = signal(false);
  private readonly layoutFromServer = signal<Record<string, string>>({});
  protected readonly layoutErrors = computed(() => {
    const d = this.layoutDraft();
    return { ...(this.layoutTried() && d ? validateLayout(d) : {}), ...this.layoutFromServer() };
  });
  protected readonly layoutMissing = computed(() =>
    (this.preview()?.questions ?? []).some((q) => q.type === 'LAYOUT_MISSING'),
  );
  protected readonly showLayout = computed(
    () =>
      !!this.preview()?.sheet &&
      !!this.layoutDraft() &&
      (this.layoutMissing() || this.layoutOpen()),
  );
  /** Only the newest upload may show its answer (the PDL may pick another file while one is read). */
  private upload = 0;

  protected readonly drafts = signal<Drafts>({});
  /** Checks are shown only after the first "Importieren", not while the PDL is still working. */
  protected readonly tried = signal(false);
  private readonly fromServer = signal<AnswerErrors>({});
  protected readonly importing = signal(false);
  protected readonly importError = signal('');
  /** 409: file or data changed since the preview. */
  protected readonly conflict = signal(false);
  protected readonly result = signal<ImportResult | null>(null);

  /**
   * Multi-file import: the files (sorted oldest month first) and where we are. 'order' = list before the
   * start, 'run' = one file after the other with the normal preview/answers/import, 'summary' = the end.
   * Empty queue = single-file import as before.
   */
  protected readonly queue = signal<QueueItem[]>([]);
  protected readonly phase = signal<'order' | 'run' | 'summary'>('order');
  /** key of the file being imported in the run */
  private readonly current = signal<number | null>(null);
  protected readonly inQueue = computed(() => this.queue().length > 0);
  /** "Datei 2 von 3: November 2026" while running. */
  protected readonly progressLabel = computed(() => {
    const run = this.queue().filter((i) => importable([i]).length > 0);
    const index = run.findIndex((i) => i.key === this.current());
    if (index < 0) return '';
    return `Datei ${index + 1} von ${run.length}: ${itemMonthLabel(run[index])}`;
  });
  private nextKey = 0;

  /** Stations for "Stammstation"; loaded only once there is a preview. */
  private readonly buildings = httpResource<Building[]>(() =>
    this.preview() ? `${this.settings.apiUrl}/buildings` : undefined,
  );

  /** The legend valid on the 1st of the month, for "Vorhandenen Code verwenden"; only when asked. */
  private readonly codes = httpResource<ShiftCode[]>(() => {
    const p = this.preview();
    const asked = p?.questions.some(
      (q) => q.type === 'UNKNOWN_CODE' || q.type === 'UNKNOWN_COLOUR',
    );
    return p?.month && asked
      ? { url: `${this.settings.apiUrl}/shift-codes`, params: { date: `${p.month}-01` } }
      : undefined;
  });
  protected readonly codeOptions = computed<CodeOption[]>(() =>
    orderCodes(this.codes.hasValue() ? this.codes.value().filter((c) => c.active) : []).map(
      (c) => ({
        code: c.code,
        label: `${c.code} – ${c.label}`,
      }),
    ),
  );

  protected readonly monthTitle = computed(() => {
    const m = this.preview()?.month;
    return m ? monthLabel(m) : null;
  });
  protected readonly errors = computed(() =>
    (this.preview()?.problems ?? []).filter((p) => p.level === 'ERROR'),
  );
  protected readonly warnings = computed(() =>
    (this.preview()?.problems ?? []).filter((p) => p.level !== 'ERROR'),
  );
  /** Groups of the questions that are shown (contract questions of skipped people are hidden). */
  protected readonly groups = computed(() =>
    groupQuestions(this.preview()?.questions ?? [])
      .map((g) => ({ ...g, questions: g.questions.filter((q) => !isHidden(q, this.drafts())) }))
      .filter((g) => g.questions.length > 0),
  );
  protected readonly monthMissing = computed(() =>
    (this.preview()?.questions ?? []).some((q) => q.type === 'MONTH_MISSING'),
  );
  protected readonly counts = computed(() => {
    const people = this.preview()?.people ?? [];
    const n = (m: PersonPreview['match']) => people.filter((p) => p.match === m).length;
    return { all: people.length, known: n('KNOWN'), similar: n('SIMILAR'), new: n('NEW') };
  });
  private readonly people = computed(
    () => new Map((this.preview()?.people ?? []).map((p) => [p.row, p])),
  );
  protected readonly stations = computed(() =>
    stationOptions(this.buildings.value() ?? [], this.preview()?.questions ?? [], this.drafts()),
  );
  private readonly check = computed(() => {
    const p = this.preview();
    return p ? validateAnswers(p, this.drafts(), this.stations()) : {};
  });
  /** What is shown next to the inputs: own checks after the first try, plus the backend's 400 fields. */
  protected readonly shownErrors = computed<AnswerErrors>(() => ({
    ...(this.tried() ? this.check() : {}),
    ...this.fromServer(),
  }));
  /** Questions to answer here (not the month, not hidden ones) and how many have an answer. */
  protected readonly progress = computed(() => {
    const qs = this.groups()
      .flatMap((g) => g.questions)
      .filter((q) => !OWN_INPUT.includes(q.type));
    return { done: qs.filter((q) => this.drafts()[q.id]?.action).length, all: qs.length };
  });
  protected readonly openNewPeople = computed(
    () =>
      (this.preview()?.questions ?? []).filter(
        (q) => q.type === 'NEW_PERSON' && !this.drafts()[q.id]?.action,
      ).length,
  );
  protected readonly canSend = computed(
    () =>
      !!this.preview()?.canImport &&
      !this.monthMissing() &&
      !this.layoutMissing() &&
      !this.importing() &&
      !this.busy(),
  );

  /** Names for the rule check of the result: created people, people of the file and the app, stations. */
  protected readonly names = computed<Names>(() => {
    const people = new Map<string, string>();
    for (const p of this.preview()?.people ?? [])
      if (p.employeeId) people.set(p.employeeId, p.name);
    for (const q of this.preview()?.questions ?? []) {
      for (const c of q.candidates ?? []) people.set(c.employeeId, c.name);
    }
    const r = this.result();
    for (const e of r?.created.employees ?? []) people.set(e.id, e.name);
    const stations = new Map<string, string>();
    for (const b of this.buildings.value() ?? []) stations.set(b.id, `${b.name} (${b.code})`);
    for (const s of r?.created.stations ?? []) stations.set(s.id, `${s.name} (${s.code})`);
    return { people, stations };
  });

  protected personOf(q: ImportQuestion): PersonPreview | undefined {
    return q.row === null ? undefined : this.people().get(q.row);
  }

  protected onDraft(q: ImportQuestion, draft: AnswerDraft): void {
    this.drafts.update((d) => ({ ...d, [q.id]: draft }));
    // a backend message for this question no longer fits once the PDL changes the answer
    this.fromServer.update((e) =>
      Object.fromEntries(
        Object.entries(e).filter(([k]) => k !== q.id && !k.startsWith(q.id + '.')),
      ),
    );
  }

  protected readonly conflictGroup = CONFLICT_GROUP;
  protected readonly conflictsByPerson = conflictsByPerson;

  /**
   * "Alle App-Einträge behalten" / "Alle aus der Datei übernehmen": the same answer for every shown
   * conflict of one person; single days can be changed afterwards.
   */
  protected setAll(questions: ImportQuestion[], action: Action): void {
    for (const q of questions) this.onDraft(q, { ...this.drafts()[q.id], action });
  }

  /** The person's conflicts all have this answer (the button shows as chosen). */
  protected allAre(questions: ImportQuestion[], action: Action): boolean {
    return questions.every((q) => this.drafts()[q.id]?.action === action);
  }

  /** "Alle neuen Personen anlegen": only those without an answer; group and station stay "später". */
  protected createAllNew(): void {
    const qs = (this.preview()?.questions ?? []).filter((q) => q.type === 'NEW_PERSON');
    this.drafts.update((d) => {
      const next = { ...d };
      for (const q of qs) if (!next[q.id].action) next[q.id] = { ...next[q.id], action: 'CREATE' };
      return next;
    });
  }

  protected async startImport(): Promise<void> {
    const p = this.preview();
    const file = this.file();
    if (!p || !file || !this.canSend()) return;
    this.tried.set(true);
    this.importError.set('');
    this.conflict.set(false);
    const open = Object.keys(this.check()).length;
    if (open > 0) {
      this.importError.set(
        open === 1
          ? 'Bitte die markierte Antwort prüfen.'
          : `Bitte die ${open} markierten Antworten prüfen.`,
      );
      return;
    }
    this.importing.set(true);
    try {
      const result = this.readingId
        ? await this.api.importReading(
            this.readingId,
            this.previewMonth,
            toAnswers(p, this.drafts()),
          )
        : await this.api.importPlan(
            file,
            this.previewMonth,
            toAnswers(p, this.drafts()),
            this.previewLayout,
          );
      this.result.set(result);
      this.updateItem(this.current(), { status: 'done', result });
    } catch (error) {
      if (error instanceof HttpErrorResponse && error.status === 409) {
        this.conflict.set(true);
        this.importError.set(uploadErrorMessage(error));
      } else {
        const fields = fieldErrors(error);
        this.fromServer.set(serverErrors(fields));
        this.importError.set(
          fields.length > 0 ? 'Bitte die markierten Antworten prüfen.' : uploadErrorMessage(error),
        );
      }
    } finally {
      this.importing.set(false);
    }
  }

  /** Server messages on the legend suggestions, per code. */
  protected readonly codeErrors = signal<Record<string, string>>({});

  /**
   * The PDL approved or rejected one legend suggestion: the backend saves an approved code and answers the
   * preview again from the kept reading (no new AI reading); answers to the remaining questions are kept.
   */
  protected async decideCode(decision: CodeDecision): Promise<void> {
    if (!this.readingId) return;
    const id = ++this.upload;
    this.busy.set(true);
    this.codeErrors.set({});
    this.error.set('');
    try {
      const preview = await this.api.decideCodes(this.readingId, this.previewMonth, [decision]);
      if (id !== this.upload) return;
      this.readingId = preview.readingId ?? this.readingId;
      this.drafts.update((old) => draftsFor(preview.questions, old));
      this.clearImport();
      this.preview.set(preview);
    } catch (error) {
      if (id !== this.upload) return;
      const fields = fieldErrors(error);
      const onCode = fields.filter((f) => f.field.startsWith('decisions['));
      if (onCode.length > 0) {
        this.codeErrors.set({ [decision.code]: onCode.map((f) => f.message).join(' ') });
      } else if (error instanceof HttpErrorResponse && error.status === 409) {
        this.codeErrors.set({
          [decision.code]: 'Diesen Code gibt es inzwischen schon. Bitte die Vorschau neu laden.',
        });
      } else {
        this.error.set(fields.length > 0 ? fields.map((f) => f.message).join(' ') : uploadErrorMessage(error));
      }
    } finally {
      if (id === this.upload) this.busy.set(false);
    }
  }

  /** After a 409: read the same file again; answers to the same questions are kept. */
  protected reloadPreview(): void {
    const file = this.file();
    if (file) this.read(file, this.previewMonth, this.previewLayout);
  }

  /** "Aufbau anpassen": the layout the app used (or found) as a start. */
  protected openLayout(): void {
    const p = this.preview();
    if (!p?.sheet) return;
    this.layoutDraft.set(draftFrom(p.layout ?? null, p.sheet.name));
    this.layoutTried.set(false);
    this.layoutFromServer.set({});
    this.layoutOpen.set(true);
  }

  protected onLayoutDraft(draft: LayoutDraft): void {
    this.layoutDraft.set(draft);
    this.layoutFromServer.set({});
  }

  /** Read the same file again with the layout the PDL showed. */
  protected applyLayout(): void {
    const file = this.file();
    const draft = this.layoutDraft();
    if (!file || !draft) return;
    this.layoutTried.set(true);
    if (Object.keys(validateLayout(draft)).length > 0) return;
    this.read(file, this.previewMonth, toLayout(draft));
  }

  /** Show another sheet of the file (the layout form keeps what the PDL typed, now for that sheet). */
  protected showSheet(name: string): void {
    const file = this.file();
    if (!file) return;
    this.layoutDraft.update((d) => (d ? { ...d, sheet: name } : d));
    this.read(file, this.previewMonth, undefined, name);
  }

  protected onPick(event: Event): void {
    const input = event.target as HTMLInputElement;
    const files = [...(input.files ?? [])];
    input.value = ''; // the same file may be picked again after a change in Excel
    this.pickFiles(files);
  }

  protected onDrop(event: DragEvent): void {
    event.preventDefault();
    this.dragging.set(false);
    this.pickFiles([...(event.dataTransfer?.files ?? [])]);
  }

  protected onDragOver(event: DragEvent): void {
    event.preventDefault();
    this.dragging.set(true);
  }

  protected onMonth(event: Event): void {
    this.month.set((event.target as HTMLInputElement).value);
  }

  /** Same file again, with the month the PDL chose. */
  protected sendMonth(): void {
    const file = this.file();
    if (file && this.month()) this.read(file, this.month(), this.previewLayout);
  }

  /** Photos / PDF go to the pictures of one plan; Excel: one file = as before, several = the queue. */
  private pickFiles(files: File[]): void {
    const pics = files.filter(isPlanPicture);
    if (pics.length > 0 && pics.length < files.length) {
      this.error.set('Bitte Excel-Dateien und Fotos / PDF getrennt hochladen.');
      return;
    }
    if (pics.length > 0) {
      void this.addPictures(pics);
      return;
    }
    if (files.length === 1) this.start(files[0]);
    else if (files.length > 1) this.startQueue(files);
  }

  /** Adds photos (made smaller first) or PDF to the pictures of the plan. */
  private async addPictures(files: File[]): Promise<void> {
    this.error.set('');
    const added = await Promise.all(files.map(shrinkPhoto));
    this.pictures.update((p) => [...p, ...added]);
  }

  protected onCamera(event: Event): void {
    const input = event.target as HTMLInputElement;
    const files = [...(input.files ?? [])];
    input.value = '';
    if (files.length > 0) void this.addPictures(files);
  }

  protected removePicture(index: number): void {
    this.pictures.update((p) => p.filter((_, i) => i !== index));
  }

  /** "Plan lesen": all collected pictures together as one plan. */
  protected readPictures(): void {
    const pics = this.pictures();
    if (pics.length === 0) return;
    this.reset();
    this.readFiles.set(pics);
    this.file.set(pics[0]);
    this.read(pics[0]);
  }

  private async startQueue(files: File[]): Promise<void> {
    this.reset();
    const wrong = files.filter((f) => !isExcel(f));
    const items = files.filter((f) => !wrong.includes(f)).map((f) => newItem(this.nextKey++, f));
    if (wrong.length) {
      this.error.set(
        `Nicht übernommen (keine Excel-Datei): ${wrong.map((f) => f.name).join(', ')}`,
      );
    }
    if (items.length === 0) return;
    this.queue.set(items);
    this.phase.set('order');
    const id = this.upload;
    // first read only to learn each month; one after the other so the server is not flooded
    for (const item of items) {
      let next: QueueItem;
      try {
        next = afterFirstRead(item, await this.api.preview(item.file));
      } catch (error) {
        next = { ...item, reading: false, problem: uploadErrorMessage(error) };
      }
      if (id !== this.upload) return; // the PDL started over
      this.queue.update((q) => sortByMonth(q.map((i) => (i.key === item.key ? next : i))));
    }
  }

  protected onQueueMonth(change: { key: number; month: string }): void {
    this.queue.update((q) =>
      sortByMonth(q.map((i) => (i.key === change.key ? { ...i, chosenMonth: change.month } : i))),
    );
  }

  protected onQueueRemove(key: number): void {
    this.queue.update((q) => q.filter((i) => i.key !== key));
    if (this.queue().length === 0) this.reset();
  }

  protected startRun(): void {
    this.phase.set('run');
    this.runNext();
  }

  /** The next waiting file, read fresh now (after the earlier imports), or the summary at the end. */
  protected runNext(): void {
    const next = importable(this.queue()).find((i) => i.status === 'waiting');
    this.clearFile();
    if (!next) {
      this.current.set(null);
      this.phase.set('summary');
      return;
    }
    this.current.set(next.key);
    this.file.set(next.file);
    this.read(next.file, monthParam(next));
  }

  protected skipFile(): void {
    this.updateItem(this.current(), { status: 'skipped' });
    this.runNext();
  }

  /** Stops the run; files already imported stay imported. */
  protected cancelRun(): void {
    this.queue.update((q) =>
      q.map((i) => (i.status === 'waiting' ? { ...i, status: 'cancelled' } : i)),
    );
    this.current.set(null);
    this.clearFile();
    this.phase.set('summary');
  }

  /** "Weitere Datei importieren" of the result: the next file in a queue, else start over. */
  protected afterResult(): void {
    if (this.inQueue()) this.runNext();
    else this.reset();
  }

  private updateItem(key: number | null, change: Partial<QueueItem>): void {
    if (key === null) return;
    this.queue.update((q) => q.map((i) => (i.key === key ? { ...i, ...change } : i)));
  }

  protected reset(): void {
    this.queue.set([]);
    this.current.set(null);
    this.phase.set('order');
    this.clearFile();
  }

  /** Forgets the current file (preview, answers, result), not the queue. */
  private clearFile(): void {
    this.upload++;
    this.file.set(null);
    this.pictures.set([]);
    this.readFiles.set([]);
    this.readingId = undefined;
    this.preview.set(null);
    this.error.set('');
    this.month.set('');
    this.busy.set(false);
    this.drafts.set({});
    this.clearImport();
    this.result.set(null);
    this.previewLayout = undefined;
    this.layoutDraft.set(null);
    this.layoutOpen.set(false);
    this.layoutTried.set(false);
    this.layoutFromServer.set({});
    this.codeErrors.set({});
  }

  /**
   * The layout form after a new preview: asked by the app -> open, with the app's layout as a start the first
   * time (the PDL's typing is kept while the file still cannot be read); read fine with the PDL's layout -> closed.
   */
  private afterLayout(preview: ImportPreview, sentLayout: boolean): void {
    const asked = preview.questions.some((q) => q.type === 'LAYOUT_MISSING');
    if (asked && preview.sheet && !this.layoutDraft()) {
      this.layoutDraft.set(draftFrom(preview.layout ?? null, preview.sheet.name));
    }
    if (!asked && sentLayout) this.layoutOpen.set(false);
    if (asked) this.layoutTried.set(sentLayout);
  }

  private clearImport(): void {
    this.tried.set(false);
    this.fromServer.set({});
    this.importError.set('');
    this.conflict.set(false);
  }

  private start(file: File): void {
    this.reset();
    this.file.set(file);
    if (!isExcel(file)) {
      this.error.set('Bitte eine Excel-Datei (.xlsx oder .xls), PDF oder Fotos wählen.');
      return;
    }
    this.read(file);
  }

  /**
   * Preview of the file. layout = the PDL's layout (sent again with the import); sheet = only show another
   * sheet (without layout). A 400 about the layout goes to the layout form, the old preview stays.
   */
  private async read(file: File, month?: string, layout?: Layout, sheet?: string): Promise<void> {
    const id = ++this.upload;
    this.busy.set(true);
    this.error.set('');
    this.layoutFromServer.set({});
    try {
      const pics = this.readFiles();
      const preview =
        pics.length === 0
          ? await this.api.preview(file, month, layout, sheet)
          : this.readingId
            ? await this.api.previewReading(this.readingId, month)
            : await this.api.previewPictures(pics, month);
      if (id !== this.upload) return;
      this.readingId = preview.readingId ?? undefined;
      this.previewMonth = month;
      this.previewLayout = layout;
      this.drafts.update((old) => draftsFor(preview.questions, old));
      this.clearImport();
      this.afterLayout(preview, !!layout);
      this.preview.set(preview);
    } catch (error) {
      if (id !== this.upload) return;
      const fields = fieldErrors(error).filter(
        (f) => f.field === 'sheet' || f.field.startsWith('layout'),
      );
      if (fields.length > 0) {
        this.layoutFromServer.set(Object.fromEntries(fields.map((f) => [f.field, f.message])));
      } else {
        this.error.set(uploadErrorMessage(error));
      }
    } finally {
      if (id === this.upload) this.busy.set(false);
    }
  }
}

/** Excel files the backend reads: .xlsx and the older .xls (Excel 97-2003). */
function isExcel(file: File): boolean {
  return /\.xlsx?$/i.test(file.name);
}
