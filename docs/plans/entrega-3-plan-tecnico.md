# Plan técnico de la entrega 3 (Oleada 2)

- **Alcance:** PLAB-16 (H-Alertas), PLAB-18 (HU-05a.2), PLAB-19 (HU-05a.3), PLAB-24 (HU-05e), PLAB-22 (HU-05d), PLAB-23 (HU-02b) y PLAB-25 (H-Demo), según `docs/plans/entrega-2-priorizacion.md`.
- **Rama base:** `final-project-AFRC` (commit `c5fb13e`). Ramas por historia: `feature/PLAB-<n>-<slug>`.
- **Fuentes, por orden de precedencia:** `docs/historias-de-usuario.md`, `readme.md` sección 3, `docs/adr/0001-arquitectura.md`, `docs/api/openapi-diseno.yaml`, `docs/plans/tickets-jira-propuesta.md`.
- **Cómo se verificó el estado:** lectura del código. No se ejecutaron pruebas ni se consultaron Jira o la documentación en línea de Vercel. Lo que depende de eso está marcado como "por verificar".
- **Fuera de alcance:** marcado automático de VENCIDO (SH-02), sanciones (SH-03), próximo a vencer (SH-06), cancelación (SH-07) y el resto de los Should.

---

## 1. Estado real por historia

| Clave | Historia | Estado | Puntos |
|---|---|---|---|
| PLAB-16 | H-Alertas | **Pendiente** (solo existe el evento que la alimenta) | 3 |
| PLAB-18 | Rechazar con motivo | **Hecho** (falta el cierre formal) | 3 |
| PLAB-19 | Rechazo automático, `InternalJob` y cron | **Pendiente** (dominio y esquema listos) | 3 |
| PLAB-24 | Cierre de no recogidos | **Pendiente** (dominio, esquema y lecturas A-12 listos) | 5 |
| PLAB-22 | Devolución con daños | **Pendiente** (esquema y método de entidad listos) | 5 |
| PLAB-23 | Baja de equipo | **Pendiente** (esquema y métodos de entidad listos) | 5 |
| PLAB-25 | Datos de demostración | **Parcial** | 2 |

Rutas abreviadas: `B/` = `backend/src/main/java/co/prestalab/`, `BT/` = `backend/src/test/java/co/prestalab/`, `F/` = `frontend/src/app/`.

### PLAB-16: pendiente
- Hecho: `B/loans/service/LoanTransitionService.java` publica `B/loans/api/event/LoanStatusChangedEvent.java`; ningún oyente lo consume. `ErrorCode` ya tiene `NOTIFICATION_NOT_FOUND`.
- Falta: todo `B/notifications/` (solo `package-info.java`), la tabla `notifications` (no está en V1 a V5), `UserDirectoryService.findActiveIdsByRoles`, `loans.api.LoanQueryService`, la ruta `/notifications` y la campana (`F/core/layout/layout.component.html` solo tiene usuario y cierre de sesión).

### PLAB-18: hecho
| Pieza | Evidencia |
|---|---|
| Endpoint | `B/loans/controller/LoanController.java`, `POST /api/loans/{id}/rejection`, con 400, 403, 404 y 409 documentados |
| Regla | `B/loans/service/LoanDecisionService.java#reject`; `B/loans/dto/LoanRejectionRequest.java` |
| Pantalla | `F/features/loans/inbox-loan-card.component.ts` (`inbox-reject-*`, `inbox-reason-*`, `inbox-reject-confirm-*`) |
| Pruebas backend | `BT/loans/LoanApprovalIT.java` (`scenario2...`, `scenario3...`, `scenario13...`), `BT/loans/service/LoanDecisionServiceTest.java`, `BT/loans/dto/LoanRejectionRequestValidationTest.java`, `BT/loans/LoanConcurrencyIT.java` |
| E2E | `e2e/tests/aprobar-solicitud.spec.ts`: CA2 (el estudiante ve el motivo), CA3 (menos de 10 o más de 250), CA8 (APROBADO no se rechaza), CA9 (permisos) |

Los 3 escenarios asignados (2, 3 y 13 de HU-05a) están cubiertos. No requiere código: solo ejecutar esas suites y cerrar el ticket.

### PLAB-19: pendiente
- Hecho: `Loan.closeUnresolved(at)`, `ClosureReason.SIN_RESOLVER_A_TIEMPO` con su texto, `chk_loans_closure_timing`, índice `idx_loans_status_start` y `ErrorCode.INVALID_CRON_SECRET`. La bandeja y el límite de 3 ya ignoran esas SOLICITADO (`LoanRepository.findInbox`, `countInProgress`). `CRON_SECRET` está en `.env.example` y `docker-compose.yml`.
- Falta: `InternalJob`, `InternalJobController` (`B/shared/controller/` vacío), el filtro del secreto, `B/loans/job/` (vacío), `@EnableScheduling`, el mapeo de `CRON_SECRET` en `application.yml` y `crons` en `vercel.json`.
- Corrección documental: `readme.md` 0.4 punto 6 dice que los trabajos "corren con `@Scheduled`"; hoy no existe ninguno.

### PLAB-24: pendiente
- Hecho: `Loan.closeNotPickedUp(at)`, `ClosureReason.NO_RECOGIDO`, `idx_loans_status_pickup`, `PickupDeadlinePolicy` con sus pruebas. Un APROBADO con plazo vencido ya no retiene, no cuenta y no se entrega.
- Falta: la tarea que escribe el cierre y la alerta.

