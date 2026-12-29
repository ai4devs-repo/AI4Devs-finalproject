# Reporte de pruebas de PrestaLab (entrega 3)

Generado el 2026-12-29 sobre la rama `final-project-AFRC` (commit base `d34d18e`). Todos los resultados provienen de ejecuciones reales de esta sesión; ningún número se ha estimado.

## 1. Resumen ejecutivo

| Nivel | Total | Pasadas | Falladas | Omitidas | Herramienta |
|---|---|---|---|---|---|
| Unitarias backend | 678 | 678 | 0 | 0 | JUnit 5 + Mockito (Surefire), 67 clases |
| Integración backend | 402 | 402 | 0 | 0 | `@SpringBootTest` + Testcontainers MySQL 8 (Failsafe), 27 clases |
| Frontend (Vitest) | 291 | 291 | 0 | 0 | Vitest 4.1.12 vía `ng test`, 39 archivos |
| E2E (Playwright, headless) | 238 | 238 | 0 | 0 | Playwright 1.66.1, 21 specs |
| **Total** | **1609** | **1609** | **0** | **0** | |

Notas sobre el E2E: la corrida principal ejecutó las 238 pruebas (233 OK, 1 FALLO, 4 omitidas; el FALLO era una aserción obsoleta de `consultar-disponibilidad` CA1, corregida después, ver 6.1). Las 4 omitidas son las que exigen los relojes tardío (15:02) y nocturno (17:01); se ejecutaron aparte contra pilas dedicadas y las 4 pasaron (2 + 2), por eso el total E2E es 238 pruebas únicas y no hay pruebas sin ejecutar. Tras corregir la aserción, la repetición de `consultar-disponibilidad` (18/18) y de esa spec junto con `solicitar-prestamo` (38/38) pasó completa; el 238/238 combina la corrida principal (237 OK) con esa repetición de CA1 (no se volvieron a ejecutar las demás specs). Además: `npm run lint` del frontend pasó sin errores.

**Resultado global: 0 pruebas falladas.** El único fallo de la corrida principal (E2E `consultar-disponibilidad` CA1, aserción obsoleta) se corrigió y pasó en la repetición; ver la sección 6.1.

### Comandos exactos

```bash
# Backend, unitarias (con informe JaCoCo)
cd backend && ./mvnw -B test
# Backend, integración (Testcontainers; vuelve a correr las unitarias y combina la cobertura)
cd backend && ./mvnw -B verify -Pintegration
# Frontend
cd frontend && npm run lint
cd frontend && npm run test -- --watch=false --coverage
# E2E: pila aislada (docker compose -p prestalab-qa, puertos 14200/18080), credenciales desechables en un --env-file del directorio temporal
cd e2e && E2E_VIDEO=on E2E_BASE_URL=http://localhost:14200 E2E_API_URL=http://localhost:18080 \
  E2E_MYSQL_CONTAINER=prestalab-qa-mysql-1 E2E_MYSQL_ROOT_PASSWORD=<desechable> SEED_PASSWORD=<desechable> CRON_SECRET=<desechable> \
  npx playwright test --workers=1 --output=<directorio temporal>
# E2E reloj tardío (pila prestalab-qa-tarde, reloj fijo 15:02, puerto 14201)
E2E_BASE_URL_TARDE=http://localhost:14201 npx playwright test tests/aprobar-solicitud.spec.ts --grep "Aprobación tardía" --workers=1
# E2E reloj nocturno (pila prestalab-qa-noche, reloj fijo 17:01, puerto 14202; el SQL directo apunta al MySQL de esa pila)
E2E_BASE_URL_NOCHE=http://localhost:14202 E2E_MYSQL_CONTAINER=prestalab-qa-noche-mysql-1 npx playwright test tests/aprobar-solicitud.spec.ts tests/entregar-equipos.spec.ts --grep "fuera de horario|fuera del horario" --workers=1
```

### Entorno

- macOS (Darwin 25.5.0), Java 21.0.1, Maven 3.9.9 (wrapper), Node 22.20.0, Docker 28.4.0, Chromium headless de Playwright 1.66.1.
- Backend de las pruebas de integración: Testcontainers con MySQL 8; Spring Boot 3.5.7.
- Pilas E2E propias, con docker compose y credenciales generadas al azar en un archivo del directorio temporal de la sesión (no se leyó ni se editó ningún `.env*`): base `prestalab-qa` (MySQL, API con perfil `dev,e2e` y reloj que arranca a las 09:00, web), `prestalab-qa-tarde` (reloj fijo 15:02) y `prestalab-qa-noche` (reloj fijo 17:01). Puertos propios 14200-14202 y 18080-18082 porque el 3306 está ocupado. Se apagaron al terminar con `docker compose down -v`.
- E2E con `--workers=1`, siempre headless, video activado con `E2E_VIDEO=on`. Las capturas PNG que genera el fixture de evidencia se eliminaron después (no se versionan) y los `RESULTADO.md` se restauraron al estado del repositorio.

## 2. Cambios de configuración para medir la cobertura

1. `backend/pom.xml`: plugin `org.jacoco:jacoco-maven-plugin:0.8.13` (propiedad `jacoco.version`) con `prepare-agent` (un solo `target/jacoco.exec` acumula Surefire y Failsafe), `report` en la fase `test` (solo unitarias) y `report` en la fase `verify` (combinado con `-Pintegration`). Informe HTML y `jacoco.csv` en `backend/target/site/jacoco/`. Solo afecta al build; no cambia código productivo.
2. `frontend/package.json`: devDependency `@vitest/coverage-v8` fijada en `4.1.12`, la misma versión de Vitest instalada (`package-lock.json` actualizado). El comando `npm run test -- --watch=false --coverage` ya funciona sin más configuración; el informe queda en `frontend/coverage/` (ya ignorado por git).

## 3. Cobertura

### 3.1 Backend (JaCoCo, unitarias + integración combinadas)

Informe: `backend/target/site/jacoco/index.html` (no versionado, se regenera con `./mvnw verify -Pintegration`).

| Módulo | Instrucciones | Líneas | Ramas |
|---|---|---|---|
| **Global** | 96.92 % (14832/15303) | 97.13 % (2678/2757) | 87.26 % (1055/1209) |
| shared | 90.96 % (2445/2688) | 91.80 % (459/500) | 78.37 % (163/208) |
| auth | 97.36 % (3139/3224) | 97.37 % (592/608) | 89.36 % (294/329) |
| catalog | 96.85 % (1506/1555) | 97.22 % (280/288) | 89.17 % (107/120) |
| loans | 98.92 % (7233/7312) | 99.28 % (1242/1251) | 89.79 % (466/519) |
| notifications | 98.06 % (506/516) | 97.20 % (104/107) | 75.76 % (25/33) |
| raíz (`PrestalabApplication`) | 37.50 % (3/8) | 33.33 % (1/3) | n/a (0/0) |

Cobertura de líneas global: **97.13 %**; de instrucciones: **96.92 %**. Lo no cubierto de la raíz es el método `main` de `PrestalabApplication`.

Solo unitarias (informe tras `./mvnw test`), para ver la aportación de las pruebas de integración:

| Módulo | Instrucciones | Líneas | Ramas |
|---|---|---|---|
| **Global** | 84.70 % (12962/15303) | 87.78 % (2420/2757) | 84.62 % (1023/1209) |
| shared | 90.51 % (2433/2688) | 90.80 % (454/500) | 77.40 % (161/208) |
| auth | 95.66 % (3084/3224) | 95.72 % (582/608) | 87.54 % (288/329) |
| catalog | 90.35 % (1405/1555) | 90.62 % (261/288) | 86.67 % (104/120) |
| loans | 75.94 % (5553/7312) | 81.69 % (1022/1251) | 85.74 % (445/519) |
| notifications | 93.80 % (484/516) | 93.46 % (100/107) | 75.76 % (25/33) |
| raíz (`PrestalabApplication`) | 37.50 % (3/8) | 33.33 % (1/3) | n/a (0/0) |

### 3.2 Frontend (Vitest + v8)

| Métrica | Porcentaje | Cubiertos / total |
|---|---|---|
| Líneas | 94,54 % | 2321 / 2455 |
| Sentencias | 94,57 % | 2931 / 3099 |
| Ramas | 90,29 % | 1154 / 1278 |
| Funciones | 93,66 % | 429 / 458 |

