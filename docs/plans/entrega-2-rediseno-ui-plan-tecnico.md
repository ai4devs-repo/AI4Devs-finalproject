# Rediseño visual de PrestaLab · Plan técnico

Complementa `docs/plans/entrega-2-rediseno-ui-historias.md` (HU-UI-01 a HU-UI-13). Lo ejecuta `frontend-developer` por lotes. No cambia lógica, servicios, API, rutas, guards, modelos ni validaciones. No añade dependencias al frontend. No usa `!important` ni `::ng-deep`.

## 0. Revisión de las historias frente al código

Se confirma: no hay librería de UI, `styles.scss` está vacío, solo `layout.component.scss` tiene colores sueltos, hay tres paginadores idénticos, los avisos usan `role="status"` o `role="alert"` y no hay iconos.

Hallazgos que condicionan el diseño:

| # | Hallazgo (verificado) | Consecuencia |
|---|---|---|
| R-1 | Las pruebas comparan el **texto exacto** de los elementos con `data-testid`: `toHaveText` en E2E y `textContent.trim()` en Vitest. Afecta a errores, estados, disponibilidad, `*-page-info`, avisos, `loan-dates-<id>` y `loan-item-*`. `user-name` y `user-role` se comparan con `toBe` sin `trim`. | Un icono dentro de un elemento con `data-testid` no puede aportar texto: sin `<title>` y sin texto oculto. El texto nuevo (fecha de devolución, días restantes, contador de filtros) va en elementos **hermanos** con `data-testid` propio. |
| R-2 | `layout.component.spec.ts` lista `[data-testid^="nav-"]` y espera el orden exacto de los enlaces. | Ningún `data-testid` nuevo empieza por `nav-`. Los enlaces se pintan **una sola vez**: el menú móvil se resuelve con CSS, sin duplicar la navegación y sin `@if` que los quite del DOM. |
| R-3 | Hay otros prefijos con `^=` o regex en las pruebas: `equipment-card-`, `equipment-request-`, `loan-card-` y `/^inventory-row-\d+$/`. | Ningún `data-testid` nuevo empieza por esos prefijos. |
| R-4 | `registro.spec.ts:94` y `register.component.spec.ts:99` exigen que el formulario de registro no tenga `select`, radio ni checkbox. | No se añade "mostrar contraseña" con checkbox. |
| R-5 | `LoanSummaryResponse` no trae `effectiveEndDate` ni `pickupDeadline`. | HU-UI-07 y HU-UI-10 se calculan con `endDate` aplicando la regla de 2.2 (`dueInfo`). |
| R-6 | RN-UI-04.4 (líneas de unos 75 caracteres) choca con RN-UI-05.2 (4 columnas a 1440 px). | Interpretación: el contenedor de página mide como máximo `--pl-content-max` (80rem). El límite de 75 caracteres (`--pl-measure: 75ch`) se aplica a párrafos y formularios, no a cuadrículas ni tablas. |
| R-7 | Hoy el `h1` es la marca del layout; las páginas usan `h2` y el formulario de equipo usa `h3`. | La marca deja de ser encabezado (mismo `data-testid="app-title"`). Cada página sube un nivel: `h2` pasa a `h1` y `h3` a `h2`. Ninguna prueba consulta el nivel del encabezado. |
| R-8 | HU-UI-08, escenario 3: "el foco pasa al primero con error" no existe hoy. | Es el único cambio de comportamiento. Se hace con el helper `focusFirstInvalid` (sección 2) en los formularios. |
| R-9 | `<base href="/">`: un `href="#main-content"` navega a `/`. | El enlace "Saltar al contenido" usa un manejador de clic que hace `preventDefault()` y llama a `main.focus()`. `<main>` lleva `tabindex="-1"`. |
| R-10 | La configuración de Playwright solo tiene Desktop Chrome (1280×720). | La regresión sigue a 1280 px sin tocar `playwright.config.ts`. Las pruebas nuevas fijan el viewport en cada prueba. |
| R-11 | `my-requests` usa `[class]="'chip chip-' + status"`, que pisa cualquier otra clase. | Se sustituye por `app-loan-status-badge`. Ninguna prueba usa `.chip`. |
| R-12 | La rama debe seguir `feature/PLAB-<n>-<slug>` y los hooks lo validan. Las claves HU-UI-xx no existen en Jira. | Requisito previo: crear las historias en Jira, o una por lote. |
| R-13 | El Anexo B del ADR ubica el paginador y los estados en `shared/`, y pide en el inicio de sesión una nota fija sobre el bloqueo que hoy no existe. | `shared/ui/` encaja en el ADR. La nota fija queda fuera porque sería un texto nuevo. `access-denied` y `not-found` siguen en `shared/components/` para no tocar `app.routes.ts`. |
| R-14 | RN-UI-06.2 pide un resumen de condiciones sin textos nuevos. | El resumen solo reutiliza cadenas existentes (`RANGE_MESSAGES.tooLong` y los avisos de elegibilidad). No muestra contadores nuevos ni escribe el límite fijo. |