### PLAB-22: pendiente
- Hecho: `V5__loan_item_returns.sql` admite los 4 estados y exige la observación; `Equipment.decreaseTotalUnits(int)`; `LoanReturnResponse.affectedApprovedLoans` existe, pero `LoanReturnService` devuelve siempre `List.of()`.
- Falta: `DANADO` y `PERDIDO` en `B/loans/domain/ReturnCondition.java`, la resta en `EquipmentCatalogService`, el cálculo de afectados y los campos en `F/features/loans/return-row.component.ts`.
- **Hueco detectado:** con total 0 el catálogo mostraría "Agotado en estas fechas" y no "No disponible" (RN-05d.3). `EquipmentAvailabilityResponse` no trae `totalUnits`, así que el frontend no puede distinguirlo.

### PLAB-23: pendiente
- Hecho: `Equipment.softDelete(Clock)`, `Loan.rejectForRetiredEquipment(actorId, at)`, `ErrorCode.EQUIPMENT_HAS_ACTIVE_LOANS`. La búsqueda y el inventario ya excluyen los dados de baja y solicitarlos responde `EQUIPMENT_UNAVAILABLE`.
- Falta: `DELETE /api/equipment/{id}`, los 3 métodos de `EquipmentUsageService` y el botón en `F/features/catalog/inventory.component.ts`.

### PLAB-25: parcial
- Hecho: `B/loans/seed/DemoLoansSeeder.java` crea 11 préstamos que cubren los 7 estados, con historial y devoluciones; `B/auth/seed/DemoAccountsSeeder.java`; `R__demo_catalog.sql`; skill `verificar-seed-demo`.
- Falta o se desvía:

| # | Hueco | Fuente |
|---|---|---|
| 1 | No tiene ninguna prueba | PLAB-92 |
| 2 | `run` no es transaccional: un fallo a medias deja datos parciales y el siguiente arranque los toma por "ALREADY_SEEDED" | Idempotencia, ADR 2.8 |
| 3 | Lee `users` y `equipment` por SQL desde `loans` (`userId`, `equipmentId`). ArchUnit no lo detecta | **Contradice ADR 2.8 y 1.3** |
| 4 | Solo perfil `demo`; el ADR y el ticket dicen `dev` o `demo` | **Contradice ADR 2.8** (ver C-1) |
| 5 | `approvedToday` vence mañana a las 10:00; `PickupDeadlinePolicy` daría hoy a las 10:00 | Contradice ADR 2.8 (ver C-2) |
| 6 | No hay ejemplos de SIN_RESOLVER_A_TIEMPO, EQUIPO_DADO_DE_BAJA, DANADO ni PERDIDO, ni alertas | Historias de esta entrega |
| 7 | `readme.md` se contradice: 0.4 dice que se siembran 11 préstamos; 1.2 ("Pendiente" y "Discrepancias") dice que no existen | Documentación |

---

## 2. Diseño por historia

### 2.0 Reglas comunes
- El instante sale siempre del `Clock` inyectado (`America/Bogota`), truncado a segundos, y se lee **después** de obtener los bloqueos.
- Orden de bloqueo: `users`, `loans`, `equipment` (por `id` ascendente). Todo cambio de estado pasa por `LoanTransitionService.commitTransition`. `actorId = null` es el sistema.
- `loans` nunca depende de `notifications`; el enlace es `LoanStatusChangedEvent`.
- Cada historia añade consultas en un **repositorio propio** (patrón de `LoanRetentionRepository`) para no editar `LoanRepository` en paralelo.

### 2.1 Migraciones (numeración asignada)

| Versión | Archivo | Historia | Contenido |
|---|---|---|---|
| **V6** | `V6__notifications.sql` | PLAB-16 (PLAB-63) | Tabla `notifications` |
| V7 | reservada | contingencia | Sin contenido previsto |

PLAB-19, 22, 23, 24 y 25 **no** cambian el esquema. Solo `database-engineer` crea migraciones; si alguien necesita un cambio, usa V7 y lo coordina antes. Las V1 a V5 no se editan.

`V6__notifications.sql`, según la sección 3 del readme:

| Columna | Definición |
|---|---|
| `id` | BIGINT, PK, AUTO_INCREMENT |
| `recipient_id` | BIGINT NOT NULL, `fk_notifications_recipient` a `users.id` |
| `loan_id` | BIGINT NOT NULL, `fk_notifications_loan` a `loans.id` |
| `notification_type` | ENUM('PRESTAMO_VENCIDO','PROXIMO_A_VENCER','NO_RECOGIDO','SIN_RESOLVER_A_TIEMPO') NOT NULL |
| `read_at`, `closed_at` | DATETIME NULL |
| `created_at`, `updated_at`, `deleted_at` | Igual que V5 |

- Único: `uk_notifications_recipient_loan_type (recipient_id, loan_id, notification_type)`.
- Índices: `idx_notifications_recipient_open (recipient_id, closed_at, read_at, created_at)` e `idx_notifications_loan_type (loan_id, notification_type)`.
- Llaves foráneas `ON DELETE RESTRICT ON UPDATE RESTRICT`; InnoDB, `utf8mb4_0900_ai_ci`.
- Se incluyen ya los 4 tipos para que SH-02 y SH-06 no necesiten un ALTER. No se copia contenido del préstamo.
- Prueba: `NotificationsMigrationIT` (columnas, único, llaves foráneas y `EXPLAIN` de la bandeja).

### 2.2 PLAB-16: H-Alertas

**Backend**

