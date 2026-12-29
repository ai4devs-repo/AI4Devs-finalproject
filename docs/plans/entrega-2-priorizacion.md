# Entrega 2 · Priorización para el primer flujo de extremo a extremo

Rama: `feature/entrega-2-AFRC`. Fuentes: `docs/historias-de-usuario.md`, `docs/tickets-trabajo-jira.md`, `docs/plans/tickets-jira-propuesta.md`, `docs/plans/jira-mapping.json` y `CLAUDE.md`. Proyecto Jira PLAB; todo está en "Por hacer" y `backend/` y `frontend/` están vacíos.

**Objetivo de la primera oleada:** que un ESTUDIANTE se registre, inicie sesión, busque un equipo con su disponibilidad y lo solicite, y que un ENCARGADO apruebe, entregue y reciba la devolución, con la disponibilidad actualizada en cada paso. Se cierra con un E2E `ciclo-prestamo` que cubre toda la cadena.

Alcance mínimo viable: solo el camino feliz del ciclo más las reglas de cada historia que la componen. Las historias se implementan completas (con sus escenarios Gherkin); lo que se aplaza son historias enteras, no escenarios sueltos.

## 1. Orden de implementación

### Oleada 1: flujo completo de extremo a extremo (10 historias, 63 puntos)

| Sprint | Orden | Clave | Historia | Pts | Depende de | MoSCoW y justificación |
|---|---|---|---|---|---|---|
| 1 | 1 | PLAB-9 | H0b Infraestructura y despliegue | 5 | Ninguna | Must (habilitador). Sin proyectos, contenedores y CI no se ejecuta nada. |
| 1 | 2 | PLAB-10 | H0 Fundación técnica | 8 | PLAB-9 | Must (habilitador). Errores, contrato OpenAPI y pruebas de arquitectura que usan todas las demás. |
| 1 | 3 | PLAB-11 | HU-01a Registro | 3 | PLAB-9, PLAB-10 | Must. Sin cuenta no hay titular del préstamo. Crea `users`. |
| 1 | 4 | PLAB-12 | HU-01b Login y acceso por rol | 8 | PLAB-10, PLAB-11 | Must. Aporta la sesión base y las cuentas ENCARGADO y ADMIN de demostración (`DemoAccountsSeeder`); sin ellas el ENCARGADO no puede operar el flujo. |
| 2 | 5 | PLAB-13 | HU-02a Crear y editar equipos | 5 | PLAB-12 | Must. Sin equipos no hay qué prestar. Incluye categorías semilla. |
| 2 | 6 | PLAB-14 | HU-03 Disponibilidad (con esquema de préstamos) | 8 | PLAB-13 | Must. Es la base de la solicitud; su `[DB]` crea todo el esquema de préstamos. |
| 2 | 7 | PLAB-15 | HU-04 Solicitud de préstamo | 8 | PLAB-14 | Must. Núcleo del propósito; crea la máquina de estados. |
| 3 | 8 | PLAB-17 | HU-05a.1 Aprobar | 8 | PLAB-15 | Must. Único punto que retiene unidades; crea la bandeja del ENCARGADO. |
| 3 | 9 | PLAB-20 | HU-05b Entrega | 5 | PLAB-17 | Must. Constancia de quién tiene cada equipo. |
| 3 | 10 | PLAB-21 | HU-05c Devolución | 5 | PLAB-20 | Must. Cierra el ciclo y libera unidades. Crea `loan_item_returns`. |

Hito de la oleada 1: E2E `ciclo-prestamo` en verde (registro, login, catálogo, disponibilidad, solicitud, aprobación, entrega, devolución y disponibilidad restituida), con evidencias en `docs/testing/playwright/ciclo-prestamo/`.

### Oleada 2: completar los Must del ciclo (6 historias + H-Demo, 26 puntos)

| Sprint | Orden | Clave | Historia | Pts | Depende de | MoSCoW y justificación |
|---|---|---|---|---|---|---|
| 4 | 11 | PLAB-16 | H-Alertas Base de alertas | 3 | PLAB-15 | Must (habilitador). Requisito de PLAB-19 y PLAB-24. |
| 4 | 12 | PLAB-18 | HU-05a.2 Rechazar con motivo | 3 | PLAB-17 | Must. Segunda salida de la bandeja; el flujo mínimo funciona sin ella. |
| 4 | 13 | PLAB-19 | HU-05a.3 Rechazo automático "Sin resolver a tiempo" | 3 | PLAB-15, PLAB-16, PLAB-9, PLAB-10 | Must. Libera cupos del límite de 3; crea la base `InternalJob` y el cron. |
| 4 | 14 | PLAB-24 | HU-05e Cierre de no recogidos | 5 | PLAB-17, PLAB-16, PLAB-19 | Must. Evita unidades retenidas por quien no llegó. |
| 5 | 15 | PLAB-22 | HU-05d Devolución con daños | 5 | PLAB-21 | Must. Evita ofrecer unidades dañadas como disponibles. |
| 5 | 16 | PLAB-23 | HU-02b Baja de equipo | 5 | PLAB-13, PLAB-15 | Must. Retira equipos sin perder historial. |
| 5 | 17 | PLAB-25 | H-Demo Datos de demostración | 2 | PLAB-12, PLAB-13, PLAB-22, PLAB-24 | Must (habilitador). Necesita todos los estados del ciclo; entorno de evaluación. |

