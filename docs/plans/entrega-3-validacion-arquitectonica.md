# Entrega 3 · Validación arquitectónica y de diseño

- **Autor:** subagente `arquitecto-sw`. **Fecha:** 2026-12-29. **Rama:** `final-project-AFRC`, commit `f886fea`.
- **Referencias:** `CLAUDE.md`, `docs/adr/0001-arquitectura.md`, `docs/plans/entrega-3-plan-tecnico.md` (sección 4), `docs/plans/entrega-2-plan-tecnico.md`, `docs/historias-de-usuario.md` (HU-01a a HU-05e) y `docs/api/openapi.yaml` 0.9.0.
- **Método:** lectura de código y búsquedas de texto. **No se ejecutó ninguna prueba** (ver sección 5).
- **Rutas abreviadas:** `B/` = `backend/src/main/java/co/prestalab/`, `F/` = `frontend/src/app/`.
- Las decisiones C-1 a C-7 del plan de la entrega 3 se dan por aceptadas y no cuentan como hallazgos.

## 1. Resultado por funcionalidad

**Ninguna funcionalidad queda en "no cumple" y no hay hallazgos de severidad alta.**

| Funcionalidad | Resultado | Hallazgos |
|---|---|---|
| **Oleada 1** | | |
| PLAB-9 Infraestructura y despliegue | Cumple con observaciones | H-03, H-11, H-12, H-13 |
| PLAB-10 Fundación técnica | Cumple con observaciones | H-03, H-06, H-08, H-09 |
| PLAB-11 Registro | Cumple | |
| PLAB-12 Inicio de sesión y roles | Cumple | |
| PLAB-13 Crear y editar equipos | Cumple | |
| PLAB-14 Disponibilidad | Cumple con observaciones | H-15 |
| PLAB-15 Solicitud de préstamo | Cumple con observaciones | H-01, H-15 |
| PLAB-17 Aprobar | Cumple con observaciones | H-01 |
| PLAB-20 Entrega | Cumple con observaciones | H-01, H-09 |
| PLAB-21 Devolución | Cumple con observaciones | H-01, H-14 |
| Rediseño visual | Cumple con observaciones | H-15 |
| **Oleada 2** | | |
| PLAB-16 Alertas | Cumple con observaciones | H-05, H-09, H-10, H-16, H-18 |
| PLAB-18 Rechazo con motivo | Cumple con observaciones | H-01, H-19 |
| PLAB-19 Rechazo automático y base de tareas | Cumple con observaciones | H-02, H-09, H-18 |
| PLAB-24 Cierre de no recogidos | Cumple con observaciones | H-02, H-11 |
| PLAB-22 Devolución con daños | Cumple con observaciones | H-01, H-04 |
| PLAB-23 Baja de equipo | Cumple con observaciones | H-04, H-05, H-06, H-07 |
| PLAB-25 Datos de demostración | Cumple con observaciones | H-17, H-19 |

## 2. Checklist transversal