| Paquete | Clase | Responsabilidad |
|---|---|---|
| `notifications.entity` | `Notification` | Extiende `BaseEntity`; `recipientId` y `loanId` como `Long`, sin relación JPA a otros módulos |
| `notifications.domain` | `NotificationType` | Los 4 valores; en esta entrega solo se emiten NO_RECOGIDO y SIN_RESOLVER_A_TIEMPO |
| `notifications.repository` | `NotificationRepository` | Inserción idempotente, página, conteo y búsqueda por id y destinatario |
| `notifications.service` | `NotificationService` | Crear, listar, contar y marcar como leída |
| `notifications.event` | `LoanAlertListener` | `@EventListener` **síncrono**; delega en el servicio (`Propagation.MANDATORY`) |
| `notifications.controller` | `NotificationController` | Los 3 endpoints |
| `notifications.dto`, `mapper` | `NotificationResponse`, `UnreadCountResponse`, `NotificationMapper` | Contrato |
| `loans.api` | `LoanQueryService.findNotificationViews(ids)`, `LoanNotificationView` | Datos del préstamo en una sola llamada (sin N+1); lo implementa `loans.service.LoanQueryServiceImpl` |
| `auth.api` | `UserDirectoryService.findActiveIdsByRoles(roles)` | Usa `idx_users_role_deleted_at` |

Destinatarios según `closureReason` del evento (comparado como texto, no con el enum de `loans.domain`):

| Motivo | Destinatarios | Regla |
|---|---|---|
| `NO_RECOGIDO` | Titular y todos los ENCARGADO activos (no ADMIN) | RN-05e.3 |
| `SIN_RESOLVER_A_TIEMPO` | Titular | RN-05a.11 |
| Cualquier otro | Ninguno | S-7 |

- **Inserción:** consulta nativa con `ON DUPLICATE KEY UPDATE id = id`. No usar `INSERT IGNORE`, porque también oculta errores de llave foránea. `created_at` se pasa desde el `Clock`.
- **Fallo del oyente:** revierte la transición (D-5). La tarea lo reintenta en su siguiente ejecución.

**API**

| Método y ruta | Roles | Respuesta | Errores |
|---|---|---|---|
| `GET /api/notifications?unreadOnly&page&size` | Los tres (solo las propias) | 200 `PageResponse<NotificationResponse>`, 20 por página, máximo 50, orden fijo `createdAt` descendente | 401 |
| `GET /api/notifications/unread-count` | Los tres | 200 `UnreadCountResponse {count}` | 401 |
| `POST /api/notifications/{id}/read` | Destinatario | 204, idempotente (conserva el primer `readAt`) | 401, 404 `NOTIFICATION_NOT_FOUND` (también si es ajena) |

- El método de lectura devuelve `void` con `@ResponseStatus(NO_CONTENT)`: ArchUnit no admite `ResponseEntity<Void>`.
- `NotificationResponse`: `id`, `type`, `loanId`, `requester`, `items[{name, quantity}]`, `startDate`, `endDate` (la efectiva si existe), `reason`, `readAt`, `createdAt`. `daysLate` llega con SH-02.
- Sin caché.

**Frontend**
- `F/features/notifications/`: `notification-api.service.ts`, `models/notification.models.ts`, `notifications.component.ts`, `notifications.routes.ts`. Ruta `/notifications` con `authGuard`, para los tres roles, título "Alertas".
- `F/core/notifications/unread-count.service.ts`: signal con el conteo. Consulta al iniciar sesión, al marcar como leída y cada 60 s con la pestaña visible. Vive en `core/` porque lo usa el layout.
- La consulta periódica lleva un `HttpContextToken` de segundo plano. Un 401 en ella **no** dispara la renovación del token ni cierra la sesión: así el sondeo no alarga los 30 minutos de inactividad.
- Campana en `header-actions`, con nombre accesible "Alertas, N sin leer" y objetivo de 44 px.
- `data-testid`: `notifications-bell`, `notifications-unread-count` (ausente si es 0), `notifications-list`, `notification-item-{id}`, `notification-read-{id}`, `notifications-unread-only`, `notifications-empty`, `notifications-error`.
- **No usar el prefijo `nav-`:** `e2e/tests/rediseno-layout.spec.ts` (líneas 59 y 79) cuenta los elementos `nav-*` y fallaría.

**Criterios a probar**

| # | Criterio | Nivel |
|---|---|---|
| 1 | NO_RECOGIDO crea una alerta para el titular y una por ENCARGADO activo; ninguna para ADMIN ni cuentas de baja | Unitaria, IT |
| 2 | SIN_RESOLVER_A_TIEMPO solo avisa al titular; los demás eventos no crean nada | Unitaria |
| 3 | Repetir el evento no duplica | IT |
| 4 | Si la alerta falla, la transición se revierte | IT |
| 5 | Leer una alerta ajena responde 404; leer dos veces, 204 | IT |
| 6 | La lista hace un número constante de consultas | IT |
| 7 | Campana con contador, lectura y descenso del contador; estado vacío; 360 px | E2E `alertas` |

### 2.3 PLAB-18: rechazar con motivo
Sin código. `qa-tester` ejecuta las suites de la sección 1, deja el resultado y cierra PLAB-70, 71 y 72. La diferencia con RN-05a.8 está en C-3.

### 2.4 PLAB-19: rechazo automático y base de tareas

**`shared`**

| Clase | Detalle |
|---|---|
| `shared.job.InternalJob` | `name()`, `group()` (`Optional<String>`), `run(Instant now)` |
| `shared.service.InternalJobService` | Recibe `List<InternalJob>`, ejecuta por nombre o por grupo, fija el MDC y mide la duración. Dentro del grupo, orden por `@Order` |
| `shared.controller.InternalJobController` | `GET /api/internal/jobs/daily` y `GET /api/internal/jobs/{name}`; devuelve `void` con 204. Un único controller (D-27) |
| `shared.security.InternalJobAuthFilter` | Comprueba el secreto |
| `shared.config.SchedulingConfig` | `@EnableScheduling`, condicionado a `prestalab.jobs.scheduling-enabled` |