## 1. Tokens y estilos globales (HU-UI-01)

### 1.1 Archivos

```text
frontend/src/
├── styles.scss                 # solo @use, en este orden
└── styles/
    ├── _tokens.scss            # :root con custom properties --pl-* (único sitio con valores literales)
    ├── _breakpoints.scss       # variables Sass y mixin up(); no emite CSS
    ├── _reset.scss             # box-sizing, márgenes, medios, color-scheme
    ├── _base.scss              # body, tipografía, encabezados, enlaces, :focus-visible, .skip-link, .visually-hidden
    ├── _forms.scss             # input/select/textarea base, .field, .field-error, [aria-invalid="true"], fieldset
    ├── _buttons.scss           # button base (= secundario), .btn, .btn-primary, .btn-danger, .btn-link; a.btn
    ├── _layout.scss            # .page, .page-header, .stack, .cluster, .grid-cards, .form-grid
    └── _components.scss        # .card, .table, .table-stack (filas como tarjetas en móvil), .num
```

`styles.scss`:

```scss
@use 'styles/tokens';
@use 'styles/reset';
@use 'styles/base';
@use 'styles/forms';
@use 'styles/buttons';
@use 'styles/layout';
@use 'styles/components';
```

`angular.json`, en `projects.prestalab-web.architect.build.options`, se añade lo siguiente; `"styles": ["src/styles.scss"]` no cambia:

```json
"stylePreprocessorOptions": { "includePaths": ["src/styles"] }
```

Con esto, los `.scss` de `shared/ui` y del layout pueden usar `@use 'breakpoints' as bp;`. **Regla:** un parcial que se importe desde un componente no emite CSS; solo `_breakpoints.scss` cumple esa condición. Los demás parciales solo los importa `styles.scss`. Si `npm run test` no resolviera el `includePaths`, se usará una ruta relativa como alternativa.

### 1.2 Contenido de `_tokens.scss`

Los colores se escriben en hexadecimal de 6 dígitos, porque la prueba de contraste los lee. Los contrastes indicados son aproximados y calculados a mano; la fuente de verdad es la prueba de la sección 7.

