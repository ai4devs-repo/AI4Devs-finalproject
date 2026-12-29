# Entrega 2 · Plan técnico de la Oleada 1

- **Autor:** subagente `arquitecto-sw`. **Fecha:** 2026-12-27. **Rama:** `feature/entrega-2-AFRC`.
- **Complementa** `docs/plans/entrega-2-priorizacion.md` (product-owner), **sin modificarlo**: el orden, el alcance y los puntos siguen siendo los de ese documento. Aquí se valida la parte técnica, se asigna un agente a cada subtarea y se fija lo mínimo para empezar.
- **Fuentes:** `CLAUDE.md`, ADR `docs/adr/0001-arquitectura.md` (rev. 7f), `docs/tickets-trabajo-jira.md`, `docs/plans/tickets-jira-propuesta.md`, `docs/historias-de-usuario.md`, `docs/api/openapi.yaml` (contrato de diseño v1.1.0), sección 3 de `readme.md`, `.claude/agents/*.md`, `.claude/hooks/check-conventions.sh` y `.claude/skills/implementar-historia/SKILL.md`.
- **Estado de partida:** `backend/`, `frontend/` y `e2e/` vacíos (solo `.gitkeep`). No hay `.github/workflows/ci.yml` ni `docker-compose.yml`.

---

## 0. Resumen

1. **El orden de la Oleada 1 es válido** (PLAB-9 → 10 → 11 → 12 → 13 → 14 → 15 → 17 → 20 → 21). No hay que reordenar historias. Sí hay que **adelantar o precisar 9 puntos técnicos** (sección 1.2), porque, si no, aparecen bloqueos a mitad de la oleada.
2. **Bloqueante antes de PLAB-10:** `docs/api/openapi.yaml` es hoy el **contrato de diseño completo escrito a mano** (29 rutas). `OpenApiContractIT` compara ese archivo con el OpenAPI que genera springdoc, así que fallaría desde el primer commit. Se propone separar el contrato objetivo del contrato generado (P-E2-1).
3. **Bloqueante para todos los E2E del ciclo:** el horario de 8:00 a 17:00 exige un **reloj controlable en el backend y en el navegador**. Con `Clock.fixed` solo se cubren las pruebas unitarias. Se añade un perfil `e2e` con reloj desplazado (P-E2-3) en PLAB-41.
4. **Paralelismo:** dentro de cada historia, DB va primero. BACK y FRONT trabajan en paralelo una vez acordado el contrato de la historia (sección 3.2), y TEST cierra la historia. Entre historias, el carril DB va una historia por delante (las migraciones siguen siendo secuenciales).
5. **Arranque recomendado:** PLAB-9. Empiezan a la vez PLAB-38 (`backend-developer`) y PLAB-39 (`frontend-developer`); después va PLAB-40 (`qa-tester`). PLAB-41 empieza en cuanto se fusione PLAB-38, sin esperar a PLAB-40.

---

## 1. Validación del orden y de las dependencias

### 1.1 Veredicto por historia

| Orden | Clave | Dependencias declaradas | Veredicto | Comentario técnico |
|---|---|---|---|---|
| 1 | PLAB-9 | Ninguna | Correcto | BACK y FRONT son independientes. TEST (CI) necesita los dos proyectos. |
| 2 | PLAB-10 | PLAB-9 | Correcto, con ajustes | PLAB-41 solo necesita PLAB-38 y PLAB-42 solo PLAB-39. Hay que resolver P-E2-1 (OpenAPI) y añadir el reloj `e2e`, la auditoría con `Clock` y el esqueleto de seguridad (ajustes A-1 a A-3). |
| 3 | PLAB-11 | PLAB-9, PLAB-10 | Correcto | El limitador de registro por IP (R-21) debe poder configurarse en `e2e` (A-7). |
| 4 | PLAB-12 | PLAB-10, PLAB-11 | Correcto, con ajuste | Falta decidir qué pasa con un segundo inicio de sesión antes de SH-10, porque el índice único `uk_refresh_tokens_active_user` ya existe desde PLAB-48 (A-4, P-E2-2). |
| 5 | PLAB-13 | PLAB-12 | Correcto, con ajuste | El escenario 4 (unidades comprometidas) necesita préstamos APROBADO, que no existen hasta PLAB-56. Su prueba de integración pasa a PLAB-59 (A-5). |
| 6 | PLAB-14 | PLAB-13 | Correcto | Crear el esquema completo de préstamos en PLAB-56 es la decisión correcta (evita `ALTER` en tres historias). Además, se exige que PLAB-57 implemente también `committedUnits` real (A-5). |
| 7 | PLAB-15 | PLAB-14 | Correcto, con ajuste | Introduce los contratos `auth.api.UserDirectoryService` y `catalog.api.EquipmentCatalogService`, que nadie tiene asignados (A-6). `STUDENT_BLOCKED`, `OVERDUE_LOAN_PENDING`, `blockedUntil` y `hasOverdueLoan` quedan fuera (SH-03) (A-8). |
| 8 | PLAB-17 | PLAB-15 | Correcto | `ServiceCalendar`, `PickupDeadlinePolicy` y la retención "como si se aprobara ahora" son lógica pura de `loans.domain`, así que pueden empezar antes, durante PLAB-15 (A-9). |
| 9 | PLAB-20 | PLAB-17 | Correcto, con hueco de historia | Hay un hueco: la entrega fuera del horario de servicio pero dentro del plazo (de 17:01 a 7:59) no tiene mensaje definido (P-E2-4). Los escenarios 5 y 12 se prueban con datos preparados, porque PLAB-24 y PLAB-22 todavía no existen. |
| 10 | PLAB-21 | PLAB-20 | Correcto, con ajuste | Rechazar DAÑADO y PERDIDO sin inventar códigos de error (A-10, P-E2-6). El escenario 5b (VENCIDO) se prueba con datos preparados (RN-05c.7). |

### 1.2 Ajustes técnicos (dependencias que faltan o hay que precisar)

