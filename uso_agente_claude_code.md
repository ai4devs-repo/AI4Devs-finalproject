# Uso y apropiación de la IA (Claude Code) en PrestaLab

- **Proyecto:** PrestaLab, sistema de préstamo de equipos académicos. Curso Lidr AI4Devs. Autor: AFRC.
- **Herramienta:** Claude Code (modelo Claude Sonnet 5.5 según los `Co-Authored-By` de los commits) con subagentes, skills, hooks y MCP propios.
- **Rama:** `final-project-AFRC`. Fecha de redacción: 2026-12-29.
- **Convención de este documento:** cada cifra indica de dónde sale. **[V]** = verificado ahora en el repositorio. **[R]** = relato recibido del agente principal o del autor, sin rastro propio en el repositorio. **[NV]** = no verificado.

## 1. Resumen ejecutivo

- La IA no se usó como autocompletado. Se usó como un equipo de roles (producto, arquitectura, base de datos, backend, frontend, QA, revisión, documentación) coordinado desde una sesión principal, con el autor decidiendo y aprobando. **[V]** Hay 9 agentes en [`.claude/agents/`](.claude/agents/) y 13 skills en [`.claude/skills/`](.claude/skills/).
- El proyecto se guía por un contrato escrito: [`CLAUDE.md`](CLAUDE.md) (reglas, dominio, seguridad), reforzado por 8 hooks ejecutables en [`.claude/hooks/`](.claude/hooks/) que bloquean o corrigen en tiempo real. **[V]**
- Trabajo en dos periodos: entrega 1 (3 al 9 de noviembre de 2026: harness, historias, arquitectura, tickets) y entregas 2 y 3 (27 al 29 de diciembre de 2026: implementación, E2E, despliegue, pistas en paralelo). **[V]** por fechas de `docs/ai-log/prompts.jsonl` y `git log`.
- 59 commits del autor (`ai4devs-repo`), 51 con `Co-Authored-By: Claude Sonnet 5.5`. Sobre esos 59 commits (sin merges) se añadieron unas 87.000 líneas y se borraron unas 1.700. **[V]**
- El humano mantuvo las decisiones de producto, seguridad, alcance, despliegue y todos los commits y pushes. **[V]** (ver sección 4).
- La IA se equivocó de forma documentada: afirmaciones falsas, un desvío de decisión, supuestos sin contrastar y documentación desalineada (sección 6). Las dos mitigaciones que más funcionaron fueron la revisión por un agente distinto y las pruebas por criterio de aceptación.
- Límite de este reporte: no se ejecutó ninguna prueba ni se consultó Jira, Vercel o GitHub Actions. Las cifras de pruebas son recuentos de archivos, no resultados (sección 7).

## 2. Cómo se configuró el entorno de IA

### 2.1 `CLAUDE.md` como contrato del proyecto

[`CLAUDE.md`](CLAUDE.md) (unas 70 líneas) es el primer prompt registrado de verdad: nace con `/init` y un encargo de reescritura con secciones fijas. **[V]** Contiene:

- Stack, estructura del monorepo, comandos exactos de backend, frontend y E2E.
- Convenciones que los hooks validan: código en inglés, UI y commits en español, ramas `feature/PLAB-<n>-<slug>`, Conventional Commits con clave Jira, DTOs `record`, `ProblemDetail`, borrado lógico.
- Reglas de seguridad: no leer `.env*`, no push a `main`, no `--force`, no `--no-verify`.
- Reglas de dominio detalladas (estados de préstamo, horarios, límites, sesiones). Son las decisiones del autor expresadas para la IA; fuente de detalle: [`docs/historias-de-usuario.md`](docs/historias-de-usuario.md).
- Flujo de trabajo: qué skill usar en cada paso y qué subagente hace cada tarea.

Efecto práctico: los agentes lanzados en paralelo parten del mismo contrato sin que el autor lo repita. El archivo crece con las decisiones (por ejemplo, la política de sesión única).

### 2.2 Hooks (validación y registro)

Configurados en [`.claude/settings.json`](.claude/settings.json); scripts en [`.claude/hooks/`](.claude/hooks/). **[V]**

