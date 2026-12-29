---
name: verificar-seed-demo
description: Verifica (y, si falta algo, completa) que los datos de demostración del perfil demo permitan probar todas las funcionalidades implementadas - cuentas por rol, equipos y préstamos en cada estado - arrancando el backend con MySQL embebido y consultando la API. Úsala antes de desplegar o cuando cambie el dominio, el esquema o una pantalla.
argument-hint: "[--solo-verificar]"
allowed-tools: Bash(docker *) Bash(curl *) Bash(openssl *) Bash(./mvnw *) Bash(git status *) Bash(git diff *) Bash(git log *) Read Edit Write Grep Glob
---

# Verificar los datos de demostración

Garantiza que el entorno desplegado se pueda probar de punta a punta sin preparar datos a mano. Con `--solo-verificar` no edita nada: solo informa los huecos.

## Qué se siembra y dónde

- **Cuentas** (1 ADMIN, 2 ENCARGADO, 3 ESTUDIANTE): `backend/src/main/java/co/prestalab/auth/seed/DemoAccountsSeeder.java`, perfiles `dev | demo`, contraseña desde `SEED_PASSWORD`.
- **Equipos**: `backend/src/main/resources/db/seed/R__demo_catalog.sql`, repetible, solo con `dev` y `demo`.
- **Préstamos**: `backend/src/main/java/co/prestalab/loans/seed/DemoLoansSeeder.java`, perfiles `dev` o `demo` (ADR 2.8), transaccional; localiza cuentas y equipos por `UserDirectoryService` y `EquipmentCatalogService`. Fechas relativas al día de arranque, insertadas con JDBC respetando las restricciones CHECK de `V4__loans.sql`.

## Pasos

1. **Inventario de funcionalidades.** Lee la sección "Funcionalidades implementadas" del `readme.md` y `docs/historias-de-usuario.md` (solo lo implementado). Por cada funcionalidad define qué dato necesita una persona para probarla. Mínimo exigido:

   | Para probar | Dato necesario |
   |---|---|
   | Aprobar o rechazar | al menos 2 SOLICITADO visibles en la bandeja |
   | Entregar | un APROBADO cuyo inicio sea hoy, con plazo de recogida vigente |
   | Cancelar | un APROBADO o SOLICITADO de un estudiante |
   | Devolver | un ENTREGADO |
   | Alerta de vencido y bloqueo | un VENCIDO de un estudiante distinto |
   | Límite de 3 en curso | un estudiante con exactamente 3 en curso |
   | Solicitar | un estudiante con menos de 3 en curso y sin VENCIDO |
   | Historial | DEVUELTO (bueno, con desperfectos, DAÑADO y PERDIDO), RECHAZADO manual, "No recogido", "Sin resolver a tiempo", "Equipo dado de baja", CANCELADO |
   | Catálogo y disponibilidad | las 3 categorías, un equipo en MANTENIMIENTO, uno con 1 sola unidad, y disponibilidad reducida por préstamos activos |

   Si el repositorio ya implementa otra funcionalidad (por ejemplo sanciones o reportes), añade su fila.
2. **Compara con los sembradores.** Lee los tres archivos de arriba y marca qué filas de la tabla cubren. Lista los huecos.
3. **Verifica en ejecución** (no te fíes solo de la lectura):
   - Genera `SEED_PASSWORD` y `JWT_SECRET` desechables con `openssl rand` en el directorio temporal de la sesión. Nunca leas ni edites `.env*`.
   - `docker build -f backend/Dockerfile.vercel -t prestalab-api-seedcheck backend`.
   - `docker run -d --name pl-seedcheck -p 18080:8080 -e EMBEDDED_DB=true -e SPRING_PROFILES_ACTIVE=prod,demo -e PORT=8080 -e JWT_SECRET=... -e SEED_PASSWORD=... -e CRON_SECRET=... prestalab-api-seedcheck`. Usa un puerto libre y espera a `GET /api/actuator/health` = 200.
   - Los logs deben mostrar `demo_accounts_seeded` y `demo_loans_seeded` sin `ERROR`.
   - Inicia sesión con cada cuenta (`POST /api/auth/login` con cabecera `Origin` igual al host) y cuenta, por estudiante, los préstamos por estado en `GET /api/loans/mine`; por encargado, la bandeja en `GET /api/loans`; y `GET /api/equipment` para la disponibilidad.
   - Elimina el contenedor y la imagen al terminar.
4. **Corrige los huecos** (omite este paso con `--solo-verificar`):
   - Equipos o cuentas: edita `R__demo_catalog.sql` (solo inserciones idempotentes, nunca `DELETE`) o `DemoAccountsSeeder`.
   - Préstamos: edita `DemoLoansSeeder`. Respeta las restricciones de `V4__loans.sql` (aprobación, entrega, devolución, cierre y cronología), usa fechas relativas a `LocalDate.now(clock)`, inserta también `loan_status_history` y, para DEVUELTO, `loan_item_returns`. Mantén un escenario distinto por estudiante y no superes el límite de 3 en curso donde se necesite poder solicitar.
   - No cambies migraciones ya aplicadas. Código en inglés y comentarios en español, borrado lógico siempre.
   - Vuelve al paso 3 hasta que no queden huecos.
5. **Pruebas.** Ejecuta `cd backend && ./mvnw test -Dtest=ArchitectureTest` (el sembrador de `loans` no debe depender de otros módulos) y, si tocaste lógica, `./mvnw test`. Informa lo realmente ejecutado.
6. **Documenta.** Si cambió lo sembrado, actualiza la tabla de cuentas de la sección 0.4 del `readme.md` (escenarios por cuenta). No escribas contraseñas nuevas ni secretos en archivos distintos de esa tabla, que ya publica la contraseña de demostración. No edites la sección final "Registro automático de prompts" de `PROMPTS.md`.
7. **Informe.** Entrega una tabla: funcionalidad, dato necesario, estado (cubierto, añadido, hueco) y evidencia (conteo real obtenido). No hagas commit: sugiere `/hacer-commit`.

## Reglas

- Los datos son ficticios y efímeros; en Vercel se resiembran en cada arranque en frío.
- El perfil `demo` nunca debe activarse en una base real de producción.
- Nunca imprimas tokens ni contraseñas en el informe, salvo la contraseña de demostración que ya figura en el readme.