| ID | Ajuste | Subtarea que lo absorbe | Motivo |
|---|---|---|---|
| A-1 | **Contrato OpenAPI:** el contrato de diseño pasa a `docs/api/openapi-diseno.yaml` (se mueve sin cambios, como contrato objetivo) y `docs/api/openapi.yaml` pasa a ser el contrato **generado**, que crece historia a historia (`./mvnw verify -Pintegration -Dopenapi.update=true`). | PLAB-41 (mover y regenerar), PLAB-43 (`OpenApiContractIT`) | Si no se hace, `OpenApiContractIT` falla desde el inicio. Además, el hook exige que los DTO terminen en `*Request`/`*Response`, así que algunos nombres de esquema del diseño (`LoanReturnLine`, `LoanStatusHistoryEntry`, `*Page`) no pueden salir tal cual de springdoc. Lo que se acuerda es la **forma JSON**, no el nombre del esquema. D-21 y P-5 se mantienen: `openapi.yaml` sigue siendo el contrato versionado. Requiere confirmación (P-E2-1). |
| A-2 | **Reloj controlable** de extremo a extremo: perfil `e2e` (siempre junto a `dev`) con la propiedad `prestalab.clock.fixed-start` (instante ISO-8601). El bean `Clock` pasa a ser `Clock.offset(Clock.system(zona), desplazamiento)`, de modo que el tiempo avanza a partir de ese instante. El arranque falla si la propiedad está definida con el perfil `prod`. El `JwtTimestampValidator` del decodificador recibe **el mismo `Clock`**, porque si no los tokens emitidos con el reloj desplazado parecerían vencidos o futuros. Playwright fija el reloj del navegador con `page.clock.install({ time })` y el mismo instante. | PLAB-41 (bean y propiedad), PLAB-49 (validador JWT), PLAB-43 (soporte en `e2e/support`) | La aprobación (de 8:00 a 17:00), la entrega (desde las 8:00 del día de inicio y dentro del plazo) y "inicio no anterior a hoy" dependen de la hora real. En la CI (UTC) el E2E `ciclo-prestamo` sería aleatorio. Requiere confirmación (P-E2-3). |
| A-3 | **Auditoría con `Clock`:** `BaseEntity` con `@CreatedDate`/`@LastModifiedDate` de Spring Data y un `DateTimeProvider` basado en el `Clock`. Todo instante de negocio (`approved_at`, `delivered_at`, `changed_at`, `refresh_tokens.created_at`) sale del `Clock`. Las consultas reciben `:today`/`:now` como parámetro y nunca usan `CURRENT_DATE` ni `NOW()`. | PLAB-41 | `chk_refresh_tokens_expiry` (`session_expires_at > created_at`) y la coherencia de `loans.created_at` con el resto de instantes fallarían con el reloj desplazado si `created_at` lo pusiera MySQL. |
| A-3b | **Esqueleto de seguridad en H0:** PLAB-41 añade `spring-boot-starter-security` y crea `co.prestalab.auth.security.SecurityConfig`. Es un esqueleto sin estado y con CSRF desactivado. Rutas públicas: `/api/auth/register`, `/login`, `/refresh` y `/logout`, `/api/actuator/health` y `/api/docs/**`. Todo lo demás exige `authenticated()`. Usa el entry point y el manejador de acceso denegado con `ProblemDetail` de `shared`. PLAB-49 le añade el resource server JWT. | PLAB-41, PLAB-49 | Sin esto, la autoconfiguración de Spring Security protege `/api/docs` con autenticación básica y la prueba de humo de PLAB-43 falla. `shared` no puede contener `SecurityConfig` (ADR 1.1). |
| A-4 | **Segundo inicio de sesión antes de SH-10:** en PLAB-49, un inicio de sesión correcto con otra sesión vigente revoca la anterior con `revoke_reason = REPLACED` en la misma transacción. La sesión desplazada recibe `SESSION_REPLACED`. SH-10 (PLAB-28) añadirá después el 409 `ACTIVE_SESSION_EXISTS` con confirmación. | PLAB-49, PLAB-51 | El índice único de sesión activa existe desde PLAB-48. Sin esta regla, un segundo inicio de sesión daría 409 `DATA_CONFLICT`, y los E2E que comparten cuenta (ENCARGADO) fallarían. Requiere confirmación (P-E2-2). |
| A-5 | **Unidades comprometidas:** en PLAB-53, `EquipmentUsageServiceImpl` (en `loans`) devuelve 0 mientras no existan préstamos. PLAB-57 implementa `retainedUnits` **y** `committedUnits` reales con la misma `RetentionRange`. El escenario 4 de HU-02a se cubre en PLAB-55 con una prueba unitaria (servicio simulado que devuelve 3), y su prueba de integración pasa a PLAB-59. | PLAB-53, PLAB-55, PLAB-57, PLAB-59 | Así PLAB-13 se puede cerrar sin esperar al esquema de préstamos y la historia queda completa al cerrar PLAB-14. |
| A-6 | **Contratos entre módulos** (ADR 1.4): `auth.api.UserDirectoryService` (`lockStudentForUpdate` y `findSummaries` para el nombre del titular y `changedBy`) y `catalog.api.EquipmentCatalogService` (`lockForShare`, `lockForUpdate` y `findSummaries`) se crean en PLAB-60. `catalog.api.EquipmentUsageService` se crea en PLAB-53. | PLAB-53, PLAB-60 | Ningún ticket los nombra y PLAB-60, PLAB-67 y PLAB-75 los necesitan. |
| A-7 | **Datos de E2E sin borrado físico:** cada ejecución crea su propio estudiante (correo `e2e.<marca-de-tiempo>@institucion.edu`, sin `+`) y su propio equipo (alta por la API como ENCARGADO con un código único). Los ENCARGADO salen del `DemoAccountsSeeder` (perfil `dev`). En la CI, `SEED_PASSWORD` se **genera en cada ejecución** y se pasa al backend y a Playwright, así que no hace falta ningún secreto de GitHub. El limitador de registro por IP (R-21) es configurable y se relaja en `e2e`. | PLAB-40, PLAB-43, PLAB-45, PLAB-47 | No se pueden borrar filas, así que un E2E que se repite sobre el mismo volumen de MySQL acumula préstamos: llegaría al límite de 3 o dejaría unidades retenidas si una ejecución falla a mitad. |
| A-8 | **Alcance de HU-04 sin SH-03:** `LoanEligibilityResponse` sale en la Oleada 1 solo con `inProgressCount` y `limit`. `blockedUntil` y `hasOverdueLoan` se añaden con SH-03 (versión menor, cambio aditivo). No se devuelve `hasOverdueLoan: false` cuando no se ha calculado. | PLAB-60 | Un campo con un valor falso sería peor que la ausencia del campo. El OpenAPI generado solo documenta lo implementado. |
| A-9 | **Adelantar el dominio de `loans`:** `LoanStateMachine` (en PLAB-60, con **todas** las transiciones del diagrama, incluidas VENCIDO → DEVUELTO y CANCELADO). `ServiceCalendar` y `PickupDeadlinePolicy` pueden escribirse con pruebas primero mientras se termina PLAB-61 y PLAB-62, aunque se entregan en PLAB-67. | PLAB-60, PLAB-67 | PLAB-17 es la historia de más riesgo (8 puntos, calendario y concurrencia). Son clases puras sin dependencias. |
| A-10 | **Devolución sin DAÑADO ni PERDIDO:** PLAB-78 crea `loan_item_returns` con la columna de condición admitiendo **los 4 valores** (para no hacer `ALTER` en PLAB-22). En Java, `loans.domain.ReturnCondition` tiene solo `BUENO` y `CON_DESPERFECTOS`, así que Jackson rechaza otro valor con 400 `MALFORMED_REQUEST` "La solicitud no tiene un formato válido". El FRONT no los ofrece. PLAB-22 añade los dos valores al enum (versión menor). | PLAB-78, PLAB-79, PLAB-80, PLAB-81 | No hace falta crear ningún código ni mensaje de error nuevo y el contrato generado dice la verdad en cada momento. Requiere confirmación (P-E2-6). |