| Evento | Hook | Qué hace |
|---|---|---|
| `UserPromptSubmit` y `UserPromptExpansion` | [`scan-and-log-prompt.sh`](.claude/hooks/scan-and-log-prompt.sh) | Bloquea prompts con secretos y registra cada prompt en [`PROMPTS.md`](PROMPTS.md) (sección final) y en [`docs/ai-log/prompts.jsonl`](docs/ai-log/prompts.jsonl) |
| `PreToolUse` (Read, Edit, Write, Bash) | [`protect-sensitive-files.sh`](.claude/hooks/protect-sensitive-files.sh) | Bloquea leer o editar `.env`, llaves y secretos (permite `.env.example`) |
| `PreToolUse` (Bash, Write, Edit, MCP) | [`block-destructive-sql.sh`](.claude/hooks/block-destructive-sql.sh) | Impide `DELETE FROM`, `TRUNCATE` y `DROP` (política de borrado lógico) |
| `PreToolUse` (Bash) | [`guard-git.sh`](.claude/hooks/guard-git.sh) | Valida nombres de rama y Conventional Commits; impide commits en `main`, `push --force` y `--no-verify` |
| `PreToolUse` (Bash) | [`enforce-headless-e2e.sh`](.claude/hooks/enforce-headless-e2e.sh) | Impide `--headed`, `--ui`, `--debug` y `codegen` en Playwright |
| `PostToolUse` (Edit, Write) | [`lint-format.sh`](.claude/hooks/lint-format.sh) | Prettier y ESLint en frontend; Spotless (google-java-format) en backend |
| `PostToolUse` (Edit, Write) | [`check-conventions.sh`](.claude/hooks/check-conventions.sh) | Revisa convenciones del archivo editado; si hay violaciones, devuelve el error a Claude |
| `Stop` | [`quality-gate.sh`](.claude/hooks/quality-gate.sh) | Compila y valida estilo en lo que cambió; si falla, Claude sigue trabajando |

Observación: [`.claude/hooks/tests/`](.claude/hooks/tests/) está vacío en el árbol actual, aunque el [`readme.md`](readme.md) menciona `bash .claude/hooks/tests/run-hook-tests.sh`. No se pudo comprobar que esa prueba exista (ver sección 6).

### 2.3 Permisos

En [`.claude/settings.json`](.claude/settings.json). **[V]**

- **Permitido sin preguntar:** `./mvnw`, `npm run`, `npx ng`, `npx playwright`, `docker compose`, y `git status/diff/log/branch/add/commit`, más los MCP `playwright` y `mermaid`.
- **Pide confirmación:** `git push`, `gh pr create`, `vercel`.
- **Denegado:** leer o editar `.env`, `.env.local`, `.env.production`, `*.pem`, `*.key`; `git push --force`/`-f`; `rm -rf`.

Es una política de mínimo privilegio razonable: la IA puede cambiar y commitear localmente, pero publicar exige un clic humano. Es **[NV]** si el autor aprobó los pushes uno a uno; sí consta en prompts que los pidió de forma explícita (por ejemplo, "haz commit, push de los cambios y usa /crear-pr", 29 de diciembre).

### 2.4 Servidores MCP

- **En el repositorio** ([`.mcp.json`](.mcp.json)): `mermaid` (`https://mcp.mermaid.ai/mcp`) y `vercel` (`https://mcp.vercel.com`). **[V]** El prompt del 3 de noviembre los instala con `claude mcp add --scope project`.
- **Referenciados por los agentes:** `qa-tester` usa `playwright`; `docs-writer` usa `mermaid` ([`.claude/agents/`](.claude/agents/)). **[V]**
- **Atlassian (Jira) y Aiven:** no están en `.mcp.json`; se configuraron fuera del repositorio (nivel de usuario o conector). Hay evidencia indirecta: [`docs/plans/jira-mapping.json`](docs/plans/jira-mapping.json) (cloudId, tipos de ticket, campos) y un prompt del 29 de diciembre que pide usar el MCP de Aiven para crear la base. **[V]** la existencia de esos archivos y prompts; **[NV]** el estado actual de los conectores.
- El `.env` con credenciales lo creó el autor y se referenció desde la configuración de MCP sin que la IA lo lea (permisos `deny`). **[V]** que existe la regla; no se leyó el archivo para este reporte.

### 2.5 Skills propias

Todas en [`.claude/skills/<nombre>/SKILL.md`](.claude/skills/). **[V]**