| Grupo | Tokens |
|---|---|
| Superficies y texto | `--pl-color-bg #F5F7F7` · `--pl-color-surface #FFFFFF` · `--pl-color-text #1F2933` (unos 14:1) · `--pl-color-text-muted #52606D` (6,4:1 sobre surface, 6,0:1 sobre bg) |
| Bordes | `--pl-color-border #D5DDDD` (solo separadores decorativos) · `--pl-color-border-strong #7B8794` (bordes de controles: 3,7:1 sobre surface, 3,4:1 sobre bg) |
| Marca (petróleo, ligado a laboratorio; sin morados ni degradados) | `--pl-color-primary #0F6B6E` (6,3:1 con blanco) · `--pl-color-primary-hover #0B5457` · `--pl-color-on-primary #FFFFFF` · `--pl-color-primary-bg #E3F1F1` · `--pl-color-focus #0B5457` |
| Semánticos (texto y fondo tenue, cada par ≥ 4,5:1) | `info #1D5FA8 / #E8F0FA` · `success #1D7A3A / #E7F5EC` · `warning #8A5300 / #FDF3E1` · `danger #B42318 / #FDECEA` · `neutral #52606D / #EEF1F3`, con los nombres `--pl-color-<tono>` y `--pl-color-<tono>-bg` |
| Tipografía | `--pl-font-sans: system-ui, -apple-system, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif` · `--pl-font-mono: ui-monospace, 'SFMono-Regular', Menlo, Consolas, monospace` · `--pl-text-sm .875rem` · `--pl-text-md 1rem` · `--pl-text-lg 1.25rem` · `--pl-text-xl 1.5rem` · `--pl-text-2xl 1.875rem` · `--pl-leading-tight 1.25` · `--pl-leading-normal 1.5` · `--pl-weight-regular 400` · `--pl-weight-semibold 600` · `--pl-weight-bold 700` |
| Espaciado | `--pl-space-1 .25rem` · `-2 .5rem` · `-3 .75rem` · `-4 1rem` · `-5 1.5rem` · `-6 2rem` · `-8 3rem` |
| Formas | `--pl-radius-sm .25rem` · `--pl-radius-md .5rem` · `--pl-radius-pill 999px` · `--pl-border-width 1px` · `--pl-focus-width 3px` · `--pl-focus-offset 2px` |
| Sombras (máximo 2 niveles) | `--pl-shadow-1: 0 1px 2px rgb(31 41 51 / 0.08)` · `--pl-shadow-2: 0 4px 12px rgb(31 41 51 / 0.12)` |
| Movimiento | `--pl-duration-fast 120ms` · `--pl-duration-base 200ms` · `--pl-ease cubic-bezier(.2, 0, 0, 1)`. Con `@media (prefers-reduced-motion: reduce)` el bloque `:root` redefine las duraciones a `0ms`, sin `!important`. Todas las transiciones usan estos tokens y el spinner usa `animation: none`. |
| Medidas | `--pl-tap-min 2.75rem` (44 px) · `--pl-icon-sm 1rem` · `--pl-icon-md 1.25rem` · `--pl-icon-lg 1.5rem` · `--pl-content-max 80rem` · `--pl-measure 75ch` |

`_reset.scss` declara `color-scheme: light`, para que los selectores de fecha nativos no salgan oscuros. `_breakpoints.scss` define `$md: 48rem` (768 px), `$lg: 64rem` (1024 px), `$xl: 90rem` (1440 px) y `@mixin up($bp)`. El diseño parte de móvil, con `min-width`.

Los controles nativos tienen estilo base global: `input`, `select`, `textarea` y `button` con `min-block-size: var(--pl-tap-min)`. Así, desde el lote 1 todas las pantallas quedan coherentes sin tocar plantillas.

## 2. Componentes compartidos (`frontend/src/app/shared/ui/`)

Reglas comunes:
- Standalone con `ChangeDetectionStrategy.OnPush`, `input()`/`input.required()`/`output()`, selector `app-*` (lo exige ESLint) y clases de host vía `host: {}`.
- Cada componente lleva un `.scss` con `styleUrl` (por debajo de 4 kB) y su `.spec.ts`. Un archivo por carpeta y **sin `index.ts` de barril**, para evitar conflictos entre lotes.
- **No ponen `role` ni `aria-live`**: el consumidor los conserva en el host tal como están hoy (R-1, RN-UI-11.4). La única excepción es el `aria-label` del paginador.
- **No generan `data-testid`**: el consumidor lo pone en el host (`[attr.data-testid]`). La única excepción es `app-pager` (ver tabla).

Botón, campo, tarjeta y tabla **no son componentes**: son clases globales (sección 1) sobre los elementos nativos. Así se conservan `formControlName`, `routerLink`, `disabled`, `type="submit"`, `aria-describedby` y los ids, sin escribir `ControlValueAccessor`.