Detalle por archivo: `frontend/coverage/index.html` (local, ignorado por git). Los archivos con menor cobertura de líneas según el informe son `deliveries.component.ts` (83,92 %), `error.interceptor.ts` (85,71 %), `loans.routes.ts` (85,71 %), `app.routes.ts` (87,5 %) y `problem-mapper.ts` (88 %).

## 4. Resultados por funcionalidad

Cada clase de backend se asigna a una sola funcionalidad (la principal que ejercita) para no contar dos veces; las clases transversales (`shared`, `architecture`) van en PLAB-9 / PLAB-10 y las de tareas internas en PLAB-19. Los videos son los de la corrida principal; solo se versionaron los de las funcionalidades nuevas y del flujo central (carpeta `video/entrega-3/`).

| PLAB | Funcionalidad | Qué se probó | Pruebas (clases/specs) | Casos unit. BE | Casos IT BE | Casos FE | E2E (OK/total) | Resultado | Video |
|---|---|---|---|---|---|---|---|---|---|
| PLAB-9 / PLAB-10 | H0b Infraestructura y H0 Fundación técnica | Arranque de la aplicación, reglas de arquitectura (ArchUnit), manejo de errores ProblemDetail, reloj America/Bogota, contrato OpenAPI, filtro y ejecutor de tareas internas, humo de salud y shell/rutas/interceptores de Angular. | BE unit: PrestalabApplicationTests, ArchitectureTest, `shared.*` (config, dto, entity, exception, job, mapper, security, service, validation, web); IT: SharedWebLayerIT, OpenApiContractIT, E2eClockAuditingIT; FE: app.routes/app, api-client, error.interceptor, problem-mapper, layout, shared/ui y utils, error-pages; E2E: `salud` | 87 | 14 | 85 | 2/2 | OK | no versionado |
| PLAB-11 | HU-01a Registro | Registro con correo institucional, política de contraseña, rol ESTUDIANTE por defecto, correo duplicado y limitador de intentos por origen. | BE unit: RegisterRequestValidationTest, RegistrationServiceTest, RegistrationRateLimiterTest, ClientIpResolverTest, UserTest; IT: AuthRegisterIT, AuthRegisterRateLimitIT, UsersMigrationIT; FE: register.component, auth-api.service; E2E: `registro` | 40 | 26 | 10 | 5/5 | OK | [registro](video/entrega-3/registro/) (5) |
| PLAB-12 | HU-01b Inicio de sesión y acceso por rol | Login, refresh, logout, sesión única, mensaje genérico, corte inmediato tras baja, cookie HttpOnly, semillas de cuentas y guards/interceptor de Angular. | BE unit: AuthControllerTest, AuthServiceTest, SessionAccessPolicyTest, SessionValidationServiceTest, RefreshTokenTest, RefreshTokenCodecTest, JwtSecurityComponentsTest, ActiveSessionInterceptorTest, SameOriginGuardAndCookieTest, AccountProvisioningServiceTest, UserDirectoryServiceImplTest, SeedersTest; IT: AuthSessionIT, AuthSeedersIT, RefreshTokensMigrationIT; FE: login.component, auth.guards, auth.interceptor, auth.service; E2E: `login` | 106 | 47 | 39 | 13/13 | OK | [login](video/entrega-3/login/) (13) |
| PLAB-13 / PLAB-23 | HU-02a Crear y editar equipos; HU-02b Baja de equipo | Alta, edición e inventario de equipos, categorías semilla, baja lógica con bloqueo por préstamos activos y rechazo de las solicitudes afectadas. | BE unit: `catalog.*` (EquipmentServiceTest, EquipmentTest, CategoryServiceTest, etc.), EquipmentUsageServiceImplTest; IT: CatalogMigrationIT, EquipmentCatalogIT, EquipmentRetirementIT; FE: equipment-api.service, equipment-form.component, inventory.component; E2E: `gestion-catalogo`, `baja-equipo` | 73 | 58 | 34 | 15/15 | OK | [baja-equipo](video/entrega-3/baja-equipo/) (7) |
| PLAB-14 | HU-03 Consulta de disponibilidad | Búsqueda con disponibilidad por rango (total menos unidades retenidas por APROBADO/ENTREGADO), rango efectivo de retención y vista de búsqueda. | BE unit: EquipmentAvailabilityRequestValidationTest, EquipmentCatalogServiceImplTest, RetentionRangeTest; IT: EquipmentAvailabilityIT, EquipmentCommittedUnitsIT; FE: search.component; E2E: `consultar-disponibilidad` | 52 | 27 | 19 | 18/18 | OK (CA1 corregido, ver 6.1) | [consultar-disponibilidad](video/entrega-3/consultar-disponibilidad/) (1) |
| PLAB-15 | HU-04 Solicitud de préstamo | Creación de la solicitud, rango máximo de 7 días, unidades insuficientes, límite de 3 préstamos en curso, máquina de estados, calendario de servicio y concurrencia. | BE unit: LoanServiceTest, LoanStateMachineTest, LoanTest, LoanTransitionServiceTest, ServiceCalendarTest, LoanRequestValidationTest, LoanQueryServiceImplTest; IT: LoanControllerIT, LoansMigrationIT, LoanConcurrencyIT, LoanConditionalTransitionIT; FE: loan-request.component, my-requests.component, loan-api.service; E2E: `solicitar-prestamo` | 158 | 73 | 39 | 20/20 | OK | [solicitar-prestamo](video/entrega-3/solicitar-prestamo/) (20) |
| PLAB-17 / PLAB-18 | HU-05a Aprobar y rechazar con motivo | Bandeja del ENCARGADO, aprobación con retención de unidades, horario de aprobaciones, plazo de recogida (incluido el caso tardío), rechazo con motivo y permisos. | BE unit: LoanDecisionServiceTest, PickupDeadlinePolicyTest, LoanRejectionRequestValidationTest; IT: LoanApprovalIT; FE: inbox.component, inbox-loan-card.component; E2E: `aprobar-solicitud` | 52 | 45 | 25 | 18/18 | OK | no versionado |
| PLAB-20 | HU-05b Entrega de equipos | Entrega al estudiante dentro del plazo y del horario de servicio, fecha fin efectiva, rechazo de entregas con plazo vencido. | BE unit: LoanDeliveryServiceTest; IT: LoanDeliveryIT; FE: deliveries.component, delivery-errors; E2E: `entregar-equipos` | 16 | 17 | 11 | 15/15 | OK | no versionado |
| PLAB-21 | HU-05c Devolución de equipos | Devolución completa, liberación de unidades, observaciones y respuesta de la API. | BE unit: LoanReturnServiceTest, LoanReturnRequestValidationTest, LoanItemReturnTest; IT: LoanReturnIT, LoanItemReturnsMigrationIT; FE: returns.component, return-errors; E2E: `devolver-equipos` | 32 | 48 | 14 | 19/19 | OK | no versionado |
| PLAB-22 | HU-05d Devolución con daños | Estados DANADO y PERDIDO con observación obligatoria, resta de unidades del inventario y lista de préstamos APROBADO afectados. | BE unit: ReturnConditionTest (el resto de la lógica está en LoanReturnServiceTest/LoanReturnIT, contados en PLAB-21); E2E: `devolucion-con-danos` | 3 | 0 | 0 | 8/8 | OK | [devolucion-con-danos](video/entrega-3/devolucion-con-danos/) (8) |
| PLAB-16 | H-Alertas Base de alertas | Notificaciones por cambio de estado, campana con contador, bandeja, marcar como leída, alertas al ENCARGADO y exclusión del ADMIN. | BE unit: NotificationServiceTest, AlertPolicyTest, LoanAlertListenerTest; IT: NotificationIT, NotificationsMigrationIT; FE: notifications.component, notification-api.service, unread-count.service; E2E: `alertas` | 17 | 20 | 15 | 8/8 | OK | [alertas](video/entrega-3/alertas/) (8) |
| PLAB-19 | HU-05a.3 Rechazo automático «Sin resolver a tiempo» | Tarea interna protegida por CRON_SECRET (401 sin secreto), rechazo automático de SOLICITADO vencidas y liberación del límite de 3. | BE unit: InternalJobServiceTest, InternalJobAuthFilterTest, JobExecutorTest, LoanJobsTest, LoanSystemClosureServiceTest; IT: InternalJobsIT (compartida con PLAB-24); E2E: `rechazo-automatico` | 25 | 0 | 0 | 6/6 | OK | [rechazo-automatico](video/entrega-3/rechazo-automatico/) (6) |
| PLAB-24 | HU-05e Cierre de no recogidos | Cierre automático de APROBADO con plazo de recogida vencido (NO_RECOGIDO), liberación de unidades y alerta al ENCARGADO. | BE unit: LoanClosureSweepServiceTest, ClosureReasonTest; IT: InternalJobsIT (incluye cierre y rechazo automático); E2E: `cierre-no-recogidos` | 9 | 16 | 0 | 6/6 | OK | [cierre-no-recogidos](video/entrega-3/cierre-no-recogidos/) (6) |
| PLAB-25 | H-Demo Datos de demostración | Sembrado de 11 préstamos de demostración que cubren los estados, atomicidad e idempotencia. | BE unit: DemoLoansSeederTest; IT: DemoLoansSeederIT, DemoLoansSeederAtomicityIT | 8 | 11 | 0 | sin E2E | OK | no versionado |