| Skill | Propósito | Notas |
|---|---|---|
| [`implementar-historia`](.claude/skills/implementar-historia/SKILL.md) | Historia Jira de punta a punta: leer ticket, rama, subagentes, verificación, PR, Jira | Orquestadora |
| [`hacer-commit`](.claude/skills/hacer-commit/SKILL.md) | Commits atómicos, Conventional Commits con clave PLAB, sin secretos | `disable-model-invocation: true`: solo si el usuario la invoca; prepara la descripción del PR |
| [`crear-pr`](.claude/skills/crear-pr/SKILL.md) | Publica la rama y abre el PR con [`pull_request_template.md`](.github/pull_request_template.md) | Nunca a `main` directo; con confirmación |
| [`verificar-calidad`](.claude/skills/verificar-calidad/SKILL.md) | Lint, unitarias, integración, E2E y cobertura | `allowed-tools` limitado a mvnw, npm, playwright y docker compose |
| [`desplegar-vercel`](.claude/skills/desplegar-vercel/SKILL.md) | Despliega en Vercel (servicios en contenedor), verifica datos demo, pruebas de humo, deja la URL | Solo a petición; invoca `verificar-seed-demo` |
| [`verificar-seed-demo`](.claude/skills/verificar-seed-demo/SKILL.md) | Comprueba que el perfil demo permite probar todo (cuentas por rol, préstamos en cada estado) con MySQL embebido | Se creó a raíz del despliegue |
| [`redactar-historias`](.claude/skills/redactar-historias/SKILL.md) | `product-owner` redacta, `us-reviewer` revisa, iterar hasta aprobar | |
| [`crear-tickets-jira`](.claude/skills/crear-tickets-jira/SKILL.md) | Historias a épicas, historias y subtareas en Jira PLAB | Dos pasos: propuesta y creación |
| [`crear-migracion`](.claude/skills/crear-migracion/SKILL.md) | Migraciones Flyway con auditoría, borrado lógico e índices | |
| [`scaffold-feature`](.claude/skills/scaffold-feature/SKILL.md) | Esqueleto de un recurso (backend y Angular) | |
| [`generar-pruebas-e2e`](.claude/skills/generar-pruebas-e2e/SKILL.md) | E2E Playwright desde criterios de aceptación, con evidencias | |
| [`generar-diagramas`](.claude/skills/generar-diagramas/SKILL.md) | Diagramas Mermaid desde el código, renderizados con el MCP | 15 diagramas en [`docs/diagrams/`](docs/diagrams/) |
| [`actualizar-documentacion`](.claude/skills/actualizar-documentacion/SKILL.md) | Mantiene el README según la plantilla del curso | |

### 2.6 Subagentes por rol

Definidos en [`.claude/agents/`](.claude/agents/); modelo y herramientas por archivo. **[V]**

| Agente | Modelo | Restricción relevante | Rol |
|---|---|---|---|
| [`product-owner`](.claude/agents/product-owner.md) | sonnet | Sin Bash | Historias de usuario con MoSCoW |
| [`us-reviewer`](.claude/agents/us-reviewer.md) | opus | Solo lectura (`disallowedTools: Write, Edit, Bash`) | Revisa INVEST, ambigüedades, dependencias |
| [`arquitecto-sw`](.claude/agents/arquitecto-sw.md) | opus | Sin Bash | ADR, módulos, planes y validaciones |
| [`database-engineer`](.claude/agents/database-engineer.md) | opus | Bash | Modelo, migraciones Flyway, semillas |
| [`backend-developer`](.claude/agents/backend-developer.md) | sonnet | Bash | Spring Boot, JWT, pruebas |
| [`frontend-developer`](.claude/agents/frontend-developer.md) | sonnet | Bash | Angular |
| [`qa-tester`](.claude/agents/qa-tester.md) | sonnet | MCP Playwright | Unitarias, integración, E2E y evidencias |
| [`code-reviewer`](.claude/agents/code-reviewer.md) | opus | Solo lectura | Calidad, seguridad, convenciones |
| [`docs-writer`](.claude/agents/docs-writer.md) | sonnet | MCP Mermaid | README, PROMPTS.md, diagramas |

Patrón de diseño: los agentes que juzgan (`us-reviewer`, `code-reviewer`) no pueden escribir; los que razonan más (arquitectura, base de datos, revisión) usan el modelo más capaz.

## 3. Flujo de trabajo por fase

Las fechas salen de `ts` en [`docs/ai-log/prompts.jsonl`](docs/ai-log/prompts.jsonl) y de `git log`. **[V]**

### 3.1 Entrega 1 (3 al 9 de noviembre de 2026)