**Respuestas**

| Caso | Respuesta |
|---|---|
| Todas las tareas terminan | 204 |
| Alguna falla (las demás se ejecutan igual) | 500 `INTERNAL_ERROR`, detalle solo en el log |
| Secreto ausente, incorrecto o `CRON_SECRET` sin configurar | 401 `INVALID_CRON_SECRET` "No autorizado", sin `WWW-Authenticate`, WARN con la IP |
| Nombre desconocido, con el secreto correcto | 404 `NOT_FOUND` |

**Seguridad (obligatorio)**
1. Comparar con `MessageDigest.isEqual` sobre bytes UTF-8. Si el secreto configurado está vacío, se rechaza todo.
2. Añadir `/api/internal/` a `PUBLIC_PREFIXES` de `SecurityConfig`; si no, el secreto se procesa como JWT y responde 401 `UNAUTHENTICATED`.
3. **No** usar `permitAll()`. El filtro va dentro de la cadena de Spring Security y marca la petición con un atributo; la regla de `/api/internal/**` exige ese atributo con `access(...)`. Así una ruta codificada (`/api/%69nternal/...`) que eluda el filtro queda denegada.
4. El secreto nunca se registra ni aparece en el OpenAPI, salvo el esquema `cronSecret`.

**`loans`**

| Clase | Detalle |
|---|---|
| `loans.job.DailyLoanReviewJob` | `daily-review`, grupo `daily`; `@Scheduled(cron = "0 5 0 * * *", zone = "${prestalab.time-zone}")` |
| `loans.service.LoanClosureSweepService` | Lee ids en lotes de 200 por clave (`id > último`) y cierra uno a uno. Sin transacción propia |
| `loans.service.LoanSystemClosureService` | `closeUnresolved(id, now)` con `REQUIRES_NEW`: bloquea, vuelve a comprobar, aplica `loan.closeUnresolved` y `commitTransition(..., null, now)` |
| `loans.repository.LoanClosureRepository` | Ids SOLICITADO con `start_date < :today` |

- Son dos beans porque una llamada interna no pasaría por el proxy transaccional. La tarea delega en servicios porque ArchUnit prohíbe usar repositorios fuera de `service`.
- Si el préstamo ya cambió, se omite con INFO. Otro error se registra, se sigue con el resto y la tarea termina en fallo.
- Avanzar por clave evita un bucle infinito con un préstamo que siempre falla.
- `@Scheduled` usa el reloj real; la lógica usa el `Clock`.
- Esta entrega **no** marca VENCIDO, aunque el ADR 2.5 lo asigna a esta misma tarea: es SH-02 (PLAB-29). Se añade después sin cambiar el contrato.

**Configuración:** `prestalab.jobs.cron-secret: ${CRON_SECRET:}` y `prestalab.jobs.scheduling-enabled: true`, en `PrestaLabProperties` y `application.yml`. En `false` para `application-e2e.yml`, `AbstractMySqlIT` y `E2eClockAuditingIT` (no hereda de la anterior): las pruebas crean a propósito APROBADO con plazo vencido y la tarea los cerraría.

**Frontend:** ninguno. "Mis solicitudes" ya muestra `closureNote`.

**Criterios a probar**

| # | Criterio | Nivel |
|---|---|---|
| 1 | Escenario 16 de HU-05a: inicio ayer, a las 00:05 pasa a RECHAZADO "Sin resolver a tiempo", historial con actor nulo y alerta al titular | IT, E2E |
| 2 | Inicio hoy no se cierra | Unitaria, IT |
| 3 | Dos ejecuciones seguidas o simultáneas dejan un solo historial y una sola alerta | IT |
| 4 | Un préstamo que falla no impide los demás; el endpoint responde 500 | IT con `InternalJob` falso |
| 5 | Sin secreto, incorrecto, vacío en configuración o ruta codificada: 401; nombre desconocido: 404 solo con secreto válido | IT |
| 6 | Un access token de ADMIN no sirve en `/api/internal/**` | IT |

La base de los IT es compartida: comprobar solo los datos propios, nunca totales. En E2E se dispara con `GET /api/internal/jobs/{name}` desde un nuevo `e2e/support/jobs.ts`, que lee `CRON_SECRET` del entorno y omite la prueba si falta. `e2e.yml` hoy no exporta esa variable al proceso de Playwright.

### 2.5 PLAB-24: cierre de no recogidos

- `loans.job.PickupExpirationJob`: nombre `pickup-expiration`, sin grupo, `@Scheduled(fixedDelay = 60 s, initialDelay = 10 s)`.
- Reutiliza las clases de 2.4: `closeNotPickedUp(id, now)` y la consulta APROBADO con `pickup_deadline <= :now`. El límite es inclusivo: a las 10:00:00 cierra; a las 9:59:59, no.
- Carrera con la entrega: ambas bloquean el préstamo. Si gana la entrega, la tarea ve ENTREGADO y lo omite; si gana la tarea, la entrega responde `LOAN_NOT_APPROVED`.
- Endpoint: `GET /api/internal/jobs/pickup-expiration`, ya cubierto por `/{name}`.
- **Contenedor suspendido:** la tarea se pone al día poco después de despertar, porque procesa todo lo pendiente. Mientras tanto las lecturas ya aplican el plazo, así que solo se retrasan el estado visible y la alerta.
- Frontend: solo el texto en `features/notifications`: "Préstamo no recogido", con equipo, fechas y motivo; para el ENCARGADO, también el estudiante.