### 1.3 Riesgos de la Oleada 1

| ID | Riesgo | Mitigación |
|---|---|---|
| RO-1 | El horario de 8:00 a 17:00 con `Clock` inyectable: las pruebas unitarias usan `Clock.fixed`, pero los E2E dependen de la hora real. | A-2. El E2E `ciclo-prestamo` usa `fixed-start = <hoy> 09:00 America/Bogota`, calculado por el arnés al levantar el entorno. Con aprobación a las 9:0x, el plazo de recogida llega a las 11:0x, la entrega ocurre a continuación y la devolución después, todo el mismo día. Nada de `waitForTimeout`. |
| RO-2 | Cuentas ENCARGADO: solo existen con el `DemoAccountsSeeder` (perfiles `dev`/`demo`). Si la CI o el entorno no tienen `SEED_PASSWORD`, no se crean y PLAB-55, PLAB-69, PLAB-77 y PLAB-81 no pueden ejecutarse. | A-7. PLAB-51 verifica el sembrador (idempotente, sin cuentas si falta la contraseña). PLAB-40/43 fijan en la CI `SPRING_PROFILES_ACTIVE=dev,e2e` (nunca `demo`, ADR 2.8). |
| RO-3 | Esquema de préstamos en PLAB-56: es la migración más compleja (9 `CHECK`, columna generada `effective_end_date` y el `CHECK` de transiciones del historial). Un error descubierto en PLAB-67 o PLAB-75 obligaría a crear una migración correctiva (no se puede editar una aplicada ni usar `DROP`, R-6). | La revisa `database-engineer`. Las pruebas de integración de PLAB-59 insertan préstamos en **todos** los estados (incluidos VENCIDO, CANCELADO y RECHAZADO con cada `closure_reason`) para ejercitar los `CHECK` antes de PLAB-60. `code-reviewer` revisa la migración con la sección 3 del readme al lado. |
| RO-4 | Devolución sin DAÑADO ni PERDIDO: el diseño del contrato ya incluye los 4 valores. | A-10. |
| RO-5 | Conflictos de número de migración si dos ramas crean `V<n>` en paralelo. | Un solo carril DB y secuencial. Orden esperado en 3.5. Antes de fusionar se rebasa sobre la rama de entrega y se renumera con `/crear-migracion` si hace falta. Flyway con `outOfOrder=false`. |
| RO-6 | Las definiciones de los agentes chocan con el ADR. `database-engineer.md` pide `@SQLRestriction("deleted_at IS NULL")` y `@SQLDelete` en todas las entidades, semillas `R__seed_*` en `db/migration` y actualizar `docs/modelo-datos.md`. El ADR (R-7, Anexo C, 2.8) prohíbe `@SQLRestriction` en `users` y `equipment`, hace la baja con un método de dominio, pone las semillas en `classpath:db/seed` y el diagrama en `docs/diagrams/modelo-datos.mmd`. `backend-developer.md` limita su trabajo a `backend/`, pero PLAB-38 crea `docker-compose.yml`, `vercel.json` y `.env.example` en la raíz. | El orquestador lo indica en cada delegación: **"el ADR 0001 prevalece sobre la definición del agente"** y autoriza de forma explícita los archivos de la raíz en PLAB-38. Ajustar las definiciones de los agentes es decisión del usuario (no se modifican aquí). |
| RO-7 | `qa-tester.md` aísla las pruebas de integración con `@Transactional` y rollback. Eso no sirve para las pruebas de concurrencia (PLAB-62 y PLAB-69: última unidad y límite de 3), que necesitan transacciones confirmadas en hilos distintos. | Las pruebas de concurrencia no usan rollback y trabajan con datos únicos por prueba (usuario y equipo propios). Nunca `DELETE`. |
| RO-8 | `ArchitectureTest` falla con reglas sobre paquetes que aún no existen (`notifications`, `reports`). | Reglas con `allowEmptyShould(true)` y módulos declarados en una lista. |
| RO-9 | La skill `/implementar-historia` delega en orden DB → BACK → FRONT. | El paralelismo BACK ∥ FRONT se logra lanzando los dos subagentes en el mismo paso, una vez escrito el corte del contrato en `docs/plans/PLAB-<n>.md`. Si el usuario prefiere no tocar el flujo, se mantiene secuencial y solo se pierde tiempo. |
| RO-10 | Arranque en frío y Testcontainers en la CI: los tiempos de la CI pueden crecer con `OpenApiContractIT` y las integraciones. | Un solo contexto de Spring compartido (`@SpringBootTest` con la misma configuración) y un contenedor MySQL reutilizado por clase base. |

---

## 2. Agente por subtarea y paralelismo

### 2.1 Reglas de reparto

| Agente | Hace | No hace |
|---|---|---|
| **DB** `database-engineer` | La migración `V<n>__*.sql` y la entidad JPA del módulo (Lombok, `BaseEntity`, `@Version` donde toque, sin `@SQLRestriction` en `users` ni `equipment`). Revisa la consulta nativa de retenidas de PLAB-57. Actualiza `docs/diagrams/modelo-datos.mmd` mediante `docs-writer`. | Repositorios de negocio, servicios. |
| **BACK** `backend-developer` | Repositorios, `domain`, servicios, `api`, controladores, DTO, mappers, excepciones, configuración y pruebas unitarias con JUnit 5 y Mockito. Regenera `docs/api/openapi.yaml`. En PLAB-38, los archivos de la raíz autorizados. | Migraciones. Pruebas E2E. |
| **FRONT** `frontend-developer` | `core/`, `shared/`, `features/<modulo>/`. Interfaces TypeScript con la forma JSON del contrato de la historia y pruebas de componentes y servicios. | Llamadas fuera de `environment.apiUrl`. |
| **TEST** `qa-tester` | Pruebas de integración con Testcontainers, `OpenApiContractIT`, `ArchitectureTest`, E2E headless con evidencias y la CI. | Cambiar código productivo: si encuentra un fallo, lo reporta. |

Contrato antes del paralelismo: el corte del contrato de cada historia (sección 3.2) se copia en `docs/plans/PLAB-<n>.md` (paso 3 de `/implementar-historia`). BACK y FRONT trabajan contra ese corte. FRONT usa datos simulados (`HttpTestingController` o un servicio falso) hasta que BACK esté fusionado. TEST escribe los Page Objects en paralelo y ejecuta al final.

Además, en cada historia: `code-reviewer` (solo lectura) al final y `docs-writer` para la sección 4 del readme y los diagramas que cambien.

### 2.2 Tabla de subtareas