1. **Harness (3 nov).** `/init`, reescritura de `CLAUDE.md`, creación de la estructura del monorepo e instalación de los MCP `mermaid` y `vercel`. Commit `c38744f` "configura el harness de Claude Code".
2. **Historias de usuario (6 nov).** El autor pide un agente de producto y la skill `redactar-historias`. `product-owner` redacta desde las secciones 1.1 y 1.2 del README y `us-reviewer` revisa. La IA devuelve preguntas abiertas; el autor responde por numeración ("1. ... 2. ... Confirmo 25, 26 y 27"). Esto fijó reglas como el límite de 3 préstamos y el plazo de recogida. Commit `8b3a6a6`.
3. **Modelo de datos y arquitectura (6 y 7 nov).** `database-engineer` diseña el modelo; `arquitecto-sw` produce [`docs/adr/0001-arquitectura.md`](docs/adr/0001-arquitectura.md) (más de 1.400 líneas) con una tabla final "Decisiones del usuario" (P-1 a P-12). `generar-diagramas` produce los diagramas. Commit `32e1699`.
4. **Priorización y tickets (8 nov).** `crear-tickets-jira` genera [`docs/plans/tickets-jira-propuesta.md`](docs/plans/tickets-jira-propuesta.md); el autor aprueba la tabla tras una nueva verificación del arquitecto. Los IDs de Jira quedan en [`docs/plans/jira-mapping.json`](docs/plans/jira-mapping.json).
5. **Primer commit y PR (8 y 9 nov).** El autor pide crear las skills `hacer-commit` y `crear-pr` y la plantilla de PR. PR #1 a `main` desde `feature/entrega-1-AFRC` (fusionado, `af6c3a1`). **[V]** con `gh pr list`.

### 3.2 Entrega 2 (27 y 28 de diciembre)

- **Priorización:** [`docs/plans/entrega-2-priorizacion.md`](docs/plans/entrega-2-priorizacion.md) define la Oleada 1 (10 historias, 63 puntos) y la Oleada 2 (6 historias más H-Demo); [`entrega-2-plan-tecnico.md`](docs/plans/entrega-2-plan-tecnico.md) valida el orden y los riesgos.
- **Implementación por historia, en el orden DB, BACK, FRONT, TEST.** Se ve en los commits de PLAB-9 a PLAB-15, 17, 20 y 21 (`b4e0736` a `f27960b`). El autor repite el ritmo "haz commit y continúa con PLAB-n" (prompts del 28 dic).
- **Rediseño visual dirigido por brief (28 dic).** El autor pega un brief de diseño con fases (analizar y proponer, luego sistema de diseño). Los agentes `product-owner`, `arquitecto-sw` y `frontend-developer` producen [`entrega-2-rediseno-ui-historias.md`](docs/plans/entrega-2-rediseno-ui-historias.md) (835 líneas) y [`entrega-2-rediseno-ui-plan-tecnico.md`](docs/plans/entrega-2-rediseno-ui-plan-tecnico.md). Se implementa en `2a4d710` y `6ecf8d5`. Los reportes de los agentes ("Dos desvíos de la instrucción, para tu decisión") muestran a la IA devolviendo conflictos al humano. **[V]** en [`prompts.md`](prompts.md).
- **E2E con Playwright y videos (29 dic).** 21 especificaciones en [`e2e/tests/`](e2e/tests/) y 21 carpetas de evidencia en [`docs/testing/playwright/`](docs/testing/playwright/), cada una con `RESULTADO.md`. El autor pidió quitar las capturas PNG (`be056c7`) y generar videos de un conjunto básico (login, solicitud, registro) en [`video/`](video/).
- **Despliegue en Vercel (29 dic).** El autor pide el despliegue y la URL. Hay un cambio de plan: Aiven descontinuó su MySQL gratuito, por lo que el backend arranca un MySQL embebido en su contenedor (`EMBEDDED_DB=true`, [`backend/docker/embedded-mysql-entrypoint.sh`](backend/docker/embedded-mysql-entrypoint.sh)); el [`readme.md`](readme.md) lo documenta y lo marca como datos efímeros. Luego se crean las skills `desplegar-vercel` y `verificar-seed-demo` (`c5fb13e`). PR #2 fusionado (`b2151d6`). **[V]** El hecho de que Aiven descontinuó el plan gratuito aparece en el README; **[NV]** externamente.

### 3.3 Entrega 3 (29 de diciembre): pistas en paralelo