**Criterios a probar**

| # | Criterio (escenarios de HU-05e) | Nivel |
|---|---|---|
| 1 | 1 y 2: cierre a las 10:00:00 y no a las 9:59:59 | Unitaria, IT |
| 2 | 3, 4, 5, 5b, 5c y 5d: aprobar con `PickupDeadlinePolicy` real y avanzar `MutableClock` a la hora de cada escenario | IT parametrizada |
| 3 | 5e: `daily-review` a las 00:05 no cierra un APROBADO con plazo a las 10:00 | IT |
| 4 | 6 y 7: alerta al ENCARGADO y al titular con equipo, fechas y motivo | IT, E2E |
| 5 | 8: un ENTREGADO no se cierra | IT |
| 6 | Entrega y cierre simultáneos dejan un único resultado | IT de concurrencia |
| 7 | Tras el cierre, el cupo y las unidades quedan libres | IT |

### 2.6 PLAB-22: devolución con daños o pérdidas

**Backend**
1. `ReturnCondition`: añadir `DANADO` y `PERDIDO` al final, con `reducesInventory()`. La observación ya es obligatoria para todo lo que no sea BUENO.
2. `EquipmentCatalogService.decreaseTotalUnits(Map<Long, Integer> unitsById)`, `MANDATORY`:
   - Bloquea con `FOR UPDATE` en orden de `id` y devuelve el total resultante de cada equipo.
   - Incluye equipos en MANTENIMIENTO y dados de baja: una devolución nunca debe fallar por el estado del equipo.
   - Si se restan más unidades de las que quedan, deja el total en 0 con WARN. `Equipment.decreaseTotalUnits` lanza excepción en ese caso, así que el servicio limita antes la cantidad.
   - El ADR 1.4 define `decreaseTotalUnits(id, n)`. El mapa garantiza el orden de bloqueo con varios equipos.
3. `LoanReturnService.registerReturn`: bloquear préstamo, validar, guardar líneas, `commitTransition`, restar y calcular afectados. Todo en la misma transacción.
4. **Afectados (RN-05d.4):** préstamos APROBADO con `pickup_deadline > ahora` que piden, de alguno de los equipos reducidos, **más unidades que el nuevo total**. Consulta en `AffectedLoanRepository`; respuesta con `LoanSummaryResponse`. No se guarda (S-8).
5. `EquipmentAvailabilityResponse`: añadir `totalUnits` (campo nuevo, compatible) para poder mostrar "No disponible" con total 0. No cambiar `status` a MANTENIMIENTO: al reponer unidades habría que revertirlo a mano.

**API:** mismo `POST /api/loans/{id}/return` (ENCARGADO, ADMIN).

| Error | Código |
|---|---|
| Falta la observación o hay líneas repetidas | 400 `VALIDATION_ERROR` |
| Condición desconocida (incluye "DAÑADO" con tilde) | 400 `MALFORMED_REQUEST` |
| La suma no coincide | 400 `RETURN_QUANTITIES_MISMATCH` |
| ESTUDIANTE | 403 `ACCESS_DENIED` |
| No existe | 404 `LOAN_NOT_FOUND` |
| Estado no válido o cambio simultáneo | 409 `LOAN_NOT_DELIVERED`, `CONCURRENT_MODIFICATION` |

**Frontend**
- `return-row.component.ts`: cantidades `return-damaged-{loanId}-{equipmentId}` y `return-lost-{loanId}-{equipmentId}`, y una observación por condición: `return-notes-damaged-...` y `return-notes-lost-...`. Se conserva `return-notes-...` para "con desperfectos", que ya usan los E2E. Etiquetas "Dañado" y "Perdido".
- La confirmación avisa de que esas unidades se restan del inventario.
- Aviso `return-affected-{loanId}` con filas `return-affected-loan-{id}` (estudiante, fechas, cantidad), sin acción de rechazo.
- `search.component.ts`: `stateOf` devuelve `unavailable` si `totalUnits === 0`.

**Criterios a probar**

| # | Criterio (escenarios de HU-05d) | Nivel |
|---|---|---|
| 1 | 1 y 2: total de 5 a 3; mixta de 5 a 4 con 4 disponibles | IT, E2E |
| 2 | 3: sin observación, mensaje exacto y nada cambia | Unitaria, IT, E2E |
| 3 | 4: total 0 y "No disponible" en catálogo e inventario | IT, E2E |
| 4 | 5: aviso con el APROBADO afectado, sin rechazo | IT, E2E |
| 5 | 6: ESTUDIANTE recibe 403 | IT |
| 6 | Un APROBADO con plazo vencido no se lista como afectado | IT |
| 7 | Dos devoluciones simultáneas del mismo equipo restan ambas | IT de concurrencia |

**Pruebas actuales que cambian por diseño:** `BT/loans/LoanReturnIT.java` (hacia la línea 334), `BT/loans/domain/ReturnConditionTest.java` y CA9 de `e2e/tests/devolver-equipos.spec.ts`. Deben conservar el rechazo de "DAÑADO" y "bueno".

### 2.7 PLAB-23: baja de equipo

**API:** `DELETE /api/equipment/{id}` (ENCARGADO, ADMIN). Es una baja lógica.