| Subtarea | Historia | Tipo | Agente | Puede empezar cuando | En paralelo con |
|---|---|---|---|---|---|
| PLAB-38 | PLAB-9 | BACK | `backend-developer` (con autorización para `docker-compose.yml`, `vercel.json` y `.env.example` en la raíz) | Ya | PLAB-39 |
| PLAB-39 | PLAB-9 | FRONT | `frontend-developer` | Ya | PLAB-38 |
| PLAB-40 | PLAB-9 | TEST | `qa-tester` | El andamiaje de `e2e/`, ya. La CI y la prueba de humo, con PLAB-38 y PLAB-39 fusionadas. | PLAB-41 |
| PLAB-41 | PLAB-10 | BACK | `backend-developer` | PLAB-38 | PLAB-40, PLAB-42 |
| PLAB-42 | PLAB-10 | FRONT | `frontend-developer` | PLAB-39 (modelos `ProblemDetail` y `PageResponse` ya fijados en 3.3) | PLAB-41 |
| PLAB-43 | PLAB-10 | TEST | `qa-tester` | PLAB-41 y PLAB-42 | PLAB-44 |
| PLAB-44 | PLAB-11 | DB | `database-engineer` | PLAB-41 (Flyway y `BaseEntity`) | PLAB-43, PLAB-46 |
| PLAB-45 | PLAB-11 | BACK | `backend-developer` | PLAB-44 | PLAB-46, PLAB-48 |
| PLAB-46 | PLAB-11 | FRONT | `frontend-developer` | PLAB-42 y el contrato de registro | PLAB-44, PLAB-45 |
| PLAB-47 | PLAB-11 | TEST | `qa-tester` | PLAB-45 y PLAB-46 | PLAB-48, PLAB-49 |
| PLAB-48 | PLAB-12 | DB | `database-engineer` | PLAB-44 fusionada | PLAB-45, PLAB-46, PLAB-47 |
| PLAB-49 | PLAB-12 | BACK | `backend-developer` | PLAB-45 y PLAB-48 | PLAB-50, PLAB-52 |
| PLAB-50 | PLAB-12 | FRONT | `frontend-developer` | PLAB-42 y el contrato de autenticación (puede empezar durante PLAB-46) | PLAB-49 |
| PLAB-51 | PLAB-12 | TEST | `qa-tester` | PLAB-49 y PLAB-50 | PLAB-53, PLAB-54 |
| PLAB-52 | PLAB-13 | DB | `database-engineer` | PLAB-48 fusionada | PLAB-49, PLAB-50, PLAB-51 |
| PLAB-53 | PLAB-13 | BACK | `backend-developer` | PLAB-49 (roles) y PLAB-52 | PLAB-54, PLAB-56 |
| PLAB-54 | PLAB-13 | FRONT | `frontend-developer` | PLAB-50 (`roleGuard`) y el contrato del catálogo | PLAB-53 |
| PLAB-55 | PLAB-13 | TEST | `qa-tester` | PLAB-53 y PLAB-54 (el E2E necesita el sembrador de PLAB-49) | PLAB-56, PLAB-57 |
| PLAB-56 | PLAB-14 | DB | `database-engineer` | PLAB-52 fusionada | PLAB-53, PLAB-54, PLAB-55 |
| PLAB-57 | PLAB-14 | BACK | `backend-developer` (la consulta nativa de retenidas la revisa `database-engineer`) | PLAB-53 y PLAB-56 | PLAB-58 |
| PLAB-58 | PLAB-14 | FRONT | `frontend-developer` | PLAB-42 y el contrato de búsqueda (puede empezar durante PLAB-54) | PLAB-57 |
| PLAB-59 | PLAB-14 | TEST | `qa-tester` | PLAB-57 y PLAB-58. Incluye el escenario 4 de HU-02a (A-5) | PLAB-60 |
| PLAB-60 | PLAB-15 | BACK | `backend-developer` | PLAB-57 | PLAB-61, PLAB-78 |
| PLAB-61 | PLAB-15 | FRONT | `frontend-developer` | PLAB-58 (el carrito parte de los resultados) y el contrato de préstamos | PLAB-60 |
| PLAB-62 | PLAB-15 | TEST | `qa-tester` | PLAB-60 y PLAB-61 | PLAB-67 (dominio) |
| PLAB-67 | PLAB-17 | BACK | `backend-developer` | PLAB-60 (`LoanTransitionService`). El dominio puede empezar antes (A-9). | PLAB-68 |
| PLAB-68 | PLAB-17 | FRONT | `frontend-developer` | El contrato de la bandeja (puede empezar durante PLAB-61) | PLAB-67 |
| PLAB-69 | PLAB-17 | TEST | `qa-tester` | PLAB-67 y PLAB-68 | PLAB-75, PLAB-76 |
| PLAB-75 | PLAB-20 | BACK | `backend-developer` | PLAB-67 | PLAB-76 |
| PLAB-76 | PLAB-20 | FRONT | `frontend-developer` | PLAB-68 (la bandeja) | PLAB-75 |
| PLAB-77 | PLAB-20 | TEST | `qa-tester` | PLAB-75 y PLAB-76 | PLAB-79, PLAB-80 |
| PLAB-78 | PLAB-21 | DB | `database-engineer` | PLAB-56 fusionada (puede hacerse durante el sprint 2 o 3) | PLAB-60 a PLAB-77 |
| PLAB-79 | PLAB-21 | BACK | `backend-developer` | PLAB-75 y PLAB-78 | PLAB-80 |
| PLAB-80 | PLAB-21 | FRONT | `frontend-developer` | PLAB-76 | PLAB-79 |
| PLAB-81 | PLAB-21 | TEST | `qa-tester` | PLAB-79 y PLAB-80. **Cierra el E2E `ciclo-prestamo` completo.** | — |

### 2.3 Carriles por sprint

```text
Sprint 1  DB    :                PLAB-44 ── PLAB-48 ── PLAB-52
          BACK  : PLAB-38 ─ PLAB-41 ─ PLAB-45 ─ PLAB-49
          FRONT : PLAB-39 ─ PLAB-42 ─ PLAB-46 ─ PLAB-50
          TEST  :   PLAB-40 ─── PLAB-43 ─ PLAB-47 ─ PLAB-51
Sprint 2  DB    : PLAB-56 ─────────────────── PLAB-78
          BACK  : PLAB-53 ─ PLAB-57 ─ PLAB-60 (+ dominio de PLAB-67)
          FRONT : PLAB-54 ─ PLAB-58 ─ PLAB-61
          TEST  :   PLAB-55 ─ PLAB-59 ─ PLAB-62
Sprint 3  BACK  : PLAB-67 ─ PLAB-75 ─ PLAB-79
          FRONT : PLAB-68 ─ PLAB-76 ─ PLAB-80
          TEST  :   PLAB-69 ─ PLAB-77 ─ PLAB-81 (ciclo-prestamo en verde)
```