- Rama `final-project-AFRC` creada desde `main` por petición del autor. **[V]**
- [`docs/plans/entrega-3-plan-tecnico.md`](docs/plans/entrega-3-plan-tecnico.md) (480 líneas) divide la Oleada 2 en cuatro pistas con "una pista, un propietario". Cada pista trabajó en su propio `git worktree` (`pista-a` a `pista-d` en [`.claude/worktrees/`](.claude/worktrees/)), y el plan lo justifica: sin aislamiento, una pista que no compila detiene a las demás. Se integraron con cuatro merges (`11e0365`, `7cbd0c8`, `a596e63`, `33e010b`). **[V]** `git worktree list` los muestra.
- Historias de la Oleada 2: PLAB-16 (alertas), 19 (rechazo automático y tareas), 22 (devolución con daños), 23 (baja de equipo), 24 (cierre de no recogidos), 25 (datos demo).
- **Validación del arquitecto** ([`entrega-3-validacion-arquitectonica.md`](docs/plans/entrega-3-validacion-arquitectonica.md)): ninguna funcionalidad en "no cumple", 5 hallazgos medios (H-01 a H-05) y 14 bajos. Se corrigieron H-01, H-02, H-03 y H-05 en `fa4114a`, `c6e85a3`, `d34d18e`, `5dd0416` y `a2475e2`. H-04 (E2E desactualizado) se cerró con `8857de4`. **[V]**
- Ese mismo documento declara lo que no se ejecutó: "No se ejecutó ninguna prueba" (sección 5).

## 4. Qué se delegó y qué decidió el humano

### 4.1 Delegado a la IA

- Redacción de historias, ADR, planes técnicos, tickets y diagramas.
- Implementación de migraciones, backend, frontend y pruebas (unitarias, integración, E2E).
- Revisión de código y validación arquitectónica por agentes de solo lectura.
- Documentación y registro de prompts.
- Pruebas exploratorias con el MCP de Playwright y despliegue con el MCP de Vercel.

### 4.2 Decisiones que mantuvo el humano (con evidencia)

| Decisión | Evidencia |
|---|---|
| Reglas de negocio: 3 préstamos por estudiante, plazo de recogida (2 h de servicio; excepción de las 3:00 PM), estado VENCIDO retiene unidades | Prompts del 6 nov (respuestas numeradas a las preguntas abiertas); [`CLAUDE.md`](CLAUDE.md) |
| Seguridad de sesión: access 15 min, refresh 30 min, vida máxima 1 h/8 h, una sesión activa, bloqueo tras 3 fallos, mensajes que no revelan datos | Tabla "Decisiones del usuario" P-1 a P-4 en el [ADR](docs/adr/0001-arquitectura.md); prompt del 7 nov |
| Corte inmediato por cuenta y sesión en todas las peticiones (opción B de P-9) | Prompt "Opción B para P-9" (7 nov); ADR |
| Solo baja de cuentas, sin cambio de roles ni cancelación automática | P-2 en el ADR |
| Contrato OpenAPI: regla de que todo contrato se documente y sea consultable, y de que se actualice ante cambios | Prompt del 7 nov; [`CLAUDE.md`](CLAUDE.md). Se separan dos archivos: [`docs/api/openapi-diseno.yaml`](docs/api/openapi-diseno.yaml) (objetivo, a mano) y [`docs/api/openapi.yaml`](docs/api/openapi.yaml) (generado por springdoc y verificado por `OpenApiContractIT`) |
| Perfil demo: el sembrador de préstamos solo en `demo` (decisión C-1 de la entrega 3) | Commit `127ab40` |
| Base embebida en lugar de Aiven para el despliegue de evaluación | [`readme.md`](readme.md) 2.4 y plan de la entrega 3; el autor pidió usar Aiven (prompt del 29 dic) y se cambió al descontinuarse el plan gratuito |
| Rama base del PR: PR #1 y #2 contra `main`; las entregas se encadenan en ramas `feature/entrega-N-AFRC` y `final-project-AFRC` | `gh pr list` **[V]** |
| Aprobación de commits y pushes | Prompts "haz commit", "usa la skill hacer-commit", "push ... y usa /crear-pr"; `hacer-commit` con `disable-model-invocation`; `git push` en `ask` |
| Límites de seguridad: no leer `.env`, no push a `main` | `deny` y hooks, sección 2 |
| Alcance de pruebas de video: solo funcionalidades básicas | Prompt del 29 dic ("solo haz pruebas de las funcionalidades basicas") |

## 5. Prácticas que funcionaron

