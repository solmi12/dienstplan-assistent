import { Component, ElementRef, OnInit, afterNextRender, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, FormControl, ReactiveFormsModule } from '@angular/forms';
import { map } from 'rxjs';
import { Employee } from '../employees/employee';
import { fieldErrors } from '../employees/employee-api';
import { Icon } from '../shared/icon';
import { errorMessage } from '../shiftcodes/shift-code-api';
import { germanDate } from './rule-setting-form-model';
import { STAFFING_SHIFTS } from './staffing';
import { RuleTemplate, TemplateRule, WEEKDAYS, Weekday } from './template-rule';
import { TemplateRuleApi } from './template-rule-api';
import { FormErrors, TemplateRuleFormValue, formValueFrom, mapServerErrors, toRequest, validateForm } from './template-rule-form-model';

/**
 * Side panel for one of the PDL's own rules. `rule` = null adds a new one: pick a template, then only
 * its fields show, pre-filled with the template's suggestion where there is one. An existing rule:
 * change from a date on (new version) or end it on a last day.
 */
@Component({
  selector: 'app-template-rule-form',
  imports: [ReactiveFormsModule, Icon],
  templateUrl: './template-rule-form.html',
  styleUrl: '../shared/drawer-form.scss',
})
export class TemplateRuleForm implements OnInit {
  readonly templates = input.required<RuleTemplate[]>();
  readonly rule = input<TemplateRule | null>(null);
  /** People to pick from for "Gilt für" (active ones). */
  readonly employees = input<Employee[]>([]);
  /** The day the page shows: suggested "Gültig ab" and "Letzter Tag". */
  readonly from = input.required<string>();
  readonly saved = output<string>();
  readonly closed = output<void>();

  private readonly api = inject(TemplateRuleApi);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  protected readonly weekdays = WEEKDAYS;
  protected readonly shifts = STAFFING_SHIFTS;
  protected readonly weights = [1, 2, 3, 4, 5];
  // A list value needs its own FormControl: FormBuilder would read an array as [value, validators].
  protected readonly form = inject(FormBuilder).nonNullable.group({
    ...formValueFrom(undefined, null, ''),
    weekdays: new FormControl<Weekday[]>([], { nonNullable: true }),
  });
  protected readonly errors = signal<FormErrors>({});
  protected readonly serverError = signal('');
  protected readonly busy = signal(false);
  /** "Regel beenden" is open: asks for the last day. */
  protected readonly ending = signal(false);
  protected readonly lastDay = signal('');
  protected readonly lastDayError = signal('');

  private readonly value = toSignal(this.form.valueChanges.pipe(map(() => this.current())), {
    initialValue: this.current(),
  });
  protected readonly template = computed(() => this.templates().find((t) => t.template === this.value().template));
  protected readonly soft = computed(() => this.value().strength === 'SOFT');
  /** People for "Gilt für": the active ones, plus the rule's person even if inactive now. */
  protected readonly people = computed(() =>
    this.employees().filter((e) => e.active || e.id === this.rule()?.employeeId),
  );

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
    // New rule: picking another template fills its suggestion; who and from when stay.
    this.form.controls.template.valueChanges.pipe(takeUntilDestroyed()).subscribe((key) => {
      if (this.rule()) return;
      const t = this.templates().find((x) => x.template === key);
      const keep = { employee: this.form.controls.employee.value, validFrom: this.form.controls.validFrom.value };
      this.form.setValue({ ...formValueFrom(t, null, this.from()), ...keep, template: key }, { emitEvent: false });
      this.form.updateValueAndValidity(); // refresh the derived signals once
      this.errors.set({});
    });
  }

  ngOnInit(): void {
    const r = this.rule();
    const t = r ? this.templates().find((x) => x.template === r.template) : undefined;
    this.form.setValue(formValueFrom(t, r, this.from()));
    this.lastDay.set(this.from());
  }

  protected isWeekday(d: Weekday): boolean {
    return this.value().weekdays.includes(d);
  }

  protected toggleWeekday(d: Weekday, event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    const c = this.form.controls.weekdays;
    c.setValue(checked ? [...c.value, d] : c.value.filter((x) => x !== d));
  }

  protected async save(): Promise<void> {
    if (this.ending()) return this.end();
    const v = this.current();
    const t = this.template();
    const errors = validateForm(v, t, this.rule());
    this.errors.set(errors);
    this.serverError.set('');
    if (Object.keys(errors).length > 0 || !t) return;
    const r = this.rule();
    await this.run(
      () => (r ? this.api.change(r.id, toRequest(v, t)) : this.api.create(toRequest(v, t))),
      `„${t.label}“ gespeichert`,
    );
  }

  protected setLastDay(event: Event): void {
    this.lastDay.set((event.target as HTMLInputElement).value);
  }

  /** Ends the rule: it applies until the last day, then no more. */
  protected async end(): Promise<void> {
    const r = this.rule();
    if (!r) return;
    const day = this.lastDay();
    this.lastDayError.set(
      !day ? 'Letzter Tag fehlt' : day < r.validFrom ? `Nicht vor dem Beginn (${germanDate(r.validFrom)})` : '',
    );
    if (this.lastDayError()) return;
    await this.run(() => this.api.end(r.id, day), `„${r.label}“ endet am ${germanDate(day)}`);
  }

  protected close(): void {
    this.dialog().nativeElement.close(); // fires (close) -> closed.emit()
  }

  protected errorOf(field: keyof TemplateRuleFormValue): string {
    return this.errors()[field] ?? '';
  }

  private current(): TemplateRuleFormValue {
    return this.form.getRawValue() as TemplateRuleFormValue;
  }

  private async run(action: () => Promise<unknown>, message: string): Promise<void> {
    this.busy.set(true);
    this.serverError.set('');
    try {
      await action();
      this.saved.emit(message);
      this.close();
    } catch (error) {
      const fields = mapServerErrors(fieldErrors(error));
      this.errors.set(fields);
      this.serverError.set(Object.keys(fields).length > 0 ? 'Bitte die markierten Felder prüfen.' : errorMessage(error));
    } finally {
      this.busy.set(false);
    }
  }
}