Casos FE sin asignar a una funcionalidad concreta: los de componentes compartidos se cuentan en PLAB-9 / PLAB-10. Suma: unitarias BE 678, integración BE 402, FE 291.

Otros E2E no asignados a una historia numerada: 

| Spec | Qué se probó | Casos | Resultado | Video |
|---|---|---|---|---|
| `ciclo-prestamo` | Hito de la oleada 1: registro, login, catálogo, solicitud, aprobación, entrega, devolución y disponibilidad restituida; ciclo con desperfectos | 2 | OK | [video/entrega-3/ciclo-prestamo/](video/entrega-3/ciclo-prestamo/) |
| `rediseno-accesibilidad` | HU-UI-11 revisión final de accesibilidad | 16 | OK | no versionado |
| `rediseno-acceso` | HU-UI-08 pantallas de acceso (login y registro) responsive | 12 | OK | no versionado |
| `rediseno-catalogo` | rediseño del catálogo y búsqueda | 10 | OK | no versionado |
| `rediseno-inventario` | rediseño del inventario | 11 | OK | no versionado |
| `rediseno-layout` | layout, navegación y campana | 19 | OK | no versionado |
| `rediseno-solicitudes` | rediseño de solicitudes, bandeja y entregas | 15 | OK | no versionado |

## 5. Detalle de las pruebas E2E

Una fila por prueba (duración medida por Playwright). Las pruebas con reloj tardío y nocturno se ejecutaron en sus pilas dedicadas.

