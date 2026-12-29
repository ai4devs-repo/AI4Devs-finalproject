---
name: desplegar-vercel
description: Despliega el monorepo en Vercel (servicios en contenedor - frontend Angular y backend Spring Boot), verifica antes que los datos de demostración permitan probar la aplicación (invocando /verificar-seed-demo), valida la URL pública con pruebas de humo y deja la URL y las instrucciones en el readme. Úsala solo cuando el usuario pida desplegar.
argument-hint: "[rama] [--sin-seed]"
disable-model-invocation: true
allowed-tools: Bash(git status *) Bash(git log *) Bash(git branch *) Bash(git diff *) Bash(curl *) Bash(npx playwright *) Bash(docker *) Bash(openssl *) Read Edit Grep Glob Skill mcp__vercel__list_projects mcp__vercel__get_project mcp__vercel__filter_project_envs mcp__vercel__create_project_env mcp__vercel__create_deployment mcp__vercel__get_deployment mcp__vercel__list_deployments mcp__vercel__get_runtime_logs mcp__vercel__get_runtime_errors mcp__vercel__list_teams
---

# Desplegar en Vercel

Argumentos: rama a desplegar (por defecto la rama actual) y `--sin-seed` para omitir la verificación de datos de demostración (solo si el usuario lo pide). Referencia de la configuración: `vercel.json` (formato `services`), `backend/Dockerfile.vercel`, `backend/docker/embedded-mysql-entrypoint.sh`, sección 0.4 del `readme.md`.

Nunca leas ni escribas `.env*`. No hagas push a `main`, ni `--force`, ni `--no-verify`. No imprimas valores de variables sensibles.

## 1. Pre-chequeos

1. `git status --short` y `git branch --show-current`. Si hay cambios sin commitear que afecten a lo desplegable (`backend/`, `frontend/`, `vercel.json`), detente y sugiere `/hacer-commit`. Los archivos de registro de prompts no cuentan.
2. Vercel construye desde GitHub: comprueba que el commit a desplegar esté publicado (`git log origin/<rama>..HEAD --oneline` vacío). Si no lo está, pide al usuario que ejecute `! git push origin <rama>` (o usa `/crear-pr`). Tú no haces push sin su confirmación.
3. Rama: `final-project-AFRC` (producción) o una rama de entrega (`feature/entrega-N-AFRC`). Si no, pregunta.
4. Localiza el proyecto: `list_teams` y `list_projects` (proyecto `prestalab`, equipo `plab5`). Si no existe, créalo con `create_project` (framework `services`, repositorio de GitHub) y avisa al usuario.
5. **Variables de entorno**: con `filter_project_envs` comprueba que existen, sin leer sus valores, `SPRING_PROFILES_ACTIVE`, `PORT`, `JWT_SECRET`, `CRON_SECRET`, `SEED_PASSWORD` y `EMBEDDED_DB`. Si falta alguna secreta, genérala con `openssl rand` y cárgala con `create_project_env` (tipo `sensitive`); la contraseña de demostración (`SEED_PASSWORD`) debe cumplir 8 caracteres, una letra y un número, y solo se anota en la tabla de cuentas del readme. Si usa base externa (sin `EMBEDDED_DB=true`), exige `DB_URL` (con `sslMode=REQUIRED`), `DB_USER` y `DB_PASSWORD`, que pone el usuario; no pasan por ti. Un servicio MySQL de Aiven puede estar apagado y el plan MySQL gratuito fue descontinuado.

## 2. Datos de demostración

Salvo `--sin-seed`, invoca la skill `verificar-seed-demo` con la herramienta Skill antes de desplegar. Si encuentra huecos y los corrige, esos cambios requieren un commit y push antes de continuar (vuelve al paso 1.1). No despliegues con huecos sin avisar al usuario.

## 3. Verificación previa

Pide confirmación al usuario y ejecuta `/verificar-calidad` solo si no hay una verificación reciente en la sesión. Como mínimo, confirma que `./mvnw test -Dtest=ArchitectureTest` y la construcción de las dos imágenes pasan (`docker build -f backend/Dockerfile.vercel backend` y `docker build -f frontend/Dockerfile.vercel frontend`).

## 4. Despliegue

1. Pide confirmación explícita antes de crear un despliegue de producción.
2. `create_deployment` con `project` = id de `prestalab`, `teamId` del equipo, `gitSource` `{type: "github", org: "ai4devs-repo", repo: "AI4Devs-finalproject", ref: <rama>, sha: <commit>}` y `target: "production"` (omítelo para una vista previa).
3. Espera el build con `get_deployment` hasta `READY` (el primer build tarda 3 a 6 minutos; consulta con pausas de 2 a 4 minutos, no en bucle corto). Si queda en `ERROR`, lee los logs de build y de ejecución (`get_runtime_logs`, `get_runtime_errors`), corrige la causa y vuelve a desplegar; no repitas a ciegas.

## 5. Pruebas de humo sobre la URL pública

Usa la URL fija del proyecto (alias), no la del despliegue, que cambia en cada uno: `https://prestalab-plab5.vercel.app`.

1. `curl -s <url>/api/actuator/health` debe dar `{"status":"UP"...}`. El primer llamado puede dar 503 o tardar 20 a 30 s por el arranque en frío: espera y repite una vez.
2. Inicia sesión con una cuenta de cada rol (`POST /api/auth/login`, cabecera `Origin` igual a la URL) y comprueba 200.
3. Comprueba los datos: `GET /api/loans/mine` de `estudiante1`, `estudiante2` y `estudiante3`, y `GET /api/loans` del encargado, con los estados esperados por la tabla del readme.
4. Opcional: `cd e2e && E2E_BASE_URL=<url> npx playwright test --grep @smoke` (headless, nunca `--headed`).
5. Informa los resultados reales; lo que no se ejecutó va como no ejecutado.

## 6. Documentación

- Actualiza en `readme.md` (secciones 0.4 y 2.4) la URL fija, la rama desplegada y las instrucciones de acceso si cambiaron. La tabla de cuentas debe coincidir con lo sembrado.
- Sugiere `/hacer-commit` y, si procede, `/crear-pr`. No hagas commit por tu cuenta.

## 7. Informe final

**Obligatorio:** la respuesta final debe empezar siempre con la URL a la que el usuario debe entrar, en una línea propia y como enlace, antes de cualquier otro detalle:

`URL de la aplicación desplegada: https://prestalab-plab5.vercel.app`

Obtén la URL real del proyecto, no la supongas: toma el primer alias de `get_deployment` (o `get_project`) que sea el alias fijo del proyecto (`<proyecto>-<equipo>.vercel.app`). Si el despliegue fue de vista previa o el alias fijo no apunta al commit desplegado, entrega también la URL propia del despliegue (`url` de `get_deployment`) y di cuál es cuál. Si el despliegue falló o las pruebas de humo no pasaron, no presentes la URL como lista: indícala igualmente, con el estado real (por ejemplo, "desplegado pero la salud no responde"). Escribe además la URL en el readme (paso 6).

Después entrega: URL fija, URL del despliegue, rama y commit, estado de las pruebas de humo, cuentas disponibles (correos y la contraseña de demostración del readme) y límites conocidos: arranque en frío, base de datos efímera con `EMBEDDED_DB=true`, y Vercel Cron no configurado. Aclara que cada despliegue genera además su propia URL y que la URL fija solo cambia con un despliegue de producción.