| Carpeta / selector | Clase | Entradas y salidas | Uso y notas |
|---|---|---|---|
| `icon/` · `app-icon` | `IconComponent` | `name = input.required<IconName>()`, `size = input<'sm' \| 'md' \| 'lg'>('md')`, `label = input<string \| null>(null)` | Ver sección 3. |
| `badge/` · `app-badge` | `BadgeComponent` | `tone = input.required<BadgeTone>()` (`info`, `primary`, `success`, `warning`, `danger`, `neutral`), `icon = input.required<IconName>()`; el texto se proyecta | Etiqueta con icono, texto y fondo tenue. `badge-presets.ts` exporta `LOAN_STATUS_BADGES: Record<LoanStatus, {tone, icon}>`, `EQUIPMENT_STATE_BADGES: Record<'available' \| 'soldout' \| 'unavailable', …>` y el tipo `EquipmentState`. |
| `badge/` · `app-loan-status-badge` | `LoanStatusBadgeComponent` | `status = input.required<LoanStatus>()` | Pinta `LOAN_STATUS_LABELS[status]`, que ya existe y no se modifica. El consumidor pone `data-testid` y `data-status` en el host. PLAB-68 lo reutiliza en la bandeja. |
| `alert/` · `app-alert` | `AlertComponent` | `tone = input.required<'info' \| 'success' \| 'warning' \| 'error'>()`; contenido proyectado | Avisos generales y de formulario. El icono depende del tono. `role` y `data-testid` van en el host, puestos por el consumidor. |
| `screen-state/` · `app-screen-state` | `ScreenStateComponent` | `kind = input.required<'loading' \| 'empty' \| 'error'>()`; contenido proyectado (texto y, en `error`, el botón "Reintentar" del consumidor con su `data-testid`) | Estados de pantalla. En carga muestra un spinner con `aria-hidden`, que con movimiento reducido no gira. |
| `pager/` · `app-pager` | `PagerComponent` | `page = input.required<number>()` (base 0, como `PageResponse.page`), `totalPages = input.required<number>()`, `label = input.required<string>()`, `testIdPrefix = input.required<string>()`; `pageChange = output<number>()` | Pinta `<nav [attr.aria-label]>` con `data-testid` `{prefix}-pager`, `{prefix}-prev`, `{prefix}-page-info` y `{prefix}-next`, que son los mismos ids que hoy. El texto es exactamente `Página X de Y` y conserva "Anterior" y "Siguiente". **Es la única excepción** a la regla de `data-testid`. |
| `units-indicator/` · `app-units-indicator` (lote 4A) | `UnitsIndicatorComponent` | `units = input.required<number>()` | Hasta 5 puntos (`MAX_DOTS = 5`) con `aria-hidden="true"` y sin texto. El número y el texto siguen en la etiqueta de disponibilidad. Se pone como hermano de esa etiqueta, nunca dentro. |
| `due-indicator/` · `app-due-indicator` (lote 4C) | `DueIndicatorComponent` | `status = input.required<LoanStatus>()`, `endDate = input.required<string>()`, `today = input<string>(todayInInstitution())` | Pinta `dueInfo(...)?.label`. No se pinta si el resultado es `null`. |
| `a11y/focus-first-invalid.ts` (lote 2) | función | `focusFirstInvalid(host: HTMLElement): void` | Enfoca el primer `[aria-invalid="true"]` dentro de `afterNextRender`. Lo usan login, registro, equipo, solicitud y búsqueda (R-8). |

`shared/utils/loan-due.ts` (lote 4C) contiene la función pura `dueInfo(status, endDate, today): { returnDate, label, tone } | null`, con `d = diffInDays(today, endDate)`:
- APROBADO y ENTREGADO: si `d > 1`, "Faltan d días"; si `d = 1`, "Falta 1 día"; si `d = 0`, "Vence hoy".
- ENTREGADO con `d < 0`: "Vence hoy" y `returnDate = today`. La fecha fin efectiva es el día de la entrega (CLAUDE.md, Dominio).
- APROBADO con `d < 0`: `null`.
- VENCIDO: "N días de retraso" ("1 día de retraso" en singular), con N = `-d`.
- Resto de estados: `null`.

### 2.1 Correspondencia de estados (RN-UI-03.1 y 03.5: ningún icono se repite)

| Estado | Tono | Icono |
|---|---|---|
| SOLICITADO | info | `clock` |
| APROBADO | primary | `check` |
| ENTREGADO | warning (lo tienes, debes devolverlo) | `package` |
| DEVUELTO | success | `undo` |
| VENCIDO | danger | `alert-triangle` |
| RECHAZADO | neutral | `x-circle` |
| CANCELADO | neutral | `ban` |
| Equipo `available` ("N unidades disponibles"; en inventario, "Disponible") | success | `box` |
| Equipo `soldout` ("Agotado en estas fechas") | warning | `calendar-x` |
| Equipo `unavailable` ("No disponible", mantenimiento) | neutral | `wrench` |