| Spec | Prueba | Resultado | Duración |
|---|---|---|---|
| alertas | PLAB-16 Alertas (campana, bandeja y marcar como leída) › CA1 - La campana muestra el contador de alertas sin leer y su nombre accesible | OK | 0.9 s |
| alertas | PLAB-16 Alertas (campana, bandeja y marcar como leída) › CA2 - La bandeja lista las alertas del titular: "Sin resolver a tiempo" y "No recogido", con equipo, fechas y motivo | OK | 0.7 s |
| alertas | PLAB-16 Alertas (campana, bandeja y marcar como leída) › CA3 - Marcar como leída baja el contador de la campana; "solo no leídas" y el estado vacío reflejan el cambio | OK | 1.2 s |
| alertas | PLAB-16 Alertas (campana, bandeja y marcar como leída) › CA4 - Un ENCARGADO recibe la alerta de "No recogido" con el estudiante, pero no la de "Sin resolver a tiempo" | OK | 0.7 s |
| alertas | PLAB-16 Alertas (campana, bandeja y marcar como leída) › CA5 - El ADMIN no recibe alertas de cierres automáticos; las del encargado tampoco se mezclan con las del titular | OK | 0.9 s |
| alertas | PLAB-16 Alertas (campana, bandeja y marcar como leída) › CA6 - Leer una alerta ajena responde 404 y leer dos veces la propia responde 204 las dos veces | OK | 1.0 s |
| alertas | PLAB-16 Alertas (campana, bandeja y marcar como leída) › CA7 - Sin alertas: la campana no muestra contador y la bandeja muestra el estado vacío | OK | 0.5 s |
| alertas | PLAB-16 Alertas (campana, bandeja y marcar como leída) › CA8 - A 360 px la campana y la bandeja caben sin desplazamiento horizontal y la campana es táctil (44 px) | OK | 0.7 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA1 - Aprobar: pasa a APROBADO con quien y cuándo, muestra el plazo de recogida y baja la disponibilidad @smoke | OK | 1.1 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA2 - Rechazar con motivo válido: pasa a RECHAZADO y el estudiante ve el motivo | OK | 1.2 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA3 - Motivo con menos de 10 o más de 250 caracteres muestra el mensaje y la solicitud sigue SOLICITADO | OK | 1.4 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA4 - Competencia por la última unidad: con A aprobada, aprobar B se bloquea con "Unidades insuficientes" | OK | 1.1 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA5 - Unidades comprometidas por otras aprobaciones: 3 unidades, 2 retenidas y una solicitud de 2 se bloquea | OK | 1.4 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA6 - Concurrencia: dos aprobaciones simultáneas por la última unidad, solo una pasa | OK | 1.2 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA7 - Doble aprobación de la misma solicitud: una responde 200 y la otra 409 sin duplicar la transición | OK | 1.3 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA8 - Solicitud que no está pendiente: aprobar un RECHAZADO o rechazar un APROBADO responde "Solo se resuelven solicitudes pendientes" | OK | 1.2 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA9 - Permisos: el ESTUDIANTE no ve la bandeja y la API responde 403 "Acceso denegado"; ENCARGADO y ADMIN sí | OK | 0.9 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA10 - Equipo en mantenimiento: aprobar se bloquea con "Equipo no disponible" y rechazar sí se permite | OK | 1.3 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA11 - Rango ya terminado o ya iniciado: aprobar se bloquea y la bandeja no lista esas SOLICITADO | OK | 0.9 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA12 - Inicio hoy sí se aprueba; la aprobación de 1 día de las 9:00 AM tiene plazo de 2 horas y no se cruza con otra del día siguiente | OK | 1.1 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA13 - Bandeja: filtros por estado y fechas, orden sin sufijo, paginación de 20 y rango inválido | OK | 2.6 s |
| aprobar-solicitud | HU-05a Aprobar o rechazar solicitudes › CA14 - Contrato: el backend acepta POST /approval con cuerpo {} y sin cuerpo, y /rejection exige el campo reason | OK | 1.3 s |
| aprobar-solicitud | HU-05a Plazo de recogida en hora de Bogotá con el navegador en otra zona › CA15 - El plazo se muestra a las 10:00 a. m. de Bogotá aunque el navegador esté en Tokio | OK | 0.8 s |
| aprobar-solicitud | HU-05a Aprobación tardía (después de las 3:00 PM) › CA16 - Un préstamo de 1 día aprobado después de las 3:00 PM tiene plazo hasta las 10:00 AM del día siguiente | Omitida en la corrida principal; ejecutada y OK en la pila tarde/noche | 0.0 s |
| aprobar-solicitud | HU-05a Aprobación tardía (después de las 3:00 PM) › CA17 - Retención que cruza al día siguiente: con B aprobada para mañana, aprobar A (1 día, hoy, tarde) se bloquea | Omitida en la corrida principal; ejecutada y OK en la pila tarde/noche | 0.0 s |
| aprobar-solicitud | HU-05a Aprobación fuera de horario (después de las 5:00 PM) › CA18 - A las 5:01 PM aprobar se bloquea con "Las aprobaciones se hacen de 8:00 AM a 5:00 PM" y rechazar sigue permitido | Omitida en la corrida principal; ejecutada y OK en la pila tarde/noche | 0.0 s |
| baja-equipo | PLAB-23 Baja de equipo › CA1 - Dar de baja un equipo sin préstamos activos: desaparece del inventario y del catálogo y sus DEVUELTO se conservan @smoke | OK | 1.0 s |
| baja-equipo | PLAB-23 Baja de equipo › CA2 - Con un préstamo ENTREGADO, APROBADO vigente o VENCIDO: "El equipo tiene préstamos activos" y el equipo sigue en el inventario | OK | 1.4 s |
| baja-equipo | PLAB-23 Baja de equipo › CA3 - Una SOLICITADO se rechaza completa con "Equipo dado de baja" aunque tenga otros equipos, y el estudiante ve el motivo | OK | 1.2 s |
| baja-equipo | PLAB-23 Baja de equipo › CA4 - Solicitar un equipo dado de baja responde "Equipo no disponible" y no se crea nada; el catálogo ya no lo lista | OK | 0.7 s |
| baja-equipo | PLAB-23 Baja de equipo › CA5 - Un ESTUDIANTE no puede dar de baja: 403 "Acceso denegado", sin enlace de inventario ni botón | OK | 0.7 s |
| baja-equipo | PLAB-23 Baja de equipo › CA6 - Una SOLICITADO con inicio pasado queda "Sin resolver a tiempo" con historial del sistema, sin contarse como rechazada por la baja | OK | 0.8 s |
| baja-equipo | PLAB-23 Baja de equipo › CA7 - Un APROBADO con el plazo de recogida vencido no bloquea la baja y luego se cierra como "No recogido" | OK | 0.8 s |
| ciclo-prestamo | Ciclo de préstamo completo (HU-01a, HU-03, HU-04, HU-05a, HU-05b, HU-05c) › CA1 - Del registro a la devolución: el estudiante pide, el encargado aprueba, entrega y recibe, y la disponibilidad se libera @smoke | OK | 2.7 s |
| ciclo-prestamo | Ciclo de préstamo completo (HU-01a, HU-03, HU-04, HU-05a, HU-05b, HU-05c) › CA2 - Ciclo con desperfectos: la devolución con observación cierra el préstamo y el estudiante ve el resultado por la API | OK | 1.5 s |
| cierre-no-recogidos | PLAB-24 Cierre de préstamos no recogidos › CA1 - Un APROBADO con el plazo vencido pasa a RECHAZADO "No recogido", con historial del sistema, y el estudiante lo ve @smoke | OK | 0.7 s |
| cierre-no-recogidos | PLAB-24 Cierre de préstamos no recogidos › CA2 - Un APROBADO con el plazo vigente no se cierra, ni con la tarea de recogida ni con la revisión diaria | OK | 0.8 s |
| cierre-no-recogidos | PLAB-24 Cierre de préstamos no recogidos › CA3 - La revisión diaria (00:05) no cierra un APROBADO por plazo vencido: eso lo hace solo la tarea de recogida | OK | 0.7 s |
| cierre-no-recogidos | PLAB-24 Cierre de préstamos no recogidos › CA4 - El titular y los ENCARGADOs reciben la alerta "Préstamo no recogido" con equipo, fechas y motivo; el ADMIN no | OK | 0.8 s |
| cierre-no-recogidos | PLAB-24 Cierre de préstamos no recogidos › CA5 - Un préstamo ENTREGADO no se cierra por no recogido | OK | 0.8 s |
| cierre-no-recogidos | PLAB-24 Cierre de préstamos no recogidos › CA6 - Tras el cierre las unidades quedan libres, el estudiante puede volver a solicitar y la entrega del cerrado responde 409 | OK | 0.8 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › CA1 - Buscar "cámara" en un rango muestra 2 de 3 unidades con un APROBADO que se cruza | OK (repetición tras corregir la aserción) | 0.9 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › CA2 - El día en que termina un préstamo todavía retiene su unidad y al día siguiente ya no | OK | 0.6 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › CA3 - Una solicitud SOLICITADO en el mismo rango no retiene unidades | OK | 0.5 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › CA4 - Un préstamo ENTREGADO con fecha fin pasada sin devolver sigue reteniendo unidades | OK | 0.5 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › CA4b - La disponibilidad nunca se muestra negativa: 2 unidades retenidas de un total de 1 dan 0 | OK | 0.5 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › CA4c - Un APROBADO de un día aprobado a las 5:00 PM retiene su unidad al día siguiente | OK | 0.5 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › CA5 - Filtrar por la categoría "Audiovisual" muestra solo sus 2 equipos @smoke | OK | 0.6 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › CA6 - Un equipo en MANTENIMIENTO se ve "No disponible" y el dado de baja no aparece | OK | 0.5 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › CA7 - Un rango de 8 días muestra "El rango máximo es de 7 días" y no ejecuta la búsqueda | OK | 0.7 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › CA8 - Un rango invertido muestra "La fecha fin no puede ser anterior a la fecha inicio" | OK | 0.6 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › CA9 - Una fecha de inicio anterior a hoy muestra "La fecha de inicio no puede ser anterior a hoy" | OK | 0.6 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › Servidor - los errores 400 por campo de la API se muestran bajo el campo correcto | OK | 0.6 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › API - GET /api/equipment valida el rango y devuelve el error en el campo que indica el contrato | OK | 0.1 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › Complementaria - Solicitar solo aparece para ESTUDIANTE con unidades y lleva equipo y rango | OK | 0.6 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › Complementaria - ENCARGADO consulta la disponibilidad pero no ve Solicitar | OK | 0.5 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › Complementaria - Sin coincidencias se muestra el estado vacío | OK | 0.5 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › Complementaria - La paginación pide 12 por página y navega entre páginas | OK | 0.8 s |
| consultar-disponibilidad | HU-03 Consulta de disponibilidad › Complementaria - Un fallo del servidor muestra el error y permite reintentar | OK | 0.6 s |
| devolucion-con-danos | PLAB-22 Devolución con daños o pérdidas › CA1 - Devolver 2 unidades DAÑADAS con observación: el total baja de 5 a 3 y quedan 3 disponibles @smoke | OK | 1.1 s |
| devolucion-con-danos | PLAB-22 Devolución con daños o pérdidas › CA2 - Devolución mixta (1 en buen estado y 1 PERDIDA): el total baja de 5 a 4 y quedan 4 disponibles | OK | 1.1 s |
| devolucion-con-danos | PLAB-22 Devolución con daños o pérdidas › CA3 - Unidades DAÑADAS o PERDIDAS sin observación: "La observación es obligatoria" y nada cambia | OK | 1.0 s |
| devolucion-con-danos | PLAB-22 Devolución con daños o pérdidas › CA4 - Si el total llega a 0 el equipo aparece "No disponible" en el catálogo y en el inventario | OK | 1.3 s |
| devolucion-con-danos | PLAB-22 Devolución con daños o pérdidas › CA5 - Aviso de afectados: un APROBADO que pide más unidades de las que quedan se lista y no se rechaza | OK | 1.2 s |
| devolucion-con-danos | PLAB-22 Devolución con daños o pérdidas › CA6 - Un APROBADO con el plazo de recogida vencido no se lista como afectado | OK | 0.9 s |
| devolucion-con-danos | PLAB-22 Devolución con daños o pérdidas › CA7 - Un ESTUDIANTE no puede registrar devoluciones con daños: 403 "Acceso denegado" y el total no cambia | OK | 0.8 s |
| devolucion-con-danos | PLAB-22 Devolución con daños o pérdidas › CA8 - Devolución sin daños no muestra aviso de afectados y los desperfectos no restan unidades | OK | 1.0 s |
| devolver-equipos | HU-05c Registrar la devolución › CA1 - Devolución en buen estado: pasa a DEVUELTO con fecha, hora y encargado, y las 5 unidades quedan disponibles @smoke | OK | 1.3 s |
| devolver-equipos | HU-05c Registrar la devolución › CA2 - Unidades con desperfectos: 1 BUENO y 1 CON_DESPERFECTOS con observación pasa a DEVUELTO y quedan las 5 unidades | OK | 1.1 s |
| devolver-equipos | HU-05c Registrar la devolución › CA3 - CON_DESPERFECTOS sin observación: "La observación es obligatoria" y el estado no cambia | OK | 1.1 s |
| devolver-equipos | HU-05c Registrar la devolución › CA3b - Cantidades que no suman: "Las unidades indicadas no coinciden con las prestadas" y el estado no cambia | OK | 1.1 s |
| devolver-equipos | HU-05c Registrar la devolución › CA4 - Préstamo no entregado: "El préstamo no ha sido entregado" (409), no se lista para devolver y el estado no cambia | OK | 0.9 s |
| devolver-equipos | HU-05c Registrar la devolución › CA4b - Lista desactualizada: si otro encargado ya devolvió, la pantalla avisa "El préstamo no ha sido entregado" y permite actualizar | OK | 1.2 s |
| devolver-equipos | HU-05c Registrar la devolución › CA5 - Préstamo VENCIDO: se filtra, se devuelve con las 2 unidades BUENO, pasa a DEVUELTO y deja de retener unidades | OK | 0.9 s |
| devolver-equipos | HU-05c Registrar la devolución › CA5a - La devolución libera la retención: con fecha fin pasada, la disponibilidad futura pasa de 3 a 5 unidades en el catálogo | OK | 1.1 s |
| devolver-equipos | HU-05c Registrar la devolución › CA6 - ESTUDIANTE sin acceso: sin enlace, la ruta lleva a "Acceso denegado" y la API responde 403 "Acceso denegado" | OK | 1.0 s |
| devolver-equipos | HU-05c Registrar la devolución › CA7 - Doble devolución concurrente: una gana (200), la otra recibe 409 y el préstamo queda DEVUELTO una sola vez | OK | 1.0 s |
| devolver-equipos | HU-05c Registrar la devolución › CA8 - Detalle con returns: el estudiante titular ve el resultado por ítem y condición; uno ajeno recibe 404; Mis solicitudes lo muestra DEVUELTO | OK | 1.0 s |
| devolver-equipos | HU-05c Registrar la devolución › CA9 - Condiciones mal escritas ("DAÑADO" con tilde, "bueno", "Perdido") se rechazan con 400 MALFORMED_REQUEST y el préstamo no cambia; la pantalla ofrece dañadas y perdidas (PLAB-22) | OK | 0.9 s |
| devolver-equipos | HU-05c Registrar la devolución › CA10 - ADMIN también registra devoluciones (RN-05c.6) | OK | 0.9 s |
| devolver-equipos | HU-05c Registrar la devolución › CA11 - Contrato del listado: el resumen trae estado, fecha fin e ítems (sin effectiveEndDate) y la pantalla muestra la fecha fin pactada | OK | 0.9 s |
| devolver-equipos | HU-05c Registrar la devolución › CA12 - Responsive a 360 px: tarjetas sin desplazamiento horizontal, también con el formulario abierto | OK | 1.1 s |
| devolver-equipos | HU-05c Registrar la devolución › CA12 - Responsive a 767 px: tarjetas sin desplazamiento horizontal, también con el formulario abierto | OK | 1.2 s |
| devolver-equipos | HU-05c Registrar la devolución › CA12 - Responsive a 768 px: tabla sin desplazamiento horizontal, también con el formulario abierto | OK | 1.1 s |
| devolver-equipos | HU-05c Registrar la devolución › CA12 - Responsive a 1024 px: tabla sin desplazamiento horizontal, también con el formulario abierto | OK | 1.1 s |
| devolver-equipos | HU-05c Registrar la devolución › CA12 - Responsive a 1440 px: tabla sin desplazamiento horizontal, también con el formulario abierto | OK | 1.1 s |
| entregar-equipos | HU-05b Entregar equipos › CA1 - Entrega correcta: pasa a ENTREGADO con fecha, hora, encargado y fecha fin efectiva, y el estudiante lo ve @smoke | OK | 1.6 s |
| entregar-equipos | HU-05b Entregar equipos › CA2 - Préstamo no aprobado: "Solo se entregan préstamos aprobados", el estado no cambia y no se lista para entregar | OK | 0.9 s |
| entregar-equipos | HU-05b Entregar equipos › CA3 - Entrega antes del inicio: "El préstamo aún no inicia" y el préstamo sigue APROBADO | OK | 1.0 s |
| entregar-equipos | HU-05b Entregar equipos › CA5 - Plazo de recogida vencido: "Solo se entregan préstamos aprobados"; un NO_RECOGIDO ya cerrado tampoco se entrega | OK | 1.1 s |
| entregar-equipos | HU-05b Entregar equipos › CA6 - ESTUDIANTE sin acceso: la pantalla lleva a "Acceso denegado", no hay enlace y la API responde 403 | OK | 0.9 s |
| entregar-equipos | HU-05b Entregar equipos › CA7 - Unidades retenidas: tras la entrega la disponibilidad del rango sigue en 3 de 5 | OK | 0.9 s |
| entregar-equipos | HU-05b Entregar equipos › CA8 - Entrega tardía (plazo cruzado a otro día): la fecha fin efectiva es el día de la entrega | OK | 1.0 s |
| entregar-equipos | HU-05b Entregar equipos › CA9 - Total del equipo que no cubre la cantidad: "Unidades insuficientes" con el detalle y el préstamo sigue APROBADO | OK | 1.0 s |
| entregar-equipos | HU-05b Entregar equipos › CA10 - Doble entrega concurrente: una gana (200) y la otra recibe 409 y el préstamo queda ENTREGADO una sola vez | OK | 0.8 s |
| entregar-equipos | HU-05b Entregar equipos › CA11 - Lista desactualizada: si otro encargado ya entregó, la pantalla avisa y permite actualizar la lista | OK | 1.1 s |
| entregar-equipos | HU-05b Entregar equipos › CA12 - Contrato: el resumen del listado trae pickupDeadline y el listado de entregas no pide el detalle por fila | OK | 0.7 s |
| entregar-equipos | HU-05b Entregar equipos › CA13 - Responsive: tabla desde 768 px y tarjetas apiladas por debajo, sin scroll horizontal | OK | 1.1 s |
| entregar-equipos | HU-05b Entregar equipos › CA14 - Paginación: más de 20 aprobados se reparten en páginas de 20 y se navega entre ellas | OK | 2.0 s |
| entregar-equipos | HU-05b Entregar equipos › CA15 - Diseño y accesibilidad: tabla con encabezados y nombre accesible, un único h1 y botón Entregar con nombre propio | OK | 0.7 s |
| entregar-equipos | HU-05b Entrega fuera del horario de servicio (después de las 5:00 PM) › CA4 - A las 5:01 PM entregar se bloquea con "El servicio inicia a las 8:00 AM" (texto provisional P-E2-4) aunque el plazo siga abierto | Omitida en la corrida principal; ejecutada y OK en la pila tarde/noche | 0.0 s |
| gestion-catalogo | HU-02a Crear y editar equipos del catálogo › CA1 - ENCARGADO crea "Portátil Lenovo" con 5 unidades y aparece en el inventario @smoke | OK | 1.2 s |
| gestion-catalogo | HU-02a Crear y editar equipos del catálogo › CA2 - Un código de inventario duplicado se rechaza con "El código de inventario ya existe" | OK | 1.1 s |
| gestion-catalogo | HU-02a Crear y editar equipos del catálogo › CA3 - Un equipo con 0 unidades se rechaza con "Las unidades deben ser al menos 1" | OK | 0.8 s |
| gestion-catalogo | HU-02a Crear y editar equipos del catálogo › CA4 - Reducir unidades por debajo de lo comprometido muestra "Hay 3 unidades comprometidas" (respuesta simulada, A-5) | OK | 1.0 s |
| gestion-catalogo | HU-02a Crear y editar equipos del catálogo › CA5 - Un equipo DISPONIBLE pasado a MANTENIMIENTO se muestra como "No disponible" | OK | 1.1 s |
| gestion-catalogo | HU-02a Crear y editar equipos del catálogo › CA6 - ESTUDIANTE no gestiona el catálogo y ve "Acceso denegado" | OK | 0.6 s |
| gestion-catalogo | HU-02a Crear y editar equipos del catálogo › Complementaria - Editar con una versión desactualizada recarga el inventario y avisa del conflicto | OK | 1.1 s |
| gestion-catalogo | HU-02a Crear y editar equipos del catálogo › Complementaria - La paginación del inventario coincide con la página real de la API | OK | 0.8 s |
| login | HU-01b Inicio de sesión y acceso según rol › CA1 - ESTUDIANTE inicia sesión y accede a las funciones de ESTUDIANTE @smoke | OK | 0.5 s |
| login | HU-01b Inicio de sesión y acceso según rol › CA1 - ENCARGADO sembrado inicia sesión y accede a las funciones de ENCARGADO @smoke | OK | 0.6 s |
| login | HU-01b Inicio de sesión y acceso según rol › CA2 - Contraseña equivocada no da acceso y muestra "Credenciales inválidas" | OK | 0.4 s |
| login | HU-01b Inicio de sesión y acceso según rol › CA2b - Correo inexistente muestra exactamente el mismo mensaje "Credenciales inválidas" | OK | 0.4 s |
| login | HU-01b Inicio de sesión y acceso según rol › CA3 - ESTUDIANTE que intenta una acción de ENCARGADO ve "Acceso denegado" | OK | 0.5 s |
| login | HU-01b Inicio de sesión y acceso según rol › CA4 - Sin sesión se pide iniciar sesión y no se ve ningún dato | OK | 0.3 s |
| login | HU-01b Inicio de sesión y acceso según rol › CA5 - La cuenta ADMIN inicial inicia sesión y accede a las funciones de ADMIN @smoke | OK | 0.6 s |
| login | HU-01b Inicio de sesión y acceso según rol › Sesión - recargar la página restaura la sesión con la cookie de renovación | OK | 0.5 s |
| login | HU-01b Inicio de sesión y acceso según rol › Sesión - el refresh token va en cookie HttpOnly y el access token no se guarda en el navegador | OK | 0.5 s |
| login | HU-01b Inicio de sesión y acceso según rol › Sesión - cerrar sesión revoca la sesión y las rutas protegidas vuelven a pedir inicio de sesión | OK | 0.5 s |
| login | HU-01b Inicio de sesión y acceso según rol › Sesión - tras iniciar sesión se vuelve a la ruta que se había pedido | OK | 0.4 s |
| login | HU-01b Inicio de sesión y acceso según rol › Sesión - la cuenta recién registrada inicia sesión desde el aviso de registro | OK | 0.6 s |
| login | HU-01b Inicio de sesión y acceso según rol › Sesión - un segundo inicio de sesión desplaza al primero y no se restaura al recargar | OK | 0.5 s |
| rechazo-automatico | PLAB-19 Rechazo automático "Sin resolver a tiempo" y tareas internas › CA1 - Una solicitud con inicio ayer pasa a RECHAZADO "Sin resolver a tiempo", con historial del sistema, y el estudiante lo ve y recibe la alerta @smoke | OK | 0.8 s |
| rechazo-automatico | PLAB-19 Rechazo automático "Sin resolver a tiempo" y tareas internas › CA2 - Una solicitud con inicio hoy no se cierra: sigue SOLICITADO y sin alerta | OK | 0.8 s |
| rechazo-automatico | PLAB-19 Rechazo automático "Sin resolver a tiempo" y tareas internas › CA3 - Ejecutar la revisión dos veces deja un solo historial de rechazo y una sola alerta | OK | 0.8 s |
| rechazo-automatico | PLAB-19 Rechazo automático "Sin resolver a tiempo" y tareas internas › CA4 - La solicitud vencida cerrada por el sistema no ocupa el cupo: el estudiante conserva sus 3 solicitudes en curso reales | OK | 0.9 s |
| rechazo-automatico | PLAB-19 Rechazo automático "Sin resolver a tiempo" y tareas internas › CA5 - Endpoint interno: sin secreto, secreto incorrecto o vacío responden 401 INVALID_CRON_SECRET; un nombre desconocido, 404 solo con el secreto válido | OK | 0.2 s |
| rechazo-automatico | PLAB-19 Rechazo automático "Sin resolver a tiempo" y tareas internas › CA6 - Un access token de ADMIN o de ENCARGADO no sirve en /api/internal/** | OK | 0.3 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA1 - Lista manual: inicio de sesión y registro a 360, 768, 1024 y 1440 px | OK | 1.3 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA1 - Lista manual: catálogo y solicitud de préstamo del estudiante | OK | 2.5 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA1 - Lista manual: mis solicitudes con todos los estados | OK | 1.4 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA1 - Lista manual: mis solicitudes vacío y filtro sin resultados | OK | 0.7 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA1 - Lista manual: inventario y formulario de equipo del encargado | OK | 3.9 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA1 - Lista manual: bandeja de solicitudes y devoluciones del encargado | OK | 2.9 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA9 - HU-UI-15: la bandeja es tabla desde 768 px y tarjetas apiladas por debajo, con confirmación y rechazo abiertos | OK | 1.3 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA1 - Lista manual: acceso denegado y página no encontrada | OK | 0.8 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA1 - Lista manual: menú móvil abierto a 360 px | OK | 0.8 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA2 - Un único h1 por pantalla y sin saltos de nivel (estructura de encabezados) | OK | 0.7 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA3 - La marca conserva app-title y no es un encabezado | OK | 0.5 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA4 - El error de validación se anuncia en un único role="alert" y el foco va al primer campo inválido | OK | 0.2 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA5 - Sin herramienta automática: ninguna dependencia de axe en el frontend ni en e2e | OK | 0.1 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA6 - Movimiento reducido: las transiciones de los controles duran 0 s | OK | 0.2 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA8 - La revisión detecta defectos inyectados (la lista manual no da falsos positivos de cumplimiento) | OK | 0.3 s |
| rediseno-accesibilidad | HU-UI-11 Revisión final de accesibilidad › CA7 - Foco visible en la escala de grises (no depende del color) | OK | 0.2 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA1 - Inicio de sesión sin desplazamiento horizontal y con controles de 44 px a 360 px | OK | 0.2 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA2 - Registro sin desplazamiento horizontal y con controles de 44 px a 360 px | OK | 0.2 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA1 - Inicio de sesión sin desplazamiento horizontal y con controles de 44 px a 768 px | OK | 0.2 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA2 - Registro sin desplazamiento horizontal y con controles de 44 px a 768 px | OK | 0.2 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA1 - Inicio de sesión sin desplazamiento horizontal y con controles de 44 px a 1024 px | OK | 0.3 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA2 - Registro sin desplazamiento horizontal y con controles de 44 px a 1024 px | OK | 0.2 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA1 - Inicio de sesión sin desplazamiento horizontal y con controles de 44 px a 1440 px | OK | 0.2 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA2 - Registro sin desplazamiento horizontal y con controles de 44 px a 1440 px | OK | 0.3 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA3 - Campos vacíos: errores por campo, aria-invalid y foco en el primero | OK | 0.3 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA4 - Registro con errores enfoca el primer campo inválido | OK | 0.2 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA5 - Credenciales inválidas con aviso genérico, icono y role alert | OK | 0.3 s |
| rediseno-acceso | HU-UI-08 Acceso: inicio de sesión y registro › CA6 - Enlaces entre flujos y aviso de cuenta creada | OK | 0.3 s |
| rediseno-catalogo | HU-UI-05 y HU-UI-10 Catálogo con búsqueda, filtros e indicador de unidades › CA1 - Tabla o tarjetas apiladas y filtros a 360 px | OK | 0.7 s |
| rediseno-catalogo | HU-UI-05 y HU-UI-10 Catálogo con búsqueda, filtros e indicador de unidades › CA1 - Tabla o tarjetas apiladas y filtros a 768 px | OK | 0.5 s |
| rediseno-catalogo | HU-UI-05 y HU-UI-10 Catálogo con búsqueda, filtros e indicador de unidades › CA1 - Tabla o tarjetas apiladas y filtros a 1024 px | OK | 0.6 s |
| rediseno-catalogo | HU-UI-05 y HU-UI-10 Catálogo con búsqueda, filtros e indicador de unidades › CA1 - Tabla o tarjetas apiladas y filtros a 1440 px | OK | 0.6 s |
| rediseno-catalogo | HU-UI-05 y HU-UI-10 Catálogo con búsqueda, filtros e indicador de unidades › CA2 - Filtros en móvil: el panel se cierra al buscar y el contador muestra 1 filtro | OK | 0.9 s |
| rediseno-catalogo | HU-UI-05 y HU-UI-10 Catálogo con búsqueda, filtros e indicador de unidades › CA3 - Rango inválido: mensaje con icono junto al campo, sin búsqueda y con foco en el campo | OK | 0.7 s |
| rediseno-catalogo | HU-UI-05 y HU-UI-10 Catálogo con búsqueda, filtros e indicador de unidades › CA4 - Filas: categoría, disponibilidad e indicador de unidades (HU-UI-10) | OK | 0.6 s |
| rediseno-catalogo | HU-UI-05 y HU-UI-10 Catálogo con búsqueda, filtros e indicador de unidades › CA5 - El ENCARGADO ve la disponibilidad sin "Solicitar" | OK | 0.5 s |
| rediseno-catalogo | HU-UI-05 y HU-UI-10 Catálogo con búsqueda, filtros e indicador de unidades › CA6 - Sin resultados y error con reintento usan los estados de pantalla | OK | 0.7 s |
| rediseno-catalogo | HU-UI-05 y HU-UI-10 Catálogo con búsqueda, filtros e indicador de unidades › CA7 - Paginador y foco por teclado a 360 px | OK | 0.5 s |
| rediseno-inventario | HU-UI-09 Inventario y formulario de equipo › CA1 - Inventario sin desplazamiento horizontal y en su forma correcta a 360 px | OK | 1.0 s |
| rediseno-inventario | HU-UI-09 Inventario y formulario de equipo › CA1 - Inventario sin desplazamiento horizontal y en su forma correcta a 768 px | OK | 0.6 s |
| rediseno-inventario | HU-UI-09 Inventario y formulario de equipo › CA1 - Inventario sin desplazamiento horizontal y en su forma correcta a 1024 px | OK | 0.6 s |
| rediseno-inventario | HU-UI-09 Inventario y formulario de equipo › CA1 - Inventario sin desplazamiento horizontal y en su forma correcta a 1440 px | OK | 0.6 s |
| rediseno-inventario | HU-UI-09 Inventario y formulario de equipo › CA2 - Etiquetas de estado con icono y texto exactos | OK | 1.2 s |
| rediseno-inventario | HU-UI-09 Inventario y formulario de equipo › CA3 - Formulario en una columna y error accesible a 360 px | OK | 0.9 s |
| rediseno-inventario | HU-UI-09 Inventario y formulario de equipo › CA3 - Formulario en dos columnas y error accesible a 768 px | OK | 0.7 s |
| rediseno-inventario | HU-UI-09 Inventario y formulario de equipo › CA3 - Formulario en dos columnas y error accesible a 1024 px | OK | 0.8 s |
| rediseno-inventario | HU-UI-09 Inventario y formulario de equipo › CA3 - Formulario en dos columnas y error accesible a 1440 px | OK | 0.8 s |
| rediseno-inventario | HU-UI-09 Inventario y formulario de equipo › CA4 - Conflicto de edición: cierra el formulario, avisa con icono y recarga la tabla | OK | 0.7 s |
| rediseno-inventario | HU-UI-09 Inventario y formulario de equipo › CA5 - Paginador conserva ids y textos | OK | 0.7 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA1 - Menú compacto en móvil (360 px) para ESTUDIANTE | OK | 0.7 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA2 - Navegación completa en escritorio (1440 px) para ENCARGADO | OK | 0.5 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA3 - Marco sin desplazamiento horizontal a 360 px | OK | 0.6 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA3 - Marco sin desplazamiento horizontal a 768 px | OK | 0.5 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA3 - Marco sin desplazamiento horizontal a 1024 px | OK | 0.5 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA3 - Marco sin desplazamiento horizontal a 1440 px | OK | 0.5 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA4 - Ancho máximo del contenido a 1440 px | OK | 0.5 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA5 - Saltar al contenido con el teclado | OK | 0.2 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA6 - Foco visible en la cabecera a 360 px | OK | 0.2 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA7 - Marca sin encabezado conserva app-title | OK | 0.2 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA8 - Ruta inexistente a 360 px | OK | 0.2 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA9 - Acceso denegado a 360 px | OK | 0.4 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA8 - Ruta inexistente a 768 px | OK | 0.2 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA9 - Acceso denegado a 768 px | OK | 0.4 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA8 - Ruta inexistente a 1024 px | OK | 0.2 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA9 - Acceso denegado a 1024 px | OK | 0.4 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA8 - Ruta inexistente a 1440 px | OK | 0.2 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA9 - Acceso denegado a 1440 px | OK | 0.4 s |
| rediseno-layout | HU-UI-04 y HU-UI-12 Layout, navegación y páginas de error › CA10 - Movimiento reducido sin transiciones en el menú | OK | 0.2 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA1 - Formulario con tres equipos: orden, filas apiladas y sin desplazamiento a 360 px | OK | 1.0 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA1 - Formulario con tres equipos: orden, filas apiladas y sin desplazamiento a 768 px | OK | 0.8 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA1 - Formulario con tres equipos: orden, filas apiladas y sin desplazamiento a 1024 px | OK | 0.8 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA1 - Formulario con tres equipos: orden, filas apiladas y sin desplazamiento a 1440 px | OK | 0.9 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA2 - Con errores el foco pasa al primer campo inválido, enlazado a su mensaje | OK | 1.0 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA3 - Unidades insuficientes: detalle junto al equipo y error general con su código | OK | 0.7 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA4 - Límite de 3 préstamos: error con enlace "Ver mis solicitudes" | OK | 0.8 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA5 - Aviso por préstamo vencido: informativo, con role=status y visible sin desplazarse a 1024 px | OK | 0.7 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA6 - Mis solicitudes: filas apiladas, fecha fin solo en ENTREGADO y VENCIDO, sin desplazamiento a 360 px | OK | 1.1 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA6 - Mis solicitudes: tabla, fecha fin solo en ENTREGADO y VENCIDO, sin desplazamiento a 768 px | OK | 1.0 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA6 - Mis solicitudes: tabla, fecha fin solo en ENTREGADO y VENCIDO, sin desplazamiento a 1024 px | OK | 1.0 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA6 - Mis solicitudes: tabla, fecha fin solo en ENTREGADO y VENCIDO, sin desplazamiento a 1440 px | OK | 0.9 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA7 - Filtro por estado, lista vacía con "Nueva solicitud" y paginador conservado | OK | 1.4 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA8 - Sin solicitudes: texto actual y enlace "Nueva solicitud" bien visible | OK | 0.6 s |
| rediseno-solicitudes | HU-UI-06 y HU-UI-07 Solicitud de préstamo y Mis solicitudes › CA9 - Banner de solicitud creada tras el envío | OK | 0.7 s |
| registro | HU-01a Registro de cuenta de estudiante › CA1 - Registro correcto crea la cuenta y lleva a iniciar sesión @smoke | OK | 0.4 s |
| registro | HU-01a Registro de cuenta de estudiante › CA2 - Correo ya registrado muestra "Ya existe una cuenta asociada a ese correo" | OK | 0.3 s |
| registro | HU-01a Registro de cuenta de estudiante › CA3 - Correo no institucional muestra "Usa tu correo institucional" | OK | 0.3 s |
| registro | HU-01a Registro de cuenta de estudiante › CA4 - Contraseña "abc123" muestra el mensaje de política de contraseña | OK | 0.3 s |
| registro | HU-01a Registro de cuenta de estudiante › CA5 - Sin elección de rol: la cuenta nace como ESTUDIANTE | OK | 0.4 s |
| salud | Infraestructura: prueba de humo de salud @smoke › CA1 - La API responde UP en /api/actuator/health | OK | 0.1 s |
| salud | Infraestructura: prueba de humo de salud @smoke › CA2 - La aplicación web carga y muestra el título | OK | 0.2 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA1 - Solicitud correcta: nace SOLICITADO y aparece en mis solicitudes @smoke | OK | 0.8 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA2 - Sin unidades suficientes muestra el detalle y no crea la solicitud | OK | 1.0 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA3 - Rango de 8 días muestra "El rango máximo es de 7 días" y no se envía | OK | 0.9 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA4 - Rango de 7 días se acepta y crea la solicitud | OK | 0.8 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA5 - Fecha fin anterior a inicio muestra el error y no se envía | OK | 0.8 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA6 - Inicio en el pasado muestra "La fecha de inicio no puede ser anterior a hoy" | OK | 0.8 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA7 - Varios equipos y uno sin unidades: no se crea nada y B indica "Unidades insuficientes" | OK | 1.0 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA8 - Equipo en mantenimiento: no se puede solicitar y responde "Equipo no disponible" | OK | 1.0 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA9 - Cantidad 0 muestra "La cantidad debe ser al menos 1" y no crea la solicitud | OK | 0.8 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA10 - La solicitud SOLICITADO se ve en la lista de mis solicitudes con su estado | OK | 0.6 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA11 - Una solicitud rechazada muestra su estado y el motivo | OK | 0.7 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA12 - El tercer préstamo en curso se permite | OK | 0.9 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA13 - El cuarto préstamo en curso se bloquea con "Ya tienes 3 préstamos en curso" | OK | 1.2 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA14 - Un préstamo devuelto libera cupo y la nueva solicitud se crea | OK | 0.9 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA15 - Un préstamo rechazado libera cupo y la nueva solicitud se crea | OK | 1.0 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › CA16 - Un préstamo cancelado libera cupo y la nueva solicitud se crea | OK | 0.9 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › Complementaria - Con un préstamo VENCIDO sin devolver no se puede solicitar (OVERDUE_LOAN_PENDING) | OK | 0.9 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › Complementaria - El detalle de un préstamo ajeno responde 404 a un ESTUDIANTE | OK | 0.8 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › Complementaria - Un ENCARGADO no puede solicitar: la API responde 403 y la pantalla niega el acceso | OK | 0.5 s |
| solicitar-prestamo | HU-04 Solicitud de préstamo › Complementaria - El filtro por estado de mis solicitudes envía status y ordena por fecha de inicio | OK | 0.9 s |

## 6. Fallos, omitidas y exclusiones (sin ocultar nada)

### 6.1 Hallazgo: aserción obsoleta de E2E `consultar-disponibilidad` CA1 (corregida)

- Prueba: `tests/consultar-disponibilidad.spec.ts` « HU-03 Consulta de disponibilidad › CA1 - Buscar "cámara" en un rango muestra 2 de 3 unidades con un APROBADO que se cruza ».
- En la corrida principal falló en `expect(body.content[0]).not.toHaveProperty('totalUnits')`: `Expected path: not "totalUnits"`, `Received value: 3`. Se reprodujo en una segunda ejecución aislada, por lo que no era intermitente.
- Causa: `GET /api/equipment` devuelve `totalUnits` en cada resultado desde PLAB-22 (contrato 0.9.0, `EquipmentAvailabilityResponse`). La prueba conservaba la aserción antigua de que ese campo no existe. Era un desfase de la prueba respecto del contrato, no un defecto del producto.
- Corrección (solo en la prueba, sin tocar código productivo): la aserción exige ahora que `totalUnits` exista, sea un entero, sea igual a las unidades totales del equipo creado (3) y no sea menor que `availableUnits`. El resto del caso y los testids no cambiaron.
- Repetición real (pila aislada `prestalab-qa14`, perfil `dev,e2e`, reloj 09:00, `--workers=1`, headless): `consultar-disponibilidad` completa 18 de 18 OK (12.0 s); `consultar-disponibilidad` junto con `solicitar-prestamo` 38 de 38 OK (27.1 s). La pila se apagó con `docker compose down -v`.

### 6.2 Omitidas

Ninguna prueba quedó sin ejecutar. Las 4 que la corrida principal marcó como omitidas (`E2E_BASE_URL_TARDE` y `E2E_BASE_URL_NOCHE` sin definir) se ejecutaron en sus pilas y pasaron: aprobar-solicitud CA16 y CA17 (reloj 15:02), aprobar-solicitud CA18 y entregar-equipos CA4 (reloj 17:01). Cada una exige estar dentro de su ventana de reloj; las ejecuciones ocurrieron dentro de ella.

### 6.3 Pruebas de sesión expirada y timeouts (fuera de alcance del reporte)

- E2E: no hay ninguna con esas palabras en el título, el describe ni el nombre del spec; por tanto no se excluyó ninguna.
- Backend y frontend: no existen clases dedicadas y fácilmente separables (los métodos de sesión expirada conviven con otros en clases como `AuthSessionIT` o `AuthServiceTest`). Se ejecutaron todas, **pasaron** y se marcan aquí como «de sesión expirada/timeout, fuera de alcance del reporte» (selección por nombre de método):

| Clase | Métodos |
|---|---|
| AuthControllerTest | refreshWithoutCookieIsHandledByTheServiceAsExpired |
| AuthServiceTest | refreshWithAnUnknownTokenIsSessionExpired, loginClosesAnExpiredOpenSessionAsExpiredNotReplaced, refreshWithoutACookieIsSessionExpired, refreshOfALoggedOutSessionIsSessionExpired, refreshRotatesTheTokenAndSlidesTheExpiry, refreshOfAnInactiveSessionRevokesItAsExpired |
| SessionAccessPolicyTest | deletedSessionRowIsExpired, sessionAtOrPastItsMaxLifetimeIsExpired, openAndUnexpiredSessionIsActive, revokedWithoutReasonIsExpired |
| SessionValidationServiceTest | loggedOutSessionIsExpired, missingSessionOrSessionOfAnotherUserIsExpired, sessionPastItsMaxLifetimeIsExpired |
| RefreshTokenTest | slidingExpiryNeverExceedsTheMaxLifetime, rotateKeepsThePreviousHashAndSlidesTheExpiryUpToTheMaxLifetime, expiredOnlyForASessionThatAlreadyExpired, openFixesSlidingExpiryAndMaxLifetimeTruncatedToSeconds, rotateRejectsTheSameHashAnExpiredOrARevokedSession |
| JwtSecurityComponentsTest | expirationIsTrimmedToTheSessionMaxLifetime, decoderUsesTheSameClockSoAShiftedClockDoesNotMakeTokensLookExpired, tokenIsRejectedAfterExpirationPlusTheThirtySecondSkew |
| SameOriginGuardAndCookieTest | cookieIsHttpOnlySecureStrictOnTheAuthPathAndExpiresWithTheToken, clearedCookieHasMaxAgeZeroAndNeverAnEmptyOrNegativeLifetimeOnExpiredTokens |
| AuthSessionIT | anExpiredOrInvalidBearerTokenNeverBlocksThePublicEndpoints, refreshWithoutCookieOrWithAnUnknownOneIsSessionExpiredAndClearsTheCookie, loginClosesAnExpiredOpenSessionAsExpiredNotReplaced, anExpiredAccessTokenIs401UnauthenticatedSoTheClientCanRefresh, refreshSlidesTheInactivityWindowAndExpiresAfter30MinutesWithoutRotation |
| RefreshTokensMigrationIT | expiryChecksRejectASlidingExpiryBeyondTheMaxLifetime |
| auth.interceptor.spec.ts (frontend) | authInterceptor SESSION_EXPIRED cierra la sesión sin intentar renovar |

Total marcado: 24 unitarias backend, 6 de integración y 1 de frontend, todas OK. Siguen contadas en los totales. Los métodos sobre plazo de recogida vencido, expiración de caché o `pickup-expiration` no son de sesión y se cuentan como parte del alcance.

### 6.4 Avisos no fallidos

- Los logs de las pruebas de integración muestran líneas `ERROR` (p. ej. violación de la clave foránea de `notifications` y `unexpected_error ... /api/it-support/boom`) que aparecen dentro de pruebas que pasan (se interpretan como escenarios negativos esperados; no se investigó cada una).
- Los informes XML de `target/surefire-reports` y `target/failsafe-reports` contenían archivos obsoletos de ejecuciones anteriores (`CatalogPlanProbeIT`, `FlywayMissingProbeIT`, `shared.service.JobExecutorTest`); los conteos de este reporte salen de la salida de Maven de esta sesión, no de esos XML.

## 7. Videos E2E

Se grabó video de toda la corrida (238 pruebas más las 4 de las pilas tarde y noche, unos 27 MB en total, en el directorio temporal). Se versionaron 75 videos webm (9.0 MB) en `video/entrega-3/<funcionalidad>/` para: alertas (8), baja-equipo (7), ciclo-prestamo (2), cierre-no-recogidos (6), devolucion-con-danos (8), login (13), rechazo-automatico (6), registro (5), solicitar-prestamo (20). No se omitió ninguno de los previstos. El índice está en [video/README.md](video/README.md). Después se añadió el video de consultar-disponibilidad CA1 (1 video, 130 KB) grabado en la repetición tras la corrección; no se grabaron los otros 17 casos de esa spec. Los videos de aprobar-solicitud, entregar-equipos, devolver-equipos, gestion-catalogo, el resto de consultar-disponibilidad, rediseno-* y salud no se versionaron (no pedidos).

## 8. Limitaciones

- La cobertura de las ramas del backend es la de JaCoCo sobre bytecode y no se aplicó ningún filtro de exclusión de clases.
- `./mvnw verify -Pintegration` vuelve a ejecutar las unitarias antes de las de integración; la cobertura «solo unitarias» sale del informe de `./mvnw test`.
- El E2E depende del reloj de la pila: el reloj de la pila base arranca a las 09:00 y avanza en tiempo real (la corrida duró unos 3,2 minutos). Los casos tardío y nocturno exigen su ventana horaria (15:00-16:54 y 17:01-23:54) y deben ejecutarse poco después de levantar su pila.
- Los casos de reloj tardío y nocturno se ejecutaron en una invocación aparte, y no en la corrida principal, porque el SQL directo del E2E solo admite un contenedor MySQL a la vez. Por eso la corrida principal los muestra como omitidos.
- La clasificación de pruebas por funcionalidad en la tabla de la sección 4 es por clase o spec; algunas clases cubren varias historias y se asignaron a la principal. Las pruebas de los casos tardío y nocturno no tienen video versionado.
- Las capturas PNG de evidencia no se guardan (decisión del usuario); la evidencia visual de esta entrega son los videos.
- Hay un archivo sin seguimiento ajeno a esta tarea (`uso_agente_claude_code.md`) que no se incluyó en los commits.