Con esto se cierran los 17 tickets del Hito 1 de la propuesta (89 puntos = 63 + 26).

### Oleadas posteriores (Should; sin detalle de sprint)

| Oleada | Claves | Tema | Justificación |
|---|---|---|---|
| 3 Seguridad de sesión | PLAB-26 (SH-09), PLAB-27 (SH-11), PLAB-28 (SH-10) | Duración de sesión, bloqueo por intentos, sesión única | Should. Protegen cuentas; el préstamo no depende de ellas (RN-01b.5). |
| 4 Control del ciclo | PLAB-29 (SH-02), PLAB-30 (SH-03), PLAB-31 (SH-06), PLAB-32 (SH-07), PLAB-33 (SH-01) | Vencidos, sanciones, alerta por vencer, cancelar, historial | Should. Disuaden retrasos y dan comodidad; SH-03 se apoya en SH-02. |
| 5 Administración | PLAB-34 (SH-12), PLAB-35 (SH-08) | Cierre de sesión y baja de cuentas | Should. Solo ADMIN; PLAB-35 usa los préstamos en curso. |
| 6 Reportes | PLAB-36 (SH-04), PLAB-37 (SH-05) | Métricas y CSV | Should. No operativos. |

## 2. Subtareas por historia (en orden de ejecución: DB, BACK, FRONT, TEST)

Cada TEST incluye `OpenApiContractIT` y `ArchitectureTest` (definición de terminado). Cada BACK que cambie el contrato regenera `docs/api/openapi.yaml`.

### Oleada 1

**PLAB-9 · H0b** (sin DB: solo levanta MySQL local)
1. BACK PLAB-38: proyecto Spring Boot 3.5 / Java 21, `Dockerfile.vercel`, `docker-compose.yml`, `.env.example`, `vercel.json` (`/api/*`).
2. FRONT PLAB-39: proyecto Angular standalone estricto, proxy y `Dockerfile.vercel`.
3. TEST PLAB-40: proyecto `e2e/` Playwright headless, CI y prueba de humo de salud.

**PLAB-10 · H0** (sin DB)
1. BACK PLAB-41: `shared` (manejo de errores, `ErrorCode`, reloj `America/Bogota`), perfiles, Flyway, springdoc y primer `openapi.yaml`.
2. FRONT PLAB-42: `core/` (cliente API, interceptor de errores, layout con espacio para la campana, rutas perezosas).
3. TEST PLAB-43: `OpenApiContractIT`, `ArchitectureTest`, humo de `/api/docs` y `e2e/support/evidence.ts`.

**PLAB-11 · HU-01a**
1. DB PLAB-44: migración de `users`.
2. BACK PLAB-45: registro (correo institucional, contraseña, rol ESTUDIANTE, limitador).
3. FRONT PLAB-46: formulario de registro.
4. TEST PLAB-47: unitarias, integración y E2E `registro`.

**PLAB-12 · HU-01b**
1. DB PLAB-48: migración de `refresh_tokens`.
2. BACK PLAB-49: login, refresh, logout, `me`, `DemoAccountsSeeder`, `SecurityConfig`, `ActiveSessionInterceptor` y `AdminBootstrapRunner`.
3. FRONT PLAB-50: `core/auth` (guards, interceptor) y pantalla de login.
4. TEST PLAB-51: unitarias, integración (roles, corte inmediato) y E2E `login`.

**PLAB-13 · HU-02a**
1. DB PLAB-52: migración de `categories` y `equipment` (categorías de referencia) y semilla de equipos de ejemplo.
2. BACK PLAB-53: CRUD de equipos, inventario y categorías; `EquipmentUsageService` mínimo.
3. FRONT PLAB-54: inventario y formulario de alta/edición.
4. TEST PLAB-55: unitarias RN-02a, integración y E2E `gestion-catalogo`.

**PLAB-14 · HU-03**
1. DB PLAB-56: migración con el esquema completo de préstamos (`loans`, `loan_items`, `loan_status_history`).
2. BACK PLAB-57: `GET /api/equipment` con disponibilidad por rango y `RetentionRange`.
3. FRONT PLAB-58: buscador, selector de rango y tarjetas.
4. TEST PLAB-59: unitarias con `Clock.fixed`, integración y E2E `consultar-disponibilidad`.