Un spec de `badge-presets` comprueba que los 10 iconos son distintos. En el inventario, `DISPONIBLE` se pinta con `available` y `MANTENIMIENTO` con `unavailable`; el texto sigue saliendo de `EQUIPMENT_STATUS_LABELS`.

## 3. Iconos SVG sin dependencias

- `shared/ui/icon/icon-registry.ts`: `export const ICONS = { clock: ['M…', …], … } as const satisfies Record<string, readonly string[]>` y `export type IconName = keyof typeof ICONS`. Cada icono es una lista de atributos `d` en una rejilla de 24×24, con trazo (`fill="none"`, `stroke="currentColor"`, `stroke-width="2"`, extremos redondeados). Los círculos se escriben como arcos `d`, para tener un solo tipo de nodo.
- Plantilla: `<svg viewBox="0 0 24 24" focusable="false" [attr.aria-hidden]="label() ? null : 'true'" [attr.role]="label() ? 'img' : null" [attr.aria-label]="label()">@for (d of paths(); track $index) {<path [attr.d]="d" />}</svg>`. **No se usa `innerHTML`**: el sanitizador de Angular eliminaría el SVG y saltárselo con `bypassSecurityTrust*` no está permitido.
- Sin `<title>` ni texto interno (R-1). Por defecto es decorativo; solo lleva `label` si el icono va sin texto al lado, como en el botón de menú sin texto, que no se recomienda.
- Tamaño con `--pl-icon-*` y color heredado de `currentColor`.
- Conjunto inicial: los 10 iconos de estado de 2.1, `menu`, `close`, `chevron-left`, `chevron-right`, `search`, `filter`, `info`, `alert-circle`, `check-circle`, `plus`, `pencil`, `logout`, `calendar` y `user`.
- Los trazos pueden ser propios o adaptados de Lucide (licencia ISC). Si se adaptan, se cita la licencia en la cabecera del registro.

## 4. Presupuesto de estilos (`angular.json`, configuración `production`)

| Tipo | Aviso | Error | Motivo |
|---|---|---|---|
| `initial` | 500kB | 1MB | Sin cambios. |
| `anyComponentStyle` | 4kB | 8kB | Sin cambios. Obliga a llevar lo común a los estilos globales. Las pantallas de `features/` no añaden estilos propios: usan las clases globales de layout. Si algo resulta inevitable, `styles` en línea de menos de 1 kB y solo con tokens. |
| `bundle` `"name": "styles"` (nuevo) | 25kB | 40kB | Acota el CSS global (tokens, base y utilidades). |

`npm run build` (producción) aplica los presupuestos y se ejecuta en cada lote.

## 5. Lotes de implementación

Cada lote se hace en su rama `feature/PLAB-<n>-rediseno-<slug>` desde `feature/entrega-2-AFRC` (R-12). Los lotes paralelos se trabajan en **ramas y worktrees separados**, nunca en el mismo árbol. Un lote es dueño en exclusiva de los archivos de su fila.