El carril DB va una historia por delante y siempre en serie. BACK y FRONT van en paralelo dentro de cada historia. TEST cierra cada historia y prepara los Page Objects de la siguiente.

---

## 3. Lo que fija el arquitecto antes de empezar

### 3.1 Estructura de paquetes (Oleada 1)

Aplica el ADR 1.2. Solo se crean los paquetes que se usan; `notifications` y `reports` no existen todavía.

```text
backend/src/main/java/co/prestalab/
├── PrestaLabApplication.java
├── shared/
│   ├── config/      ClockConfig (Clock de America/Bogota; offset con prestalab.clock.fixed-start solo en e2e),
│   │                PrestaLabProperties (time-zone, service-hours.start/end, clock.fixed-start),
│   │                JpaAuditingConfig (DateTimeProvider con Clock), CacheConfig, CacheNames,
│   │                OpenApiConfig (OpenApiCustomizer común: 401/403/500 y bearerAuth), JacksonConfig, SharedMapperConfig
│   ├── dto/         PageResponse
│   ├── entity/      BaseEntity (id, createdAt, updatedAt, deletedAt)
│   ├── exception/   BusinessException, BadRequestException, UnauthorizedException, ForbiddenOperationException,
│   │                ResourceNotFoundException, TooManyRequestsException, ConflictException,
│   │                ConcurrentModificationException, ErrorCode, GlobalExceptionHandler, ProblemDetailFactory
│   ├── security/    AuthenticatedUser, Role, ProblemDetailAuthenticationEntryPoint, ProblemDetailAccessDeniedHandler
│   ├── validation/  ValidDateRange, DateRangeValidator (recibe el Clock)
│   └── web/         RequestTraceFilter, PageableConfig (máximo 50, ordenación por lista blanca)
├── auth/
│   ├── api/         UserDirectoryService, UserSummaryView, StudentLockSnapshot            (PLAB-60)
│   ├── controller/  AuthController
│   ├── dto/         RegisterRequest, LoginRequest, AuthResponse, UserResponse
│   ├── entity/      User, RefreshToken
│   ├── exception/   EmailAlreadyRegisteredException, InvalidCredentialsException, InvalidSessionException
│   ├── mapper/      UserMapper
│   ├── repository/  UserRepository, RefreshTokenRepository
│   ├── security/    SecurityConfig (esqueleto en PLAB-41), JwtConfig, UserMdcFilter, ActiveSessionInterceptor,
│   │                RefreshCookieFactory, RegistrationRateLimiter
│   ├── seed/        DemoAccountsSeeder, AdminBootstrapRunner                                    (P-E2-7)
│   └── service/     AuthService, SessionService, UserDirectoryServiceImpl
├── catalog/
│   ├── api/         EquipmentUsageService (la implementa loans), EquipmentCatalogService,
│   │                EquipmentSnapshot, EquipmentSummaryView, CategoryView
│   ├── controller/  CategoryController, EquipmentController
│   ├── dto/         CategoryResponse, EquipmentRequest, EquipmentResponse, EquipmentSearchRequest (@ParameterObject),
│   │                EquipmentAvailabilityResponse
│   ├── entity/      Category, Equipment
│   ├── exception/   EquipmentNotFoundException, InventoryCodeExistsException, CommittedUnitsException
│   ├── mapper/      CategoryMapper, EquipmentMapper
│   ├── repository/  CategoryRepository, EquipmentRepository
│   └── service/     CategoryService, EquipmentService, EquipmentCatalogServiceImpl
└── loans/
    ├── domain/      LoanStatus, ClosureReason, ReturnCondition (BUENO, CON_DESPERFECTOS), LoanStateMachine,
    │                ServiceCalendar, PickupDeadlinePolicy, RetentionRange
    ├── controller/  LoanController (POST /api/loans, /mine, /mine/eligibility, /{id}),
    │                LoanManagementController (GET /api/loans, /{id}/approval, /{id}/delivery, /{id}/return)
    ├── dto/         LoanRequest, LoanItemRequest, LoanResponse, LoanItemResponse, LoanSummaryResponse,
    │                LoanEligibilityResponse, LoanStatusHistoryResponse, LoanReturnRequest, LoanReturnItemRequest,
    │                LoanReturnLineRequest, LoanReturnLineResponse, LoanReturnResponse, LoanSearchRequest
    ├── entity/      Loan, LoanItem, LoanStatusHistory, LoanItemReturn
    ├── exception/   LoanNotFoundException, InvalidLoanTransitionException (code según el caso),
    │                LoanLimitReachedException, InsufficientUnitsException, EquipmentUnavailableException,
    │                OutsideServiceHoursException, ReturnQuantitiesMismatchException
    ├── mapper/      LoanMapper
    ├── repository/  LoanRepository, LoanItemRepository, LoanStatusHistoryRepository, LoanItemReturnRepository,
    │                LoanRetentionRepository (consultas nativas de retenidas y comprometidas)
    └── service/     LoanService, LoanApprovalService, LoanDeliveryService, LoanReturnService,
                     LoanTransitionService, EquipmentUsageServiceImpl
```

Reglas que se comprueban desde PLAB-43: las 9 de ArchUnit del ADR 1.5, los sufijos del hook `check-conventions.sh` (`controller/*Controller`, `service/*Service|*ServiceImpl`, `repository/*Repository`, `dto/*Request|*Response`) y `@RequestMapping("/api/...")` en todo controlador.

Frontend (ADR Anexo B):

```text
frontend/src/app/
├── core/      api/api-client.ts · auth/(auth.service.ts, auth.interceptor.ts, auth.guard.ts, role.guard.ts)
│              errors/error.interceptor.ts · layout/ (cabecera con espacio para la campana)
├── shared/    models/(problem-detail.ts, page-response.ts, loan-status.ts, role.ts)
│              components/(paginator, date-range-picker, loading-state, empty-state, error-state) · pipes/
└── features/  auth/(register, login) · catalog/(search, inventory) · loans/(request, my-requests, inbox, returns)
```

### 3.2 Contrato OpenAPI inicial (corte de la Oleada 1)

**Tratamiento del archivo (A-1, P-E2-1):** `docs/api/openapi-diseno.yaml` es el contrato objetivo (el actual, sin cambios). `docs/api/openapi.yaml` lo genera springdoc y crece con cada historia. BACK y FRONT acuerdan la **forma JSON** (nombres de propiedad, tipos, nulabilidad, enums, códigos HTTP y `code` de error) de las operaciones de la historia, tomadas del diseño con los ajustes de esta tabla. Cualquier diferencia con el diseño la decide el arquitecto antes de implementar. `info.version` empieza en `0.1.0` y sube una versión menor por cada historia que añade operaciones.

Todas las operaciones autenticadas pueden devolver 401 (`UNAUTHENTICATED`, `SESSION_EXPIRED`, `SESSION_REPLACED`, `SESSION_INVALIDATED`) y 500 `INTERNAL_ERROR`; los añade el `OpenApiCustomizer`. La tabla solo indica los códigos propios de cada operación.