1. **Plan técnico antes de codificar.** Los planes de [`docs/plans/`](docs/plans/) preceden a las implementaciones, con orden, dependencias y riesgos. En la entrega 3 el plan dividía el trabajo por pistas y archivos.
2. **Un propietario por archivo compartido.** El plan de la entrega 3 lo exige (por ejemplo, solo `database-engineer` crea migraciones; si otra pista necesita un cambio, usa V7 y lo coordina). Los cuatro merges de pistas sin conflictos reportados (`git log`) son consistentes con esto; **[NV]** que no hubiera conflictos resueltos a mano.
3. **Pruebas por criterio de aceptación.** Cada funcionalidad tiene su carpeta en [`docs/testing/playwright/`](docs/testing/playwright/) con `RESULTADO.md`; las historias tienen criterios (CA) que las especificaciones referencian (por ejemplo, CA9 en `devolver-equipos`).
4. **Revisión por un agente distinto del que implementó.** `us-reviewer` sobre `product-owner`; `arquitecto-sw` validando lo que escribió `backend-developer`/`frontend-developer`; `code-reviewer` en el flujo de `implementar-historia`. Esa validación encontró defectos reales (H-01 a H-05).
5. **Hooks como red de seguridad.** Formato, convenciones, SQL destructivo y git se validan sin depender de que el modelo recuerde el contrato.
6. **Registro de prompts.** `docs/ai-log/prompts.jsonl` registra 227 entradas **[V]**; [`PROMPTS.md`](PROMPTS.md) organiza los 3 mejores por sección.
7. **La IA devuelve decisiones al humano.** Los agentes listan "desvíos" y "preguntas abiertas" en vez de resolverlos en silencio (prompts del 6 y 7 nov, reporte del rediseño).
8. **Arquitectura verificable.** `ArchitectureTest` (ArchUnit) y `OpenApiContractIT` convierten el ADR y el contrato en pruebas. **[V]** que existen; **[NV]** que pasen.

## 6. Errores, límites y correcciones de la IA

### 6.1 Casos reales

| Caso | Qué pasó | Corrección | Fuente |
|---|---|---|---|
| CI de GitHub | La IA afirmó que el CI "nunca había corrido"; era falso | Se corrigió la afirmación. Lo comprobable: existía [`e2e.yml`](.github/workflows/e2e.yml) (humo E2E) y [`ci.yml`](.github/workflows/ci.yml) se añadió en `d34d18e` (H-03) | **[R]** la afirmación y su corrección; **[V]** los workflows |
| `.DS_Store` en un commit | Se coló un `.DS_Store` y se retiró | `.gitignore` incluye `.DS_Store` (agregado en `28ddf6b`). Hoy no hay ninguno versionado (`git ls-files`) | **[R]**; **[V]** el estado actual. No encontré el commit afectado en `git log` (puede haberse corregido antes de confirmar o con amend) |
| Perfil del sembrador | Un agente dejó `@Profile("dev \| demo")` contra la decisión C-1 | Revertido en `127ab40` a `@Profile("demo")`; en local se usa `dev,demo` | **[V]** el diff |
| E2E con reloj fijo | Las pruebas dependen de un reloj que arranca a las 09:00 de hoy (perfil `e2e`) y avanza | Es una decisión de diseño para respetar el horario de servicio (8:00 a 17:00), pero la fragilidad existe: si la zona o el reloj cambian, las pruebas pueden fallar | **[V]** [`readme.md`](readme.md) 2.6; **[NV]** estabilidad |
| Supuestos de Vercel | El plan del arquitecto daba por buenos `crons` junto con `services` en contenedor, límites y número de instancias sin contrastarlos con la documentación | La validación lo reconoce como no verificado. Posteriormente [`vercel.json`](vercel.json) incluye `crons` y el despliegue se hizo con las skills | **[V]** sección 5 de la validación; **[NV]** que el cron funcione en producción |
| Jira desactualizado | Los tickets no se mantuvieron al día con el avance | Sin corrección registrada | **[R]**; **[NV]** (no se consultó Jira) |
| Discrepancias de documentación | Hay desfases entre README, código y ADR | Ver 6.2 | **[V]** |
| H-04: E2E contradice el código | `devolver-equipos.spec.ts` CA9 esperaba un rechazo que PLAB-22 ya había cambiado; `RESULTADO.md` lo mostraba "OK" | Corregido por `8857de4` | **[V]** validación y commit |

### 6.2 Discrepancias de documentación observadas hoy