| Lote | HU | Archivos que posee (nadie más los toca mientras dure) | Depende de | Paralelo con |
|---|---|---|---|---|
| 1 | HU-UI-01 | `angular.json`, `src/styles.scss`, `src/styles/**`, `core/layout/layout.component.scss` (solo sustituye literales por tokens), `e2e/support/responsive.ts` (nuevo), `e2e/tests/rediseno-ui-base.spec.ts` | — | PLAB-68 |
| 2 | HU-UI-02, HU-UI-03 | Solo archivos **nuevos** en `shared/ui/{icon,badge,alert,screen-state,pager,a11y}/**` | 1 | PLAB-68 |
| 3 | HU-UI-04, HU-UI-12, marca sin `h1` (R-7) | `core/layout/**`, `shared/components/access-denied.component.ts`, `shared/components/not-found.component.ts`, `e2e/tests/rediseno-ui-layout.spec.ts` | 2 | PLAB-68 |
| 4A | HU-UI-05, HU-UI-10 (unidades) | `features/catalog/search.component.ts` (+spec), `shared/ui/units-indicator/**`, `e2e/tests/rediseno-ui-catalogo.spec.ts` | 3 | 4B, 4C, 4D, PLAB-68 |
| 4B | HU-UI-09 | `features/catalog/inventory.component.ts`, `features/catalog/equipment-form.component.ts` (+specs), `e2e/tests/rediseno-ui-inventario.spec.ts` | 3 | 4A, 4C, 4D, PLAB-68 |
| 4C | HU-UI-06, HU-UI-07, HU-UI-10 (plazo) | `features/loans/loan-request.component.ts`, `features/loans/my-requests.component.ts` (+specs), `shared/ui/due-indicator/**`, `shared/utils/loan-due.ts` (+spec), `e2e/tests/rediseno-ui-prestamos.spec.ts` | 3 | 4A, 4B, 4D, PLAB-68 |
| 4D | HU-UI-08 | `features/auth/login.component.ts`, `features/auth/register.component.ts` (+specs), `e2e/tests/rediseno-ui-acceso.spec.ts` | 3 | 4A, 4B, 4C, PLAB-68 |
| 5 | HU-UI-11 | Correcciones en archivos de los lotes 1 a 4, `e2e/tests/rediseno-ui-accesibilidad.spec.ts` | 4A a 4D y, si es posible, PLAB-68 integrado | — |

En cada pantalla del lote 4: subir un nivel los encabezados (R-7), aplicar las clases globales, cambiar los paginadores por `app-pager`, los estados de pantalla por `app-screen-state`, los avisos por `app-alert` y los estados por los badges, añadir `<app-icon name="alert-circle" />` a cada error de campo y llamar a `focusFirstInvalid` cuando falla la validación del formulario.

Comportamiento de las piezas de la interfaz:
- El panel de filtros (4A) y el menú (3) se abren y cierran con un `signal` local y una clase CSS, con un botón que lleva `aria-expanded` y `aria-controls`. Desde 768 px están siempre visibles, porque la regresión E2E corre a 1280 px.
- El menú se cierra con `NavigationEnd` y con Escape.
- El panel de filtros se cierra tras una búsqueda sin errores. El contador sale de los valores del formulario (nombre y categoría no vacíos), sin tocar `applied` ni `submit()`.
- La cabecera de la aplicación **no es fija**. Solo es fijo el `thead` del inventario, porque un elemento fijo puede tapar los clics de Playwright.

### Coordinación con PLAB-68 (frontend de aprobar, `features/loans`)

- El rediseño **nunca toca**: `features/loans/inbox.component.ts`, `returns.component.ts`, `loan-api.service.ts`, `models/loan.models.ts`, `loans.routes.ts`, `shared/models/loan-status.ts`, `app.routes.ts`, `e2e/playwright.config.ts` ni las páginas E2E existentes (`e2e/pages/*`). Solo crea archivos nuevos en `e2e/`.
- PLAB-68 no toca `shared/ui/**`, `src/styles/**`, `angular.json` ni `core/layout/**`.
- Si PLAB-68 empieza antes de integrar el lote 2, usa marcado nativo con las clases globales del lote 1 y su título de página va en `h1`. Si empieza después, usa `app-pager`, `app-loan-status-badge`, `app-alert` y `app-screen-state`.
- Si PLAB-68 añade `effectiveEndDate` o `pickupDeadline` a `LoanSummaryResponse`, `dueInfo` pasa a usarlos en un cambio posterior. Hasta entonces aplica la regla de la sección 2.
- PLAB-65 (campana de alertas) también toca `core/layout`, así que no debe coincidir en el tiempo con el lote 3.

## 6. Reglas para no romper Vitest ni E2E