| Comprobación | Resultado | Cómo se comprobó |
|---|---|---|
| Dependencias entre módulos solo por `api/` | Pasa | Búsqueda de imports cruzados. `shared`, `auth` y `catalog` no importan otros módulos funcionales; `loans` usa `auth.api` y `catalog.api`; `notifications` usa `loans.api`, `loans.api.event` y `auth.api` |
| Sin SQL ni JPQL sobre tablas de otro módulo | Pasa | Búsqueda en repositorios. `DemoLoansSeeder` solo escribe en `loans`, `loan_items`, `loan_item_returns` y `loan_status_history`; cuentas y equipos los obtiene por `api/` |
| Controllers sin repositorios ni entidades | Pasa | Lectura de los controllers de autenticación, equipos, préstamos, alertas y tareas |
| DTO como `record` | Pasa | Todos los tipos públicos de `dto/` y los datos de `api/` son `record` |
| Errores en `ProblemDetail` | Pasa | `GlobalExceptionHandler`, manejadores de seguridad y filtro de tareas |
| `@PreAuthorize` en cada endpoint | Pasa | Solo faltan en registro, login, refresh y logout (lista blanca del ADR 1.5) y en `InternalJobController`, como está previsto |
| Hora siempre con `Clock` | Pasa en origen, falla en el momento | Ningún `now()` sin reloj, pero ver H-01 |
| Borrado lógico | Pasa | Sin `DELETE FROM`, `TRUNCATE`, `DROP` ni llamadas `.delete*(` en `backend/src/main` |
| Orden de bloqueo `users`, `loans`, `equipment` | Pasa | Correcto en crear, aprobar, entregar, devolver y dar de baja. Matiz en H-06 |
| Estados por `commitTransition`, con historial y evento | Pasa | Aprobar, rechazar, entregar, devolver, baja y cierres automáticos |
| Tareas idempotentes y aisladas | Pasa | Una transacción por préstamo, recomprobación con bloqueo; un fallo no detiene el resto |
| Secreto del cron | Pasa | Comparación en tiempo constante, rechazo si falta la configuración, nunca en logs |
| Inyección por constructor | Pasa | Sin `@Autowired`, `@Inject` ni `@Value` |
| Logs sin datos sensibles | Pasa | Correos como huella; sin contraseñas ni tokens. Queda la IP de origen (H-18) |
| Frontend: `any`, `console.*`, URL fija, almacenamiento web | Pasa | Ningún caso en `frontend/src` fuera de los `*.spec.ts`. Todas las llamadas pasan por `ApiClient` con `environment.apiUrl` |
| Frontend: kebab-case y sin nuevos `nav-*` | Pasa | La campana usa `notifications-bell` |
| Rediseño: colores solo en tokens | Pasa | Los literales de color aparecen únicamente en `frontend/src/styles/_tokens.scss` |
| Contrato 0.9.0 frente al código | Pasa con observaciones | Coinciden rutas, métodos, códigos, campos y versión en los controllers leídos. Diferencias menores en H-09 y H-10 |

## 3. Hallazgos de severidad media

### H-01 · La hora se lee antes de obtener el bloqueo
- **Funcionalidades:** PLAB-15, 17, 18, 20, 21 y 22.
- **Evidencia:** `B/loans/service/LoanService.java:112`, `LoanDecisionService.java:102` y `:157`, `LoanDeliveryService.java:82`, `LoanReturnService.java:100`. El plan (línea 77) y la checklist (línea 417) piden leerla después de bloquear. Lo hacen bien `LoanSystemClosureService.java:42` y `:64`, y `EquipmentUsageServiceImpl.java:127`.
- **Efecto:** la hora puede quedar hasta 5 s atrasada, lo que dura la espera máxima de bloqueo. Una entrega o aprobación puede aceptarse unos segundos fuera de plazo u horario. Si una entrega se confirma mientras espera una devolución, `Loan.java:188` lanza una excepción y la respuesta es 500 en lugar de 409. Es poco probable.
- **Corrección:** mover la lectura justo después de `findActiveByIdForUpdate`. En `create`, después de `lockStudentForUpdate`, incluida la validación de "inicio no anterior a hoy". Añadir una prueba con `MutableClock`.
- **Agente:** `backend-developer`.

### H-02 · Las tareas programadas no dejan la traza que pide el ADR
- **Funcionalidades:** PLAB-19 y PLAB-24.
- **Evidencia:** `B/shared/service/InternalJobService.java:70` solo pone `job` en el MDC. El ADR (líneas 244 y 295) exige `requestId=job-<nombre>-<uuid>` y `userId=SYSTEM`. Además, `B/loans/job/DailyLoanReviewJob.java:49` y `PickupExpirationJob.java:43` llaman a `run(...)` directamente, sin pasar por `InternalJobService`.
- **Efecto:** en el camino habitual (`@Scheduled`) no hay identificador, `job_started`, `job_finished` ni duración. No se pueden agrupar los logs de una ejecución.
- **Corrección:** crear en `shared` un ejecutor común que ponga el MDC, mida y registre, y usarlo desde el planificador y desde el endpoint. No inyectar `InternalJobService` en las tareas: ya recibe la lista de tareas y se formaría un ciclo.
- **Agente:** `backend-developer`.

### H-03 · La integración continua no ejecuta las pruebas de backend ni de frontend
- **Funcionalidades:** PLAB-9 y PLAB-10; afecta a todas.
- **Evidencia:** `.github/workflows/e2e.yml` es el único flujo y su línea 56 solo ejecuta `npx playwright test --grep @smoke`. No hay ninguna llamada a `mvnw`, lint ni pruebas de Angular. El plan de la entrega 2 (línea 322) preveía `ci.yml`.
- **Efecto:** `ArchitectureTest`, `OpenApiContractIT` y las pruebas de concurrencia dependen de que alguien las lance a mano. Una regresión de arquitectura o de contrato puede fusionarse sin aviso.
- **Corrección:** añadir un flujo con `./mvnw verify -Pintegration`, `npm run lint` y `npm run test -- --watch=false`.
- **Agente:** `backend-developer` (parte de Maven) y `frontend-developer` (parte de Angular), o `qa-tester`, que tenía asignada la CI.