**PLAB-15 · HU-04** (sin DB)
1. BACK PLAB-60: crear solicitud, límite de 3, `LoanStateMachine`, mis solicitudes y elegibilidad.
2. FRONT PLAB-61: carrito de solicitud y "Mis solicitudes".
3. TEST PLAB-62: unitarias, integración (concurrencia, límite) y E2E `solicitar-prestamo`.

**PLAB-17 · HU-05a.1** (sin DB)
1. BACK PLAB-67: `POST /api/loans/{id}/approval`, plazo de recogida, horario y `GET /api/loans` para la bandeja.
2. FRONT PLAB-68: bandeja con acción aprobar.
3. TEST PLAB-69: unitarias de `PickupDeadlinePolicy`, integración y E2E `ciclo-prestamo` (aprobar).

**PLAB-20 · HU-05b** (sin DB)
1. BACK PLAB-75: `POST /api/loans/{id}/delivery`.
2. FRONT PLAB-76: acción "Registrar entrega" en la bandeja.
3. TEST PLAB-77: unitarias de plazo, integración y E2E `ciclo-prestamo` (entrega).

**PLAB-21 · HU-05c**
1. DB PLAB-78: migración de `loan_item_returns`.
2. BACK PLAB-79: `POST /api/loans/{id}/return` (BUENO y CON_DESPERFECTOS).
3. FRONT PLAB-80: formulario de devolución.
4. TEST PLAB-81: unitarias, integración de liberación y E2E `ciclo-prestamo` (devolución, cierre del flujo completo).

### Oleada 2

**PLAB-16 · H-Alertas**: DB PLAB-63, BACK PLAB-64, FRONT PLAB-65, TEST PLAB-66.
**PLAB-18 · HU-05a.2** (sin DB): BACK PLAB-70, FRONT PLAB-71, TEST PLAB-72.
**PLAB-19 · HU-05a.3** (sin DB ni FRONT): BACK PLAB-73, TEST PLAB-74.
**PLAB-24 · HU-05e** (sin DB): BACK PLAB-88, FRONT PLAB-89, TEST PLAB-90.
**PLAB-22 · HU-05d** (sin DB): BACK PLAB-82, FRONT PLAB-83, TEST PLAB-84.
**PLAB-23 · HU-02b** (sin DB): BACK PLAB-85, FRONT PLAB-86, TEST PLAB-87.
**PLAB-25 · H-Demo** (sin DB ni FRONT): BACK PLAB-91, TEST PLAB-92.

## 3. Fuera de la primera oleada

- **Rechazar con motivo (PLAB-18):** el flujo mínimo solo aprueba. Una solicitud que no se apruebe queda SOLICITADO hasta PLAB-19.
- **Alertas, campana y tareas programadas (PLAB-16, PLAB-19, PLAB-24):** el flujo no necesita notificaciones. Consecuencia aceptada: un APROBADO no recogido retiene unidades hasta que llegue PLAB-24 (la regla de retención ya lo acota por su plazo, HU-03).
- **Devolución con daños o pérdidas (PLAB-22):** PLAB-21 solo ofrece BUENO y CON_DESPERFECTOS.
- **Baja de equipo (PLAB-23)** y **datos de demostración (PLAB-25):** los datos de la oleada 1 salen de las semillas de HU-02a y de las cuentas de HU-01b.
- **Todas las historias Should** (PLAB-26 a PLAB-37): seguridad de sesión, vencidos, sanciones, cancelar, historial con filtros, administración de cuentas, métricas y CSV.
- **Despliegue a Vercel:** la oleada 1 deja listos `Dockerfile.vercel` y `vercel.json` (PLAB-9), pero el despliegue de la entrega y el cron diario se resuelven con PLAB-19.

## Riesgos y notas

- Aprobar y entregar solo se permiten de 8:00 AM a 5:00 PM; los E2E de la oleada 1 deben fijar el reloj (`Clock` inyectable) para no depender de la hora real.
- Los usuarios ENCARGADO solo existen por carga inicial: PLAB-12 debe entregar el `DemoAccountsSeeder` antes de que PLAB-17 pueda probarse de extremo a extremo.
- Mientras no exista PLAB-22, PLAB-21 debe rechazar DAÑADO y PERDIDO en el backend y no mostrarlos en pantalla (RN-05c.2 define cuatro estados, pero HU-05c cubre solo dos). No es bloqueante; es un criterio de borde a fijar al implementar.
- Inconsistencias bloqueantes en `docs/historias-de-usuario.md`: ninguna encontrada. No se modificó.