1. No se elimina, renombra ni mueve a otro elemento ningún `data-testid`, `data-state`, `data-status` ni `data-code`. Si un elemento pasa a ser el host de un componente de `shared/ui`, el atributo va en ese host.
2. El texto visible de un elemento con `data-testid` no cambia (R-1). Los iconos van con `aria-hidden` y sin texto; el texto nuevo va en hermanos con `data-testid` nuevo. Nombres previstos: `skip-link`, `menu-toggle`, `search-filters-toggle`, `search-filters-count`, `loan-return-<id>` y `loan-due-<id>`. Ninguno empieza por los prefijos de R-2 y R-3.
3. No se duplican elementos con el mismo `data-testid` (nada de navegación móvil y de escritorio por separado) ni se añaden `option` a los `select`: hay pruebas que listan las opciones exactas.
4. No se cambian textos de botones ni mensajes, ni `id`, `for`, `aria-describedby`, `autocomplete`, `type`, `maxlength`, `novalidate` ni `routerLink`. `user-role` sigue mostrando el rol en mayúsculas y sin espacios.
5. No se cambian `@if`/`@for` que decidan qué existe en el DOM. Lo que se oculta por tamaño de pantalla se oculta con CSS.
6. Comprobación de ids en cada PR (la salida solo puede contener los 9 ids del paginador, que se generan por prefijo):
   ```bash
   B=feature/entrega-2-AFRC
   diff <(git grep -h -o -E 'data-testid\]?="[^"]+"' $B -- frontend/src/app | sort -u) \
        <(git grep -h -o -E 'data-testid\]?="[^"]+"' HEAD -- frontend/src/app | sort -u) | grep '^<'
   ```
7. Comprobación de estilos en cada PR (todas deben salir vacías):
   ```bash
   cd frontend
   rg -n '!important|::ng-deep' src
   rg -n --glob '*.scss' --glob '!src/styles/_tokens.scss' --glob '!src/styles/_breakpoints.scss' '#[0-9a-fA-F]{3,8}\b|rgba?\(|hsla?\(|\b[0-9.]+(px|ms)\b' src
   rg -n --glob '*.scss' 'box-shadow:|transition:|font-size:|border-radius:' src | rg -v 'var\(--pl-|src/styles/_tokens'
   git diff --exit-code feature/entrega-2-AFRC -- package.json package-lock.json
   ```
8. Gates por lote: `npm run lint`, `npm run test -- --watch=false`, `npm run build` y, con `docker compose up -d --build`, `cd e2e && npx playwright test` (la suite completa, a 1280 px). Los specs que se tocan solo pueden ganar casos nuevos; los existentes no se editan.

## 7. Verificación con Playwright a 360, 768, 1024 y 1440 px

`e2e/support/responsive.ts` (lote 1) se escribe solo con la API de `@playwright/test` y exporta:
- `VIEWPORTS = [{ name: '360', width: 360, height: 800 }, { name: '768', width: 768, height: 1024 }, { name: '1024', width: 1024, height: 768 }, { name: '1440', width: 1440, height: 900 }]`.
- `expectNoHorizontalScroll(page)`: `document.documentElement.scrollWidth <= document.documentElement.clientWidth`.
- `expectTapTargets(page, scope)`: comprueba que cada `button`, `a.btn`, `nav a`, `input:not([type=hidden])`, `select` y `textarea` visible tenga un `boundingBox()` de al menos 44×44. Los inputs solo necesitan 44 de alto.
- `expectFocusVisible(page)`: tras `keyboard.press('Tab')`, el `outline-style` calculado de `document.activeElement` es distinto de `none`.
- `gridColumns(locator)`: número de pistas de `getComputedStyle(el).gridTemplateColumns`.
- `expectTokenContrast(page, pairs)`: lee `--pl-color-*` de `:root`, calcula la luminancia WCAG en Node y compara con el mínimo de cada par. Los pares son texto/fondo, texto apagado/fondo, on-primary/primary y cada tono con su `-bg` (4,5), y border-strong con surface y con bg (3).

Patrón de cada spec nuevo:

```ts
import { test, expect } from '../support/evidence';
import { VIEWPORTS, expectNoHorizontalScroll } from '../support/responsive';
test.use({ funcionalidad: 'rediseno-ui-catalogo' });
for (const vp of VIEWPORTS) {
  test(`CA1 - Cuadrícula y sin desplazamiento a ${vp.name} px`, async ({ page, evidence }) => {
    await page.setViewportSize(vp);
    // inicio de sesión con los helpers existentes de e2e/support (sin modificarlos)
    await expectNoHorizontalScroll(page);
    await evidence(`${vp.name} px`);
  });
}
```