### H-04 · Pruebas E2E desactualizadas o ausentes en la Oleada 2
- **Funcionalidades:** PLAB-22 y PLAB-23.
- **Evidencia:** `e2e/tests/devolver-equipos.spec.ts:452-473` (CA9) espera 400 para `DANADO` y `PERDIDO`, y que la pantalla no ofrezca esas opciones. PLAB-22 ya las admite (`F/features/loans/return-row.component.ts:57-85`), así que la prueba contradice RN-05d.1 y debería fallar. `docs/testing/playwright/devolver-equipos/RESULTADO.md:21` todavía la muestra como "OK". Al revisar no había especificación E2E de HU-05d ni de HU-02b.
- **Matiz:** parece haber trabajo de pruebas en curso. `e2e/pages/inventory.page.ts` ya tiene los localizadores de la baja, y `rechazo-automatico.spec.ts` apareció durante esta revisión.
- **Corrección:** sustituir CA9 por los escenarios de HU-05d (dejando el 400 solo para "DAÑADO" con tilde), crear la especificación de la baja y regenerar evidencias.
- **Agente:** `qa-tester`. No corresponde a `backend-developer` ni a `frontend-developer`.

### H-05 · Mensaje de lista vacía falso al quedar en una página que ya no existe
- **Funcionalidades:** PLAB-16 y PLAB-23.
- **Evidencia:** `F/features/notifications/notifications.component.ts:208-210` y `F/features/catalog/inventory.component.ts:260` recargan la misma página tras quitar un elemento. Si era el único de la última página, la respuesta llega vacía. Entonces se muestra "No tienes alertas sin leer" o "Aún no hay equipos registrados" y desaparece el paginador (`notifications.component.ts:69-76`, `inventory.component.ts:88-91`).
- **Efecto:** con más de 20 elementos, la pantalla dice que no hay nada cuando sí hay. En alertas solo ocurre con "solo no leídas" activo. Se recupera al volver a entrar.
- **Corrección:** si `content` está vacío y `pageIndex > 0`, retroceder a `totalPages - 1` y volver a cargar. Conviene una utilidad compartida y una prueba por pantalla.
- **Agente:** `frontend-developer`.

## 4. Hallazgos de severidad baja