| Historia | Operación | Roles | Entrada | Éxito | Errores propios (`code`) | Ajuste frente al diseño |
|---|---|---|---|---|---|---|
| PLAB-11 | `POST /api/auth/register` | público | `RegisterRequest` {fullName, email, password} | 201 `UserResponse` {id, fullName, email, role} | 400 `VALIDATION_ERROR`/`MALFORMED_REQUEST`; 409 `EMAIL_ALREADY_REGISTERED`; 429 `TOO_MANY_ATTEMPTS` + `Retry-After` | Ninguno |
| PLAB-12 | `POST /api/auth/login` | público | `LoginRequest` {email, password} | 200 `AuthResponse` {accessToken, tokenType, expiresAt, sessionExpiresAt, user{id, fullName, role}} + cookie `prestalab_rt` | 400 `VALIDATION_ERROR`; 401 `INVALID_CREDENTIALS` | Sin `replaceExistingSession`, 409 ni 429 (SH-10 y SH-11). `sessionExpiresAt` = 8 h para todos los roles hasta SH-09. |
| PLAB-12 | `POST /api/auth/refresh` | cookie y `Origin` propio | — | 200 `AuthResponse` + cookie rotada | 401 `SESSION_EXPIRED`, `SESSION_REPLACED`; 403 `ACCESS_DENIED` | Ninguno |
| PLAB-12 | `POST /api/auth/logout` | cookie opcional y `Origin` propio | — | 204 + cookie borrada | 403 `ACCESS_DENIED` | Ninguno |
| PLAB-12 | `GET /api/auth/me` | autenticado | — | 200 `UserResponse` | — | Ninguno |
| PLAB-13 | `GET /api/categories` | autenticado | — | 200 `CategoryResponse[]` {id, name}, `Cache-Control: private, max-age=300` | — | Ninguno |
| PLAB-13 | `GET /api/equipment/inventory` | ENCARGADO, ADMIN | `q`, `categoryId`, `status`, `page`, `size` (20), `sort` (`name`, `inventoryCode`) | 200 `PageResponse<EquipmentResponse>` | 400 `VALIDATION_ERROR`; 403 `ACCESS_DENIED` | Ninguno |
| PLAB-13 | `GET /api/equipment/{id}` | ENCARGADO, ADMIN | — | 200 `EquipmentResponse` {id, inventoryCode, name, description, categoryId, categoryName, totalUnits, committedUnits, status, version, createdAt} | 403; 404 `EQUIPMENT_NOT_FOUND` | `committedUnits` = 0 hasta PLAB-57 (A-5) |
| PLAB-13 | `POST /api/equipment` | ENCARGADO, ADMIN | `EquipmentRequest` {inventoryCode, name, description, categoryId, totalUnits, status} | 201 `EquipmentResponse` + `Location` | 400 `VALIDATION_ERROR`; 403; 409 `INVENTORY_CODE_EXISTS` | Ninguno. Una `categoryId` inexistente responde 400 `VALIDATION_ERROR` en el campo `categoryId` (supuesto S-1). |
| PLAB-13 | `PUT /api/equipment/{id}` | ENCARGADO, ADMIN | `EquipmentRequest` + `version` (obligatoria) | 200 `EquipmentResponse` | 400; 403; 404; 409 `COMMITTED_UNITS`, `INVENTORY_CODE_EXISTS`, `CONCURRENT_MODIFICATION` | Ninguno |
| PLAB-14 | `GET /api/equipment` | los tres roles | `q`, `categoryId`, `from`*, `to`*, `page`, `size` (12), `sort` (`name`) | 200 `PageResponse<EquipmentAvailabilityResponse>` {id, inventoryCode, name, description, categoryId, categoryName, status, availableUnits ≥ 0} | 400 `VALIDATION_ERROR` (`from`/`to`) | Ninguno |
| PLAB-15 | `POST /api/loans` | ESTUDIANTE | `LoanRequest` {startDate, endDate, items[{equipmentId, quantity}]} | 201 `LoanResponse` + `Location` | 400 `VALIDATION_ERROR`; 403; 409 `INSUFFICIENT_UNITS` (+`items[]`), `EQUIPMENT_UNAVAILABLE`, `LOAN_LIMIT_REACHED`, `CONCURRENT_MODIFICATION` | Sin `STUDENT_BLOCKED` ni `OVERDUE_LOAN_PENDING` (SH-03, A-8) |
| PLAB-15 | `GET /api/loans/mine` | ESTUDIANTE | `page`, `size` (20), `sort` (`startDate,desc`, `createdAt`) | 200 `PageResponse<LoanSummaryResponse>` | 400; 403 | Sin filtros `status`/`from`/`to` (SH-01) |
| PLAB-15 | `GET /api/loans/mine/eligibility` | ESTUDIANTE | — | 200 `LoanEligibilityResponse` {inProgressCount, limit} | 403 | Sin `blockedUntil` ni `hasOverdueLoan` (A-8) |
| PLAB-15 | `GET /api/loans/{id}` | titular, ENCARGADO, ADMIN | — | 200 `LoanResponse` (ver nota) | 404 `LOAN_NOT_FOUND` (también si un ESTUDIANTE pide uno ajeno) | Ninguno |
| PLAB-17 | `GET /api/loans` | ENCARGADO, ADMIN | `status`, `from`, `to` (sobre `startDate`), `page`, `size` (20), `sort` (`startDate,asc`, `createdAt`) | 200 `PageResponse<LoanSummaryResponse>` | 400; 403 | Ninguno |
| PLAB-17 | `POST /api/loans/{id}/approval` | ENCARGADO, ADMIN | sin cuerpo | 200 `LoanResponse` con `pickupDeadline` y `approvedAt` | 403; 404; 409 `LOAN_NOT_PENDING`, `LOAN_ALREADY_ENDED`, `LOAN_ALREADY_STARTED`, `OUTSIDE_APPROVAL_HOURS`, `INSUFFICIENT_UNITS`, `EQUIPMENT_UNAVAILABLE`, `CONCURRENT_MODIFICATION` | Ninguno |
| PLAB-20 | `POST /api/loans/{id}/delivery` | ENCARGADO, ADMIN | sin cuerpo | 200 `LoanResponse` con `deliveredAt` y `effectiveEndDate` | 403; 404; 409 `LOAN_NOT_APPROVED` (también con el plazo vencido, A-12 del ADR), `LOAN_NOT_STARTED`, `SERVICE_NOT_STARTED`, `INSUFFICIENT_UNITS`, `CONCURRENT_MODIFICATION` | Entrega fuera del horario dentro del plazo: pendiente de P-E2-4 |
| PLAB-21 | `POST /api/loans/{id}/return` | ENCARGADO, ADMIN | `LoanReturnRequest` {items[{equipmentId, lines[{condition, quantity ≥ 1, notes}]}]} | 200 `LoanReturnResponse` {loan, affectedApprovedLoans: []} | 400 `VALIDATION_ERROR` ("La observación es obligatoria"), `MALFORMED_REQUEST` (condición no admitida), `RETURN_QUANTITIES_MISMATCH`; 403; 404; 409 `LOAN_NOT_DELIVERED`, `CONCURRENT_MODIFICATION` | `condition` solo `BUENO` y `CON_DESPERFECTOS` (A-10). `affectedApprovedLoans` siempre vacío hasta PLAB-22. |