- Se usa una funcionalidad por lote (`rediseno-ui-base`, `-layout`, `-catalogo`, `-inventario`, `-prestamos`, `-acceso`, `-accesibilidad`), para que los lotes paralelos no escriban el mismo `RESULTADO.md`. Los títulos empiezan por `CA<n>` y siguen el escenario de la HU.
- Casos concretos:
  - Columnas 1/2/3/4 del catálogo con `gridColumns`.
  - Menú a 360 px: los enlaces de `nav-*` se ven solo tras pulsar `menu-toggle`.
  - "Saltar al contenido": el primer Tab muestra `skip-link` y, al activarlo, `main-content` queda enfocado.
  - Movimiento reducido: con `page.emulateMedia({ reducedMotion: 'reduce' })`, la `transition-duration` calculada de un `.btn` es `0s`.
  - Escala de grises: evidencia con `page.addStyleTag({ content: 'html{filter:grayscale(1)}' })`.
  - Tiempo restante: se fija la fecha con `e2e/support/clock.ts`.
- Sin axe (o mientras no se apruebe), el lote 5 añade a `docs/testing/playwright/rediseno-ui-accesibilidad/RESULTADO.md`, fuera del bloque generado, una lista manual: un solo `h1` por pantalla, encabezados sin saltos, etiquetas de campos, orden de tabulación y anuncios sin duplicar.

## 8. Respuestas recomendadas a las preguntas abiertas

1. **Imagen del equipo (HU-UI-13):** se pospone a otra entrega, porque exige cambiar la API, la base de datos y el almacenamiento. Tampoco se pone icono por categoría en esta entrega: ataría la interfaz a los nombres de las semillas y no lo pide ningún criterio. La tarjeta se identifica por el nombre, la categoría y la etiqueta.
2. **Indicador de disponibilidad (HU-UI-10):** se acepta con puntos decorativos, con un máximo visual de 5 y sin proporción. El número y el texto siguen en la etiqueta existente. La barra proporcional queda pendiente hasta que la búsqueda devuelva el total.
3. **Axe en Playwright (HU-UI-11):** decide el usuario. Recomendación: aprobar `@axe-core/playwright` solo como `devDependency` de `e2e/`. No toca `frontend/package.json` (RN-UI-01.5 se cumple) ni llega a producción. El plan no depende de esta decisión: sin axe se aplican las comprobaciones de la sección 7 y la lista manual.
4. **Modo oscuro:** queda fuera. Los tokens son semánticos y `color-scheme: light` es explícito, así que añadirlo después solo exigirá redefinir `--pl-color-*` en `@media (prefers-color-scheme: dark)`.
5. **Fuente tipográfica:** se aprueba la pila del sistema (`--pl-font-sans`), con `--pl-font-mono` para los códigos de inventario y `font-variant-numeric: tabular-nums` en tablas, fechas y contadores. No se cargan fuentes externas.

## 9. Supuestos y riesgos

- **S-1.** "Desde 768 px" se interpreta como `min-width: 48rem`, y los anchos de verificación coinciden con los puntos de corte.
- **S-2.** La fecha de devolución mostrada es `endDate`, salvo en ENTREGADO con la fecha ya pasada (R-5). Con VENCIDO, los días de retraso pueden sobrar como mucho en 1 cuando la entrega fue posterior a la fecha fin. Se acepta hasta que la API exponga `effectiveEndDate`.
- **Riesgo 1.** Una tabla con `display: block` pierde su semántica en Safari. Las pruebas solo usan Chromium, así que se anota para una revisión posterior; si se corrige, será con roles ARIA explícitos.
- **Riesgo 2.** Ejecutar el lote 3 y PLAB-65 a la vez provoca conflictos en `core/layout`. Si PLAB-68 se integra antes que el lote 5, la bandeja entra en la pasada de accesibilidad. Sus hallazgos se reportan al responsable de PLAB-68 y no los corrige el rediseño.
- **Riesgo 3.** Si `includePaths` no se aplica a `ng test`, los `.scss` de `shared/ui` usan una ruta relativa a `src/styles/_breakpoints.scss`.