| Id | Hallazgo | Evidencia | Corrección | Agente |
|---|---|---|---|---|
| H-06 | No existe el reintento único ante interbloqueo que pide el ADR 2.4 y usa R-5 como mitigación. El caso acaba en 409, sin dañar datos. Posible origen (por razonamiento, sin probar): la baja de un equipo cierra una solicitud vencida e inserta una alerta, que toca la fila del estudiante después de `loans` y `equipment`, mientras ese estudiante crea otra solicitud | ADR líneas 255 y 1088; `B/shared/exception/GlobalExceptionHandler.java:184`; `B/loans/service/EquipmentUsageServiceImpl.java:134-136` | Reintentar una vez fuera de la transacción en baja, aprobación y creación, o registrar en el ADR que se acepta el 409 | `backend-developer` |
| H-07 | Dos métodos que bloquean filas usan la propagación por defecto y no `MANDATORY` (ADR 1.4). Hoy no tiene efecto, porque `EquipmentService.retire` abre la transacción | `B/loans/service/EquipmentUsageServiceImpl.java:108` y `:120` | `@Transactional(propagation = MANDATORY)` | `backend-developer` |
| H-08 | Huecos en `ArchitectureTest`: no protege las capas `exception`, `event`, `job`, `seed`, `security` ni `config` de otros módulos, y por la precedencia de `orShould` admite un `*Response` que no sea `record` | `backend/src/test/java/co/prestalab/architecture/ArchitectureTest.java:60-61` y `:180-185` | Prohibir todo paquete ajeno que no sea `api`; separar la regla de `record` de la de nombre | `backend-developer` |
| H-09 | Documentación OpenAPI incompleta: 401, 404 y 500 de las tareas sin esquema `ProblemDetail`, con un 403 que no se produce; alertas con tipo `*/*`; textos sin tildes; el mensaje de entrega fuera de horario sigue como "provisional" pese a C-7 | `docs/api/openapi.yaml:782-832`, `:1497`, `:1531`, `:2369-2394`, `:1299-1300`; `B/shared/controller/InternalJobController.java:32-49` | Completar anotaciones y regenerar el contrato | `backend-developer` |
| H-10 | `page` y `size` de alertas no se validan: los valores fuera de rango se recortan en silencio y el contrato no declara mínimos | `B/notifications/controller/NotificationController.java:50-52`; `B/notifications/service/NotificationService.java:85` | `@Min` y `@Max`, o declarar los límites en el contrato | `backend-developer` |
| H-11 | La base embebida (`EMBEDDED_DB=true`) está en el readme, pero no en el ADR ni en `CLAUDE.md`, que indican Aiven. Los datos se pierden en cada arranque en frío, el cron no aporta valor real y, si hubiera dos instancias, cada una tendría su propia base y sus propias sesiones | `backend/docker/embedded-mysql-entrypoint.sh:3-9`; plan de la entrega 3, línea 460 | Registrar la decisión y su límite en el ADR y en `.env.example`, o pasar a Aiven | Documental (`docs-writer`); decide el usuario |
| H-12 | Falta el `connection-timeout` de 2 s previsto en R-4 | `backend/src/main/resources/application.yml:14-18` y `application-prod.yml`; ADR línea 1087 | Añadir `connection-timeout: 2000` | `backend-developer` |
| H-13 | La URL de Aiven de ejemplo no fija la zona de sesión, como pide el ADR (línea 257). Las columnas que rellena MySQL con `CURRENT_TIMESTAMP` podrían quedar en UTC. Además, el comentario de `SEED_PASSWORD` dice "solo perfil dev" y también se usa en `demo` | `.env.example:3` y `:9`; comparar con `docker-compose.yml:30` | Añadir `connectionTimeZone` y `forceConnectionTimeZoneToSession`; corregir el comentario | `backend-developer` |
| H-14 | El listado no incluye `effectiveEndDate`, así que en Devoluciones una entrega tardía muestra la fecha fin pactada y no la efectiva (PA-25). Una prueba E2E lo recoge como contrato actual | `docs/api/openapi.yaml:2231-2277`; `F/features/loans/return-row.component.ts:119`; `e2e/tests/devolver-equipos.spec.ts:492` | Añadir el campo a `LoanSummaryResponse` (cambio aditivo) y ajustar la prueba | `backend-developer` |
| H-15 | Utilidades compartidas dentro de componentes: `loans` importa las reglas de rango desde la pantalla de búsqueda, y la fila de devolución importa `formatInstant` desde la tarjeta de la bandeja. El Anexo B del ADR sitúa las reglas de rango en `shared/` | `F/features/loans/loan-request.component.ts:21`; `F/features/loans/return-row.component.ts:24`; `F/features/notifications/notifications.component.ts:18-22` | Mover ambas a `shared/utils` | `frontend-developer` |
| H-16 | Los equipos de una alerta se identifican por nombre en `@for`, y el nombre no es único | `F/features/notifications/notifications.component.ts:101` | Usar `$index` o incluir `equipmentId` en la respuesta | `frontend-developer` |
| H-17 | Sembrador: estado mutable en un componente único y sin protección si dos instancias arrancan a la vez; el historial VENCIDO se fecha a las 00:05 de hoy y quedaría en el futuro si arranca entre las 00:00 y las 00:05 | `B/loans/seed/DemoLoansSeeder.java:78`, `:116` y `:175` | Pasar el mapa como parámetro y limitar esa hora al instante actual | `backend-developer` |
| H-18 | Logs mejorables: el de alertas es una frase y no `clave=valor`; el filtro de tareas registra la IP del proxy; el limitador de registro escribe la IP de origen completa | `B/notifications/service/NotificationService.java:77`; `B/shared/security/InternalJobAuthFilter.java:58`; `B/auth/security/RegistrationRateLimiter.java:59` | Unificar el formato y decidir si la IP se resume por huella | `backend-developer` |
| H-19 | Documentación sin alinear con decisiones ya tomadas: RN-05a.8 aún permite rechazar una solicitud ya iniciada (C-3), el ADR 2.8 aún siembra préstamos en `dev` (C-1) y hay dos comentarios de código obsoletos | `docs/historias-de-usuario.md:393`; ADR 2.8; `B/loans/service/LoanTransitionService.java:32`; `B/loans/service/LoanService.java:68` | Corregir los textos | Historia: `product-owner`. ADR: `docs-writer`. Comentarios: `backend-developer` |