| Respuesta | Caso |
|---|---|
| 200 `EquipmentRetirementResponse {id, rejectedLoanIds}` | Baja correcta |
| 403 `ACCESS_DENIED` | ESTUDIANTE |
| 404 `EQUIPMENT_NOT_FOUND` | No existe o ya está de baja |
| 409 `EQUIPMENT_HAS_ACTIVE_LOANS` | APROBADO vigente, ENTREGADO o VENCIDO |
| 409 `CONCURRENT_MODIFICATION` | Carrera con otra operación |

**Backend:** `EquipmentService.retire(id, actor)`, una transacción:
1. `usage.lockLoansForRetirement(id)`: bloquea por `id` los SOLICITADO del equipo y devuelve sus ids.
2. Bloquea el equipo con `findActiveByIdForUpdate` y toma el instante.
3. `usage.hasActiveLoans(id)`: si hay, 409. Un APROBADO con plazo vencido no cuenta (A-12); su tarea lo cierra después.
4. Si hay SOLICITADO que no estaban en el paso 1 (se crearon entre ambos bloqueos), 409 `CONCURRENT_MODIFICATION`. No se bloquean en ese punto, porque invertiría el orden `loans`, `equipment`.
5. `usage.rejectPendingRequests(id, actorId)` rechaza la solicitud completa:
   - Inicio hoy o futuro: `EQUIPO_DADO_DE_BAJA`, con el encargado como actor.
   - Inicio ya pasado: `SIN_RESOLVER_A_TIEMPO`, con actor nulo y su alerta. Lo exige `chk_loans_closure_timing` y lo define S-7. No se incluye en `rejectedLoanIds`.
6. `equipment.softDelete(clock)`.

Además:
- Los tres métodos nuevos los define `catalog.api.EquipmentUsageService` y los implementa `loans`, con consultas en `LoanRetirementRepository`.
- `EquipmentService` pasa a recibir `Clock`.
- La caché `equipmentSummaries` está declarada, pero ningún método la usa; no hay nada que invalidar. Si alguien la activa, `retire`, `update` y la resta de 2.6 deben llevar `@CacheEvict`.
- No se avisa al estudiante por esta baja (S-7): ve el motivo en "Mis solicitudes".

**Frontend** (`inventory.component.ts`): botón "Dar de baja" con confirmación en la fila, que advierte del rechazo de las solicitudes pendientes. `data-testid`: `inventory-retire-{id}`, `inventory-retire-confirm-{id}`, `inventory-retire-cancel-{id}`, `inventory-retire-error-{id}`; el resultado usa `inventory-notice` con el número de solicitudes rechazadas. Mostrar también "No disponible" con total 0 (RN-05d.3).

**Criterios a probar**

| # | Criterio (escenarios de HU-02b) | Nivel |
|---|---|---|
| 1 | 1: desaparece del catálogo y del inventario; los DEVUELTO siguen existiendo | IT, E2E |
| 2 | 2: con ENTREGADO, APROBADO vigente o VENCIDO, "El equipo tiene préstamos activos" | IT, E2E |
| 3 | 3: la SOLICITADO pasa a RECHAZADO "Equipo dado de baja", completa aunque tenga varios equipos | IT, E2E |
| 4 | 4 y 5: solicitar uno de baja, "Equipo no disponible" y no se crea nada | IT |
| 5 | 6: ESTUDIANTE recibe 403 y no ve el botón | IT, E2E |
| 6 | SOLICITADO con inicio pasado queda "Sin resolver a tiempo" | IT |
| 7 | APROBADO con plazo vencido no bloquea y luego se cierra "No recogido" | IT |
| 8 | Baja simultánea con una solicitud o una aprobación: nunca queda un equipo de baja con un préstamo vivo | IT de concurrencia |

### 2.8 PLAB-25: datos de demostración
1. Ejecutar la siembra completa en una transacción.
2. Localizar cuentas y equipos con `UserDirectoryService` (por correo) y `EquipmentCatalogService` (por código). Son métodos nuevos de solo lectura en `auth.api` y `catalog.api`.
3. Conservar la inserción directa de préstamos con JDBC, que solo toca tablas de `loans`. El ADR dice "por los repositorios de `loans`"; se acepta JDBC porque las entidades impiden construir estados pasados.
4. Añadir 3 préstamos históricos: SIN_RESOLVER_A_TIEMPO (`estudiante1`), EQUIPO_DADO_DE_BAJA (`estudiante2`) y DEVUELTO con DANADO y PERDIDO (`estudiante3`). No cambian los préstamos en curso.
   - El de baja necesita un noveno equipo de ejemplo ya dado de baja en `R__demo_catalog.sql`, insertado con `deleted_at`. `BT/catalog/CatalogMigrationIT.java` exige hoy 8 equipos `DEMO-%` (líneas 188, 208 y 244): hay que ajustarlo a 9, de los que 8 están activos.
   - Los daños históricos no restan del total: el catálogo ya se siembra con las unidades útiles.
5. Alertas: publicar `LoanStatusChangedEvent` para los cierres NO_RECOGIDO y SIN_RESOLVER_A_TIEMPO dentro de la misma transacción. El oyente las crea y `loans` sigue sin depender de `notifications`.
6. Plazo de `approvedToday` con `PickupDeadlinePolicy` (ver C-2).
7. Actualizar la tabla de cuentas del readme 0.4 y ejecutar la skill `verificar-seed-demo`.

**Criterios a probar (`DemoLoansSeederIT`):** los datos cumplen todos los CHECK; dos ejecuciones no duplican; un fallo a medias no deja nada; hay al menos un préstamo por estado y ningún estudiante pasa de 3 en curso; lo retenido no supera el total; `prod` sin `demo` no siembra; `daily-review` recién sembrado no cierra nada.

