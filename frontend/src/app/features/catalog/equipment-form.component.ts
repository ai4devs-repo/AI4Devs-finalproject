import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  OnInit,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';

import { ApiError } from '../../core/errors/api-error';
import { focusFirstInvalid } from '../../shared/ui/a11y/focus-first-invalid';
import { AlertComponent } from '../../shared/ui/alert/alert.component';
import { IconComponent } from '../../shared/ui/icon/icon.component';
import { EquipmentApiService } from './equipment-api.service';
import {
  CategoryResponse,
  EQUIPMENT_STATUS_LABELS,
  EquipmentRequest,
  EquipmentResponse,
  EquipmentStatus,
} from './models/equipment.models';

type FieldName = 'inventoryCode' | 'name' | 'description' | 'categoryId' | 'totalUnits' | 'status';

const REQUIRED_MESSAGES: Record<FieldName, string> = {
  inventoryCode: 'Ingresa el código de inventario',
  name: 'Ingresa el nombre del equipo',
  description: '',
  categoryId: 'Selecciona una categoría',
  totalUnits: 'Ingresa las unidades',
  status: 'Selecciona el estado',
};

@Component({
  selector: 'app-equipment-form',
  imports: [AlertComponent, IconComponent, ReactiveFormsModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './equipment-form.component.scss',
  template: `
    <form
      class="card stack"
      [formGroup]="form"
      (ngSubmit)="submit()"
      novalidate
      aria-labelledby="equipment-form-title"
      data-testid="equipment-form"
    >
      <h2 id="equipment-form-title" data-testid="equipment-form-title">
        {{ equipment() ? 'Editar equipo' : 'Nuevo equipo' }}
      </h2>

      @if (formError(); as message) {
        <app-alert tone="error" role="alert" data-testid="equipment-form-error">{{
          message
        }}</app-alert>
      }

      <div class="form-grid">
        <div class="field">
          <label for="equipment-inventoryCode">Código de inventario</label>
          <input
            id="equipment-inventoryCode"
            type="text"
            formControlName="inventoryCode"
            maxlength="30"
            data-testid="equipment-inventoryCode"
            [attr.aria-invalid]="errorFor('inventoryCode') ? 'true' : null"
            [attr.aria-describedby]="
              errorFor('inventoryCode') ? 'equipment-inventoryCode-error' : null
            "
          />
          @if (errorFor('inventoryCode'); as message) {
            <p
              id="equipment-inventoryCode-error"
              class="field-error"
              role="alert"
              data-testid="equipment-inventoryCode-error"
            >
              <app-icon name="alert-circle" size="sm" />
              <span>{{ message }}</span>
            </p>
          }
        </div>

        <div class="field">
          <label for="equipment-name">Nombre</label>
          <input
            id="equipment-name"
            type="text"
            formControlName="name"
            maxlength="120"
            data-testid="equipment-name"
            [attr.aria-invalid]="errorFor('name') ? 'true' : null"
            [attr.aria-describedby]="errorFor('name') ? 'equipment-name-error' : null"
          />
          @if (errorFor('name'); as message) {
            <p
              id="equipment-name-error"
              class="field-error"
              role="alert"
              data-testid="equipment-name-error"
            >
              <app-icon name="alert-circle" size="sm" />
              <span>{{ message }}</span>
            </p>
          }
        </div>

        <div class="field field-wide">
          <label for="equipment-description">Descripción (opcional)</label>
          <textarea
            id="equipment-description"
            formControlName="description"
            maxlength="500"
            rows="3"
            data-testid="equipment-description"
            [attr.aria-invalid]="errorFor('description') ? 'true' : null"
            [attr.aria-describedby]="errorFor('description') ? 'equipment-description-error' : null"
          ></textarea>
          @if (errorFor('description'); as message) {
            <p
              id="equipment-description-error"
              class="field-error"
              role="alert"
              data-testid="equipment-description-error"
            >
              <app-icon name="alert-circle" size="sm" />
              <span>{{ message }}</span>
            </p>
          }
        </div>

        <div class="field">
          <label for="equipment-categoryId">Categoría</label>
          <select
            id="equipment-categoryId"
            formControlName="categoryId"
            data-testid="equipment-categoryId"
            [attr.aria-invalid]="errorFor('categoryId') ? 'true' : null"
            [attr.aria-describedby]="errorFor('categoryId') ? 'equipment-categoryId-error' : null"
          >
            <option [ngValue]="null">Selecciona una categoría</option>
            @for (category of categories(); track category.id) {
              <option [ngValue]="category.id">{{ category.name }}</option>
            }
          </select>
          @if (errorFor('categoryId'); as message) {
            <p
              id="equipment-categoryId-error"
              class="field-error"
              role="alert"
              data-testid="equipment-categoryId-error"
            >
              <app-icon name="alert-circle" size="sm" />
              <span>{{ message }}</span>
            </p>
          }
        </div>

        <div class="field">
          <label for="equipment-totalUnits">Unidades totales</label>
          <input
            id="equipment-totalUnits"
            type="number"
            min="1"
            step="1"
            formControlName="totalUnits"
            data-testid="equipment-totalUnits"
            [attr.aria-invalid]="errorFor('totalUnits') ? 'true' : null"
            [attr.aria-describedby]="errorFor('totalUnits') ? 'equipment-totalUnits-error' : null"
          />
          @if (errorFor('totalUnits'); as message) {
            <p
              id="equipment-totalUnits-error"
              class="field-error"
              role="alert"
              data-testid="equipment-totalUnits-error"
            >
              <app-icon name="alert-circle" size="sm" />
              <span>{{ message }}</span>
            </p>
          }
        </div>

        <div class="field">
          <label for="equipment-status">Estado</label>
          <select
            id="equipment-status"
            formControlName="status"
            data-testid="equipment-status"
            [attr.aria-invalid]="errorFor('status') ? 'true' : null"
            [attr.aria-describedby]="errorFor('status') ? 'equipment-status-error' : null"
          >
            @for (option of statusOptions; track option.value) {
              <option [value]="option.value">{{ option.label }}</option>
            }
          </select>
          @if (errorFor('status'); as message) {
            <p
              id="equipment-status-error"
              class="field-error"
              role="alert"
              data-testid="equipment-status-error"
            >
              <app-icon name="alert-circle" size="sm" />
              <span>{{ message }}</span>
            </p>
          }
        </div>
      </div>

      <div class="cluster">
        <button type="submit" [disabled]="saving()" data-testid="equipment-submit">
          {{ saving() ? 'Guardando...' : 'Guardar' }}
        </button>
        <button type="button" (click)="cancelled.emit()" data-testid="equipment-cancel">
          Cancelar
        </button>
      </div>
    </form>
  `,
})
export class EquipmentFormComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly api = inject(EquipmentApiService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly equipment = input<EquipmentResponse | null>(null);
  readonly categories = input<CategoryResponse[]>([]);

  readonly saved = output<EquipmentResponse>();
  readonly cancelled = output<void>();
  /** El registro cambió en otro lugar (409 CONCURRENT_MODIFICATION); recibe el mensaje del backend. */
  readonly conflict = output<string>();

  readonly saving = signal(false);
  readonly formError = signal<string | null>(null);
  private readonly serverErrors = signal<Partial<Record<FieldName, string>>>({});

  readonly statusOptions = (Object.keys(EQUIPMENT_STATUS_LABELS) as EquipmentStatus[]).map(
    (value) => ({ value, label: EQUIPMENT_STATUS_LABELS[value] }),
  );

  readonly form = this.fb.group({
    inventoryCode: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(30)]),
    name: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(120)]),
    description: this.fb.nonNullable.control('', [Validators.maxLength(500)]),
    categoryId: this.fb.control<number | null>(null, [Validators.required]),
    totalUnits: this.fb.control<number | null>(1, [
      Validators.required,
      Validators.min(1),
      Validators.pattern(/^\d+$/),
    ]),
    status: this.fb.nonNullable.control<EquipmentStatus>('DISPONIBLE', [Validators.required]),
  });

  constructor() {
    this.form.valueChanges.subscribe(() => {
      if (Object.keys(this.serverErrors()).length > 0) {
        this.serverErrors.set({});
      }
    });
  }

  ngOnInit(): void {
    const current = this.equipment();
    if (current) {
      this.form.reset({
        inventoryCode: current.inventoryCode,
        name: current.name,
        description: current.description ?? '',
        categoryId: current.categoryId,
        totalUnits: current.totalUnits,
        status: current.status,
      });
    }
  }

  errorFor(name: FieldName): string | null {
    const server = this.serverErrors()[name];
    if (server) {
      return server;
    }
    const control = this.form.controls[name];
    if (!control.invalid || !(control.touched || control.dirty)) {
      return null;
    }
    const errors = control.errors ?? {};
    if (errors['required']) {
      return REQUIRED_MESSAGES[name];
    }
    if (errors['min'] || errors['pattern']) {
      return 'Las unidades deben ser al menos 1';
    }
    if (errors['maxlength']) {
      return 'El valor supera la longitud máxima permitida';
    }
    return null;
  }

  submit(): void {
    this.formError.set(null);
    this.serverErrors.set({});
    const raw = this.form.getRawValue();
    const blank = raw.inventoryCode.trim() === '' || raw.name.trim() === '';
    if (this.form.invalid || blank || raw.categoryId === null || raw.totalUnits === null) {
      this.form.markAllAsTouched();
      if (raw.inventoryCode.trim() === '') {
        this.serverErrors.update((e) => ({ ...e, inventoryCode: REQUIRED_MESSAGES.inventoryCode }));
      }
      if (raw.name.trim() === '') {
        this.serverErrors.update((e) => ({ ...e, name: REQUIRED_MESSAGES.name }));
      }
      focusFirstInvalid(this.host.nativeElement, this.injector);
      return;
    }
    if (this.saving()) {
      return;
    }
    const current = this.equipment();
    const request: EquipmentRequest = {
      inventoryCode: raw.inventoryCode.trim(),
      name: raw.name.trim(),
      description: raw.description.trim() === '' ? null : raw.description.trim(),
      categoryId: raw.categoryId,
      totalUnits: raw.totalUnits,
      status: raw.status,
      ...(current ? { version: current.version } : {}),
    };
    this.saving.set(true);
    const call = current ? this.api.update(current.id, request) : this.api.create(request);
    call.subscribe({
      next: (response) => {
        this.saving.set(false);
        this.saved.emit(response);
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.handleError(error);
      },
    });
  }

  private handleError(error: unknown): void {
    if (!(error instanceof ApiError)) {
      this.formError.set('No se pudo guardar el equipo. Inténtalo de nuevo');
      return;
    }
    if (error.code === 'CONCURRENT_MODIFICATION') {
      this.conflict.emit(error.message);
      return;
    }
    if (error.code === 'INVENTORY_CODE_EXISTS') {
      this.serverErrors.set({ inventoryCode: error.message });
      return;
    }
    if (error.code === 'COMMITTED_UNITS') {
      this.serverErrors.set({ totalUnits: error.message });
      return;
    }
    const mapped: Partial<Record<FieldName, string>> = {};
    for (const fieldError of error.fieldErrors) {
      if (fieldError.field in this.form.controls) {
        mapped[fieldError.field as FieldName] ??= fieldError.message;
      }
    }
    if (Object.keys(mapped).length > 0) {
      this.serverErrors.set(mapped);
      return;
    }
    this.formError.set(error.message);
  }
}