Nota sobre `LoanResponse` (desde PLAB-15, completo): {id, status, startDate, endDate, effectiveEndDate|null, requester, items[{equipmentId, name, inventoryCode, quantity, returns[{condition, quantity, notes}]}], pickupDeadline|null, approvedAt|null, deliveredAt|null, returnedAt|null, closedAt|null, closureReason|null, closureNote|null, statusHistory[{fromStatus|null, toStatus, changedAt, changedBy|null}], createdAt}. `LoanSummaryResponse`: {id, status, startDate, endDate, requester, items[{equipmentId, name, quantity}], closureNote|null, createdAt}. `PageResponse<T>`: {content, page, size, totalElements, totalPages}.

Formatos: las fechas de negocio son `YYYY-MM-DD`. Los instantes son ISO-8601 con el desplazamiento de `America/Bogota` (`2026-11-10T09:05:00-05:00`). Los enums se envían en mayúsculas tal como están en el dominio. Toda respuesta lleva `X-Request-Id`.

### 3.3 Convenciones de errores `ProblemDetail`

Normativas para BACK (que las produce) y para FRONT (que las consume). Vienen del ADR 2.2, 3.2, 3.3 y 3.4.

1. **Formato** (`application/problem+json`), con todas las propiedades obligatorias en todos los errores, incluidos los que se producen en filtros:
   `type` (`https://prestalab/errors/<code-en-kebab>`), `title` (igual a `detail`), `status`, `detail` (texto exacto del catálogo del ADR 3.3, en español), `instance` (ruta sin la cadena de consulta), `code` (`ErrorCode`), `requestId` (el del MDC, igual a la cabecera `X-Request-Id`), `timestamp` (del `Clock`, con desplazamiento). Extensiones de la Oleada 1: `errors[]` y `items[]`.
2. **`errors[]`** (`VALIDATION_ERROR`, `detail` "La solicitud tiene datos inválidos"): `{field, message}`. `field` es la ruta de la propiedad del cuerpo o el nombre del parámetro (`email`, `items[0].quantity`, `items[1].lines[0].notes`, `from`). Las restricciones de clase indican el campo afectado:
   - "La fecha fin no puede ser anterior a la fecha inicio" va en `endDate` o `to`.
   - "La fecha de inicio no puede ser anterior a hoy" va en `startDate` o `from`.
   - "El rango máximo es de 7 días" va en `endDate` o `to`.
   Así FRONT pinta el error junto al control sin interpretar textos.
3. **Estado HTTP:** lo deriva el `GlobalExceptionHandler` de la clase base (`BadRequest` 400, `Unauthorized` 401, `ForbiddenOperation` 403, `ResourceNotFound` 404, `Conflict` 409, `TooManyRequests` 429). Los servicios no conocen HTTP.
4. **`ErrorCode`** se crea completo en PLAB-41 (todo el catálogo del ADR 3.3, con su texto). Los textos de Bean Validation viven en `ValidationMessages.properties` (UTF-8). Textos de la Oleada 1 que salen de las historias:
   - "Usa tu correo institucional"
   - "La contraseña debe tener al menos 8 caracteres, una letra y un número"
   - "Las unidades deben ser al menos 1"
   - "La cantidad debe ser al menos 1"
   - "La fecha fin no puede ser anterior a la fecha inicio"
   - "La fecha de inicio no puede ser anterior a hoy"
   - "El rango máximo es de 7 días"
   - "La observación es obligatoria"

   Los textos que no salen de ninguna historia, como la obligatoriedad genérica o el equipo repetido en la solicitud, quedan pendientes de P-E2-5.
5. **Sin fugas de información:** las excepciones de negocio se crean sin traza de pila. `server.error.include-*=never`. Un 500 devuelve solo "Ocurrió un error inesperado. Código de referencia: {requestId}" y registra ERROR con la traza y el `requestId`. Una violación de integridad sin traducir devuelve 409 `DATA_CONFLICT`, nunca el texto de MySQL. Un fallo de inicio de sesión devuelve siempre `INVALID_CREDENTIALS`; el motivo real va solo al log.
6. **Reglas de FRONT:** decide por `code`, nunca por `detail` ni por `status` solo. Muestra `detail` tal cual.
   - 401 `UNAUTHENTICATED`: un intento de renovación y, si falla, al inicio de sesión.
   - 401 `SESSION_*`: cierra la sesión local, sin renovar, y muestra `detail`.
   - 403: "Acceso denegado".
   - 409 `INSUFFICIENT_UNITS`: marca las líneas de `items[]` con `available`.
   - 500: muestra el código de referencia.
7. **Registro:** WARN sin traza de pila para `BusinessException`, INFO para validación (sin valores) y ERROR para el resto. La línea de acceso de `RequestTraceFilter` va en toda petición (ADR 2.3).

### 3.4 Configuración mínima

| Propiedad | Valor | Dónde |
|---|---|---|
| `prestalab.time-zone` | `America/Bogota` | todos los perfiles |
| `prestalab.service-hours.start` / `.end` | `08:00` / `17:00` | todos |
| `prestalab.clock.fixed-start` | instante ISO-8601. El arranque falla si está definida con `prod`. | solo `e2e` (A-2) |
| `prestalab.auth.access-token-ttl` / `refresh-token-ttl` | `PT15M` / `PT30M` | todos |
| `prestalab.auth.session-max-lifetime.*` | `PT8H` para los tres roles hasta SH-09 | todos |
| `prestalab.auth.register-rate-limit.*` | valor holgado en `e2e` | A-7 |
| `prestalab.auth.cookie-secure` | `false` solo en `dev` (R-16) | `dev` |
| `spring.datasource.hikari.maximum-pool-size` / `transaction-isolation` | `5` / `TRANSACTION_READ_COMMITTED` | todos |
| `spring.jpa.open-in-view` / `hibernate.ddl-auto` | `false` / `validate` | todos |
| `spring.flyway.locations` | `classpath:db/migration`, más `classpath:db/seed` en `dev` y `demo` | por perfil |
| `SPRING_PROFILES_ACTIVE` | local `dev`; CI y E2E `dev,e2e`; evaluación `prod,demo` | variables de entorno |

### 3.5 Migraciones de la Oleada 1 (orden esperado)