---

## 3. Orden y paralelización

### 3.1 Fases

| Fase | Trabajo | Agente | Depende de |
|---|---|---|---|
| 0 | V6 y `NotificationsMigrationIT` | `database-engineer` | Ninguna |
| 1 | **Pista A**: PLAB-16 | `backend-developer`, `frontend-developer` | Fase 0 |
| 1 | **Pista B**: PLAB-19 y luego PLAB-24 | `backend-developer` | Ninguna para el código; A para probar alertas |
| 1 | **Pista C**: PLAB-22 | `backend-developer`, `frontend-developer` | Ninguna |
| 1 | **Pista D**: PLAB-23 | `backend-developer`, `frontend-developer` | Ninguna |
| 1 | PLAB-18: verificación | `qa-tester` | Ninguna |
| 2 | Integración: fusionar A, B, C y D; pruebas cruzadas de alertas y tareas | `qa-tester` | Fase 1 |
| 3 | PLAB-25 | `backend-developer` | Fase 2 |
| 4 | **OpenAPI, un solo agente**: esquema `cronSecret`, `API_VERSION` de 0.8.0 a 0.9.0 y regeneración de `docs/api/openapi.yaml` | `backend-developer` | Fase 3 |
| 5 | E2E completo; después readme, ADR y diagramas; revisión final | `qa-tester`, `docs-writer`, `code-reviewer` | Fase 4 |

- **Aislamiento:** cada pista trabaja en su propio `git worktree` y rama. En un mismo directorio, una pista que no compila detiene a las demás.
- `OpenApiContractIT` fallará en las ramas de la fase 1 y es lo esperado. Ninguna pista regenera el contrato ni desactiva la prueba; vuelve a verde en la fase 4.
- Si solo hay un agente: PLAB-16, 19, 24, 22, 23, 25.

### 3.2 Propietario único de cada archivo compartido

| Archivo | Dueño | Los demás |
|---|---|---|
| `db/migration/**` | `database-engineer` | No tocar |
| `auth/api/UserDirectoryService` y su implementación | A; en la fase 3, PLAB-25 | No tocar |
| `auth/security/SecurityConfig`, `shared/config/PrestaLabProperties`, `application*.yml`, `BT/support/AbstractMySqlIT`, `vercel.json` | B | No tocar |
| `catalog/api/EquipmentCatalogService`, su implementación y `EquipmentRepository` | C; en la fase 3, PLAB-25 | D usa la consulta de bloqueo que ya existe |
| `catalog/dto/EquipmentAvailabilityResponse` y `EquipmentMapper` | C | No tocar |
| `catalog/api/EquipmentUsageService` y su implementación, `EquipmentService`, `EquipmentController` | D | No tocar |
| `loans/repository/LoanRepository`, `loans/service/LoanTransitionService`, `loans/entity/Loan` | **Nadie** | Usar repositorios propios |
| `loans/controller/LoanController`, `loans/service/LoanReturnService` | C | No tocar |
| `shared/config/OpenApiConfig`, `docs/api/openapi.yaml` | Fase 4 | No tocar |
| `F/app.routes.ts`, `F/core/**`, `F/shared/ui/icon/**` | A | No tocar |
| `F/features/loans/**`, `F/features/catalog/search.component.ts` | C | No tocar |
| `F/features/catalog/inventory.component.ts`, `equipment-api.service.ts` | D | No tocar |
| `F/features/catalog/models/equipment.models.ts` | C | D declara `EquipmentRetirementResponse` en un archivo nuevo de `models/` |
| `e2e/pages/app-shell.page.ts` / `returns.page.ts` / `inventory.page.ts` | A / C / D | No tocar |
| `e2e/support/jobs.ts` (nuevo), `.github/workflows/e2e.yml` | B | A lo usa en la fase 2 |
| `e2e/support/{sql,loan-flow,clock}.ts` | Nadie en la fase 1 | Ajustes en la fase 2 |
| `readme.md`, `docs/diagrams/**`, `docs/adr/**` | Fase 5 | No tocar |

**Dato compartido en tiempo de ejecución:** los E2E que disparan una tarea cierran todo lo vencido de la base, incluidos datos de otros specs. Hoy no hay conflicto porque Playwright usa `workers: 1` y cada spec crea lo suyo. No subir ese valor.

---

## 4. Checklist arquitectónica (por historia)

**Módulos y capas**
- [ ] `ArchitectureTest` en verde, sin excepciones nuevas.
- [ ] Entre módulos solo se importa `api/` (y `api/event`). `loans` no importa `notifications`; `shared` no importa ningún módulo.
- [ ] Los controllers no usan repositorios ni entidades. `job` y `event` delegan en un `*Service`.
- [ ] Ninguna consulta SQL o JPQL lee tablas de otro módulo (revisión manual: ArchUnit no lo ve).

**Contrato**
- [ ] DTO como `record` `*Request` / `*Response`; ninguna entidad expuesta; mapeo con MapStruct.
- [ ] Forma en el DTO (Bean Validation), negocio en el servicio.
- [ ] Errores en `ProblemDetail` con un `ErrorCode` existente y el texto exacto de la historia.
- [ ] Cada endpoint con `@Operation`, `@Tag`, respuestas de error y `@PreAuthorize` (excepto `InternalJobController`).
- [ ] Listados paginados (20, máximo 50) y sin N+1.