- [`readme.md`](readme.md) línea 189 dice que `docs/api/openapi.yaml` es la versión 0.8.0; el archivo declara 0.9.0 (commit `f886fea`).
- El README muestra diagramas con "MySQL 8 Aiven" (líneas 462 y 800) y el ADR/`CLAUDE.md` mantienen Aiven, mientras el despliegue real usa MySQL embebido (H-11 de la validación; sigue sin resolverse en el ADR).
- `readme.md` menciona `.claude/hooks/tests/run-hook-tests.sh`, pero esa carpeta está vacía.
- [`CLAUDE.md`](CLAUDE.md) describe el despliegue con "producción en Aiven"; el README dice lo contrario para la evaluación.
- [`docs/historias-de-usuario.md`](docs/historias-de-usuario.md) (RN-05a.8) y el ADR 2.8 siguen sin alinearse con C-3 y C-1 (H-19), según el arquitecto. Sin verificar si ya se corrigieron.
- Los resultados de ejecución y la cobertura están en [`reporte_pruebas.md`](reporte_pruebas.md), generado después por el agente `qa-tester`; este informe no repite sus cifras.

### 6.3 Límites estructurales

- **El registro de prompts no mide solo trabajo humano.** De las 227 entradas de [`prompts.jsonl`](docs/ai-log/prompts.jsonl), 152 son notificaciones de tareas y reportes de subagentes que el hook también captura, y 75 son prompts del autor (66 texto libre y 9 comandos con barra). **[V]** con un recuento por prefijo (`<task-notification`, `<agent-message`). Citar "227 prompts" como esfuerzo humano sería engañoso.
- **El arquitecto no ejecutó pruebas.** No tiene terminal; sus conclusiones son de lectura. Lo declara así.
- **Sin verificación independiente de pruebas en este reporte** (sección 7).
- **Atribución parcial.** 51 de 59 commits del autor llevan `Co-Authored-By`; los 8 restantes son sobre todo `merge:` (4), actualizaciones de README desde la web y ajustes menores. **[V]** conteo, **[NV]** clasificación exacta de los 8.
- **Commits del curso previos.** El repositorio incluye 25 commits de la plantilla y de otros alumnos (2024 a marzo de 2026); no son trabajo de este proyecto y se excluyen de las cifras.

### 6.4 Riesgos que quedan

1. Base embebida: los datos se pierden en cada arranque en frío y no hay segunda instancia segura (H-11).
2. Cron de Vercel y cabecera de secreto sin probar en producción **[NV]**.
3. Los cinco hallazgos medios y varios bajos (H-06 a H-19) se corrigieron solo en parte; los de severidad baja siguen abiertos salvo los commits citados.
4. Pruebas E2E sensibles al reloj; dependen de datos semilla y del perfil `e2e`.
5. Documentación con desfases (6.2) que un evaluador puede notar.
6. Dependencia de MCP externos (Vercel, Mermaid, Aiven, Atlassian) cuyo estado no se versiona.
7. El registro de prompts y [`PROMPTS.md`](PROMPTS.md) crecen sin límite (`prompts.md` pesa unos 296 KB y ~4.000 líneas).

## 7. Métricas

Todas **[V]** salvo indicación. Recuentos de archivos, no resultados.

| Métrica | Valor | Cómo |
|---|---|---|
| Commits del autor | 59 | `git log --author=ai4devs-repo` |
| Con `Co-Authored-By: Claude Sonnet 5.5` | 51 | `git log --format=%b` |
| Por tipo (todo el historial) | 24 `feat`, 11 `docs`, 6 `fix`, 5 `test`, 5 `chore`, 4 `merge` | prefijo del mensaje |
| Claves Jira distintas en commits | 17 | `PLAB-n` en asuntos |
| Commits por día | 12 (8 nov), 6 (27 dic), 4 (28 dic), 37 (29 dic) | `git log` |
| Líneas añadidas / borradas (59 commits, sin merges) | 87.050 / 1.672 en 2.007 cambios de archivo | `git log --numstat` |
| Frontend (sin specs) | +20.259 | por ruta |
| Backend `src/main` | +11.362 | por ruta |
| Backend `src/test` | +19.619 | por ruta |
| Specs de frontend | +4.366 | `*.spec.ts` |
| E2E | +9.241 | `e2e/` |
| Documentación (`docs/`) | +11.182 | |
| `prompts.md` / `readme.md` | +3.556 / +2.951 | |
| Configuración de IA (`.claude/`, `CLAUDE.md`, `.mcp.json`) | +1.288 / +68 / +12 | |
| Entradas en `prompts.jsonl` | 227 (152 automáticas, 75 del autor) | recuento |
| Distribución por día de esas entradas | 3 nov: 6; 6 nov: 36; 7 nov: 39; 8 nov: 44; 9 nov: 7; 27 dic: 8; 28 dic: 44; 29 dic: 43 | campo `ts` |
| Sesiones registradas | 2 (132 y 95 entradas) | campo `session` |
| Clases de prueba backend | 99 archivos, 29 `*IT.java`; 985 anotaciones `@Test` | recuento de texto |
| Specs de frontend | 39 archivos | recuento |
| Especificaciones E2E | 21 archivos en `e2e/tests/` | recuento |
| Carpetas de evidencia E2E | 21 en `docs/testing/playwright/` | listado |
| Migraciones Flyway | 6 (V1 a V6) | listado |
| Diagramas Mermaid | 16 fuentes `.mmd` y 15 PNG | listado; `estados-prestamo.mmd` no tiene PNG |
| Skills / subagentes / hooks | 13 / 9 / 8 | listado |