**Notas sin acción inmediata:** la caché `equipmentSummaries` está declarada y sin uso (reconocido en el plan). `DailyLoanReviewJob` necesitará `@Order` cuando se añada `due-soon` al grupo diario (SH-06).

## 5. Lo que no se pudo verificar

- **`ArchitectureTest`, `OpenApiContractIT` y el resto de pruebas:** este agente no tiene terminal, así que no se ejecutó `./mvnw -q test -Dtest=ArchitectureTest`. Las reglas se repitieron con búsquedas y lectura; eso no equivale a verlas en verde. Es lo primero que conviene ejecutar.
- **Contrato OpenAPI:** se comparó a mano con los controllers leídos, no con el generado por springdoc. `CategoryController` se comprobó solo con búsquedas.
- **Compilación, lint, pruebas de Angular y E2E:** no se ejecutaron. El fallo de CA9 (H-04) se deduce del código.
- **Vercel:** no se comprobó que `crons` funcione junto a `services` en contenedor, los límites del plan, la presencia de `CRON_SECRET` ni cuántas instancias se levantan.
- **Interbloqueo de H-06 y carreras de H-01:** son conclusiones de lectura; no se reprodujeron.
- **Frontend leído en parte:** se leyeron completos el layout, los interceptores, el conteo de alertas, las pantallas de alertas e inventario, la fila de devolución y la tarjeta de la bandeja. La búsqueda y el listado de devoluciones se leyeron en parte. El resto (solicitud, mis solicitudes, entregas, formularios y estilos) se revisó solo con búsquedas.
- **Rediseño visual:** se comprobó la estructura y el uso de tokens, no el aspecto, el contraste real ni la adaptación a pantallas pequeñas.
- **Migraciones:** se leyeron V4, V6 y la semilla del catálogo; V1, V2, V3 y V5 no se revisaron.

## 6. Resumen de hallazgos de severidad alta y media

- **Alta:** ninguno.
- **Media (5):**
  1. **H-01, `backend-developer`:** crear, aprobar, rechazar, entregar y devolver leen la hora antes de bloquear. Puede atrasarse hasta 5 s y, en una carrera poco probable, responder 500.
  2. **H-02, `backend-developer`:** las tareas programadas no llevan el identificador de traza del ADR y, con `@Scheduled`, no registran inicio, fin ni duración.
  3. **H-03, `backend-developer` y `frontend-developer`:** la integración continua solo ejecuta la prueba de humo E2E; no corre arquitectura, contrato, integración, lint ni pruebas de Angular.
  4. **H-04, `qa-tester`:** la prueba CA9 de devoluciones contradice PLAB-22 y faltan los E2E de devolución con daños y de baja de equipo.
  5. **H-05, `frontend-developer`:** al vaciar la última página de alertas o inventario se muestra un mensaje falso de lista vacía.
- **Funcionalidades:** 3 cumplen, 15 cumplen con observaciones y ninguna incumple.
- **Antes de cerrar la entrega:** ejecutar `./mvnw verify -Pintegration`, porque ninguna prueba se ejecutó en esta validación.

## 7. Estado de los hallazgos de severidad media tras la validación

| Id | Estado | Commit |
|---|---|---|
| H-01 Hora leída antes del bloqueo | Corregido | `fa4114a` |
| H-02 Traza y duración de las tareas programadas | Corregido | `c6e85a3` |
| H-03 Integración continua incompleta | Corregido (`ci.yml`; sin ejecutar hasta el primer push o PR) | `d34d18e` |
| H-04 CA9 de devoluciones y E2E faltantes | Corregido (CA9 actualizado y specs nuevas) | `8857de4`, `2711075` |
| H-05 Paginación vacía en la última página | Corregido en 6 pantallas | `5dd0416`, `a2475e2` |
| H-11 Base embebida sin decisión registrada | Registrado como D-29 en el ADR | `27d6b61` |

Las observaciones de severidad baja quedan como deuda documentada.