**Datos y concurrencia**
- [ ] Sin `DELETE FROM`, `TRUNCATE`, `DROP` ni `repository.delete*`. La baja usa `deleted_at`.
- [ ] Cambios de esquema solo en V6 (o V7 coordinada).
- [ ] Orden de bloqueo `users`, `loans`, `equipment`; instante leído después de bloquear.
- [ ] Todo cambio de estado por `commitTransition`, con historial y evento.
- [ ] Sin `now()` sin `Clock`; pruebas con reloj fijo.
- [ ] Sin caché sobre disponibilidad, préstamos ni alertas.

**Tareas y seguridad**
- [ ] Idempotentes, una transacción por préstamo, un fallo no detiene el resto.
- [ ] Secreto en tiempo constante, denegado si falta la configuración, nunca en logs.
- [ ] `scheduling-enabled=false` en IT y E2E.

**Frontend y pruebas**
- [ ] Sin `any` ni `console.log`; URL con `environment.apiUrl`; archivos en kebab-case.
- [ ] `data-testid` de este plan; sin nuevos `nav-*`.
- [ ] Una prueba por criterio de la sección 2 y evidencias E2E en `docs/testing/playwright/<funcionalidad>/`.
- [ ] `OpenApiContractIT` en verde desde la fase 4.

---

## 5. Tareas en Vercel (cron)

Cambio en `vercel.json` (pista B), en la raíz, junto a `services` y `rewrites`, que no cambian:

```json
"crons": [
  { "path": "/api/internal/jobs/daily", "schedule": "5 5 * * *" }
]
```

- El cron de Vercel usa UTC: 05:05 UTC son las 00:05 en Bogotá, que no tiene horario de verano.
- Es la única entrada (D-27). `readme.md` (hacia la línea 838) menciona `/daily-review`: prevalece el ADR y se corrige en la fase 5.
- La petición entra por la reescritura `/api/(.*)` hacia el servicio `backend`.
- `CRON_SECRET` debe existir en las variables de Vercel. Vercel la envía como `Authorization: Bearer <valor>`.
- No se añade entrada para `pickup-expiration`: necesita una por minuto (ver 2.5).

**Por verificar antes de desplegar** (de conocimiento general, no contrastado con la documentación actual):

| # | Punto | Si no se cumple |
|---|---|---|
| 1 | `crons` en la raíz es compatible con `services` en contenedor | Consultar la documentación de Vercel; mientras, `@Scheduled` y las lecturas A-12 mantienen las reglas |
| 2 | El plan admite un cron diario. En Hobby la hora puede ser imprecisa dentro de la franja | Sin impacto si se retrasa: sigue siendo después de medianoche en Bogotá |
| 3 | El cron solo corre en el despliegue de producción | Probar en vista previa con `curl` |
| 4 | El arranque en frío (20 a 30 s según el readme) cabe en el tiempo máximo del cron | El siguiente ciclo procesa lo pendiente |

**Limitación del entorno actual:** con `EMBEDDED_DB=true` la base se recrea en cada arranque en frío. Si el cron despierta un contenedor nuevo, encuentra datos recién sembrados y no cierra nada. El cron solo aporta valor real con una base persistente.

**Comprobación tras desplegar:** sin cabecera, 401 `INVALID_CRON_SECRET`; con el secreto, 204; nombre desconocido con el secreto, 404. Actualizar también la skill `desplegar-vercel`, que da el cron por no configurado.

---

## 6. Decisiones que necesita el usuario

Ninguna bloquea: si no hay respuesta, se aplica la recomendación.

| Id | Tema | Recomendación por defecto |
|---|---|---|
| **C-1** | El ADR 2.8 pide sembrar préstamos en `dev` y `demo`; el código solo en `demo`. Con `dev`, las pruebas de integración y los E2E (que usan `dev`) recibirían esos préstamos | Mantener solo `demo` y ajustar el ADR. En local, `SPRING_PROFILES_ACTIVE=dev,demo` |
| **C-2** | El APROBADO de demostración para hoy vence mañana a las 10:00, algo que la regla real no permite. Con la regla, quien evalúa tiene unas 2 horas de servicio desde el arranque para probar la entrega | Aplicar la regla: aprobado en el momento del arranque si es horario de servicio, ayer si es antes de las 8:00, u hoy a las 5:00 PM si es después |
| **C-3** | RN-05a.8 permite rechazar a mano una SOLICITADO con inicio pasado; la base y el código responden 409 `LOAN_NOT_PENDING` | Mantener el código y corregir la historia: el sistema la cierra solo a las 00:05 |
| **C-4** | "Afectado" en RN-05d.4: ¿un préstamo que por sí solo supera el nuevo total, o también varios que lo superan sumados? | Solo el individual, como dice el texto. Los demás los frena la entrega con "Unidades insuficientes" |
| **C-5** | El estudiante no recibe alerta cuando su solicitud se rechaza por baja del equipo o a mano | Sin alerta: ninguna regla la pide. Ve el motivo en "Mis solicitudes" |
| **C-6** | Nadie pasa a VENCIDO automáticamente (SH-02). El readme 0.4 promete a `estudiante3` "ver la alerta de vencido", que no existirá | Dejar SH-02 fuera y corregir el texto del readme |
| **C-7** | Mensaje al entregar fuera de horario (P-E2-4), aún provisional | Mantener "El servicio inicia a las 8:00 AM" |

**Contradicciones con el ADR, resumen:** solo PLAB-25 (perfil, plazo y lectura de tablas ajenas; las dos últimas se corrigen) y dos ajustes menores aceptados: la firma de `decreaseTotalUnits` con varios equipos (2.6) y `DailyLoanReviewJob` sin VENCIDO hasta SH-02 (2.4). Las demás historias no lo contradicen.