**Pruebas y cobertura:** no se ejecutó ninguna prueba para redactar este informe. Los resultados (pasan o no, cobertura) están en [`reporte_pruebas.md`](reporte_pruebas.md), que generó el agente `qa-tester` con ejecuciones reales. Los `RESULTADO.md` de [`docs/testing/playwright/`](docs/testing/playwright/) son evidencia declarada por los agentes de QA; no se re-ejecutaron. Los cinco commits `test(PLAB-n)` de la entrega 3 y el aviso de la validación ("Antes de cerrar la entrega: ejecutar `./mvnw verify -Pintegration`") indican que ese paso quedaba pendiente al validar.

## 8. Lecciones aprendidas y recomendaciones

1. **Escribe el contrato primero.** `CLAUDE.md` y las decisiones P-n en el ADR evitaron repetir reglas. Cuando una decisión cambia, actualízala en el contrato antes de delegar (el desvío del perfil `dev|demo` habría sido más improbable con C-1 ya escrito en el código y en el ADR).
2. **Separa quien hace de quien juzga.** Los revisores de solo lectura detectaron errores reales; mantener esa regla, y exigir que el revisor ejecute pruebas (el arquitecto no pudo).
3. **Trata cada afirmación de la IA como hipótesis.** El caso del CI y los supuestos de Vercel muestran que una frase segura puede ser falsa. Pide comando, archivo y línea como evidencia.
4. **Distingue lo verificado de lo leído.** Convertir "pasa" en un hecho requiere ejecutar. Para la entrega, correr `/verificar-calidad` y adjuntar su salida en `reporte_pruebas.md`.
5. **Mantén una fuente única para cada cosa.** Hay dos OpenAPI (diseño y generado), dos descripciones del despliegue (Aiven y embebido) y dos copias de prompts (`PROMPTS.md` y `prompts.md`, ambas de 4.087 líneas). Cada duplicado produce desfases. Decide cuál manda y enlaza.
6. **Separa en el registro los prompts humanos de los eventos automáticos.** Añadir un campo (`origen`) al hook de registro haría las métricas honestas sin cambiar el comportamiento.
7. **Integra Jira al final de cada historia.** `implementar-historia` incluye "actualiza Jira"; añadir una comprobación en `verificar-calidad` o en el hook `Stop` que falle si el ticket no cambió de estado.
8. **Aísla trabajo paralelo con worktrees y un propietario por archivo.** Funcionó en la entrega 3; documentarlo como práctica estándar y limpiar los worktrees tras la integración (siguen en `.claude/worktrees/`).
9. **Prueba los hooks.** La carpeta `.claude/hooks/tests/` está vacía; los hooks son código con efectos reales y merecen pruebas.
10. **Antes de entregar:** alinear `readme.md` (versión del contrato, base de datos), `CLAUDE.md` y el ADR con el despliegue real; `reporte_pruebas.md` ya existe; revisar que el Jira refleje el estado.

## Apéndice: qué no se verificó

- Resultados de cualquier prueba (unitarias, integración, E2E) y cobertura.
- Estado actual de Jira, Vercel, GitHub Actions y conectores MCP de Atlassian y Aiven.
- La afirmación de que el CI nunca había corrido y su corrección, el episodio de `.DS_Store` y la desactualización de Jira (relatados por el agente principal; sin rastro directo en el historial).
- Que Aiven descontinuó el MySQL gratuito (consta solo en el README).
- Contenido de `.env`: no se leyó (política del proyecto).
- Autoría exacta de 8 commits sin `Co-Authored-By` y el momento de los pushes.