El número real lo asigna `/crear-migracion` al implementar. Las migraciones se hacen en serie en el carril DB.

| Orden | Subtarea | Migración | Contenido clave |
|---|---|---|---|
| 1 | PLAB-44 | `V1__users.sql` | `users` (correo único, hash, rol, auditoría) con `idx_users_role_deleted (role, deleted_at)`. Las columnas de SH-11 y SH-08 llegan con sus historias. |
| 2 | PLAB-48 | `V2__refresh_tokens.sql` | Tabla completa del Anexo D.1 (`BINARY(32)`, `active_user_id` generada con único, `CHECK`). |
| 3 | PLAB-52 | `V3__catalog.sql` | `categories` con las 3 categorías de referencia (Cómputo, Audiovisual, Laboratorio) y `equipment` (código único, `status`, `version`). `R__demo_catalog.sql` va en `db/seed`. |
| 4 | PLAB-56 | `V4__loans.sql` | `loans`, `loan_items` y `loan_status_history` con todos los `CHECK` e índices de la sección 3 del readme, más la columna generada `effective_end_date`. |
| 5 | PLAB-78 | `V5__loan_item_returns.sql` | `loan_item_returns` con la condición admitiendo los 4 valores (A-10). |

### 3.6 Primera historia y arranque

**Recomendación: empezar con PLAB-9 y seguir con PLAB-10 sin pausa.** No hay que cerrar PLAB-9 entera antes de empezar PLAB-10.

| Paso | Subtarea | Agente | Entregable mínimo para desbloquear al siguiente |
|---|---|---|---|
| 1a | PLAB-38 | `backend-developer` | `backend/` con Spring Boot 3.5.x, Java 21 y Maven Wrapper. Dependencias: web, validation, data-jpa, flyway-mysql, actuator, springdoc, mapstruct y lombok (en ese orden de procesadores), caffeine y testcontainers. `Dockerfile.vercel`. En la raíz: `docker-compose.yml` (MySQL 8 en 3306, API en 8080, web en 4200), `vercel.json` (`/api/*` al backend y `/*` al frontend) y `.env.example` (nombres de variables sin valores secretos). `GET /api/actuator/health` responde. |
| 1b | PLAB-39 | `frontend-developer` (en paralelo con 1a) | `frontend/` Angular standalone estricto, `environment.apiUrl = '/api'`, `proxy.conf.json` hacia `:8080` y `Dockerfile.vercel` (nginx que reenvía `/api`). |
| 2 | PLAB-40 | `qa-tester` | `e2e/` (Playwright headless) y `.github/workflows/ci.yml` (con `SEED_PASSWORD` generado en cada ejecución, A-7) con la prueba de humo de salud. |
| 3 | PLAB-41 | `backend-developer` (empieza tras 1a) | Todo `shared` de 3.1, la resolución de P-E2-1 (mover el diseño y generar `openapi.yaml` 0.1.0), el reloj `e2e` (A-2), la auditoría con `Clock` (A-3) y el esqueleto de `SecurityConfig` (A-3b). |
| 4 | PLAB-42 | `frontend-developer` (empieza tras 1b) | `core/` y los modelos de 3.3. |
| 5 | PLAB-43 | `qa-tester` | `OpenApiContractIT`, `ArchitectureTest` (con `allowEmptyShould`), prueba de humo de `/api/docs`, `e2e/support/evidence.ts` y la ayuda de reloj (`page.clock`). |
| 6 | PLAB-44 | `database-engineer` | `V1__users.sql` y la entidad `User`. Abre PLAB-11. |

Para las historias de producto, la primera es **PLAB-11** (registro). Empieza con PLAB-44 (DB), y después PLAB-45 (BACK) y PLAB-46 (FRONT) van en paralelo.

---

## 4. Decisiones que requieren confirmación

| ID | Decisión propuesta | Quién decide | Bloquea |
|---|---|---|---|
| P-E2-1 | Mover el contrato de diseño a `docs/api/openapi-diseno.yaml` (contrato objetivo) y generar `docs/api/openapi.yaml` desde el código (A-1). | Usuario | PLAB-41 y PLAB-43 |
| P-E2-2 | Antes de SH-10, un nuevo inicio de sesión desplaza la sesión anterior sin preguntar (`REPLACED`) (A-4). | Usuario | PLAB-49 |
| P-E2-3 | Perfil `e2e` con reloj desplazado (`prestalab.clock.fixed-start`), prohibido junto a `prod` (A-2). Es un perfil nuevo: amplía el ADR 2.8 sin contradecirlo. | Usuario | PLAB-41 y todos los E2E del ciclo |
| P-E2-4 | Mensaje para una entrega dentro del plazo pero fuera del horario (de 17:01 a 7:59). Propuesta provisional: `SERVICE_NOT_STARTED` "El servicio inicia a las 8:00 AM". HU-05b solo lo define para antes de las 8:00 del día de inicio. | `product-owner` | PLAB-75 (no bloquea el camino feliz) |
| P-E2-5 | Textos de validación que no vienen de ninguna historia: obligatoriedad genérica y equipo repetido en la solicitud. | `product-owner` | PLAB-45 y PLAB-60 (no bloquea) |
| P-E2-6 | DAÑADO y PERDIDO responden 400 `MALFORMED_REQUEST` en la Oleada 1, porque el enum de Java está limitado a dos valores, mientras que la base de datos ya admite los 4 (A-10). | Usuario | PLAB-78 y PLAB-79 |
| P-E2-7 | Subpaquete `seed/` en `auth` para `DemoAccountsSeeder` y `AdminBootstrapRunner`. El hook impide ponerlos en `service/` porque no terminan en `Service`. Amplía A-2 del ADR. | Usuario | PLAB-49 |

Supuesto S-1: una `categoryId` inexistente al crear o editar un equipo responde 400 `VALIDATION_ERROR` en ese campo, y no 404, porque es un dato de entrada y no el recurso de la ruta.

---

## 5. Definición de terminado adicional de la Oleada 1

- `docs/api/openapi.yaml` regenerado en cada PR que añada operaciones, con `OpenApiContractIT` y `ArchitectureTest` en verde.
- Toda regla que dependa de la hora tiene una prueba unitaria con `Clock.fixed` en los bordes de las historias: 7:59, 8:00, 9:59, 10:00, 15:00, 15:01, 17:00 y 17:01.
- Toda prueba de integración que necesite un estado que la Oleada 1 todavía no produce (VENCIDO, RECHAZADO "No recogido", total reducido por PERDIDO, CANCELADO) lo prepara con datos insertados por SQL. Nunca se borra nada.
- El E2E `ciclo-prestamo` es un solo spec serial (`test.describe.serial`) que se amplía en PLAB-69, PLAB-77 y PLAB-81, con un estudiante y un equipo nuevos por ejecución y el reloj fijado a las 09:00 de hoy. Deja evidencias en `docs/testing/playwright/ciclo-prestamo/`.
