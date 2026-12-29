# Videos de la ejecución E2E básica

Grabaciones headless de Playwright (formato webm, rama `feature/entrega-2-AFRC`) de las funcionalidades básicas: registro, inicio de sesión, solicitud de equipos y el hito ciclo-prestamo. La duración aproximada es la de cada prueba (son pruebas rápidas, de 0,3 a 2,7 s). Las 24 pruebas pasaron (0 omitidas, 0 fallos).

No se generó `ejecucion-basica.mp4`: ffmpeg no está disponible en el equipo y no se instaló nada.

| Funcionalidad | Video | Prueba | Duración aprox. | Resultado |
|---|---|---|---|---|
| registro | [01-ca1-registro-correcto-crea-la-cuenta-y-lleva-a-iniciar-sesion-smoke.webm](registro/01-ca1-registro-correcto-crea-la-cuenta-y-lleva-a-iniciar-sesion-smoke.webm) | CA1 - Registro correcto crea la cuenta y lleva a iniciar sesión @smoke | 840ms | OK |
| registro | [02-ca2-correo-ya-registrado-muestra-ya-existe-una-cuenta-asociada-a-ese-c.webm](registro/02-ca2-correo-ya-registrado-muestra-ya-existe-una-cuenta-asociada-a-ese-c.webm) | CA2 - Correo ya registrado muestra "Ya existe una cuenta asociada a ese correo" | 377ms | OK |
| registro | [03-ca3-correo-no-institucional-muestra-usa-tu-correo-institucional.webm](registro/03-ca3-correo-no-institucional-muestra-usa-tu-correo-institucional.webm) | CA3 - Correo no institucional muestra "Usa tu correo institucional" | 347ms | OK |
| registro | [04-ca4-contrasena-abc123-muestra-el-mensaje-de-politica-de-contrasena.webm](registro/04-ca4-contrasena-abc123-muestra-el-mensaje-de-politica-de-contrasena.webm) | CA4 - Contraseña "abc123" muestra el mensaje de política de contraseña | 359ms | OK |
| registro | [05-ca5-sin-eleccion-de-rol-la-cuenta-nace-como-estudiante.webm](registro/05-ca5-sin-eleccion-de-rol-la-cuenta-nace-como-estudiante.webm) | CA5 - Sin elección de rol: la cuenta nace como ESTUDIANTE | 431ms | OK |
| login | [01-ca1-estudiante-inicia-sesion-y-accede-a-las-funciones-de-estudiante-sm.webm](login/01-ca1-estudiante-inicia-sesion-y-accede-a-las-funciones-de-estudiante-sm.webm) | CA1 - ESTUDIANTE inicia sesión y accede a las funciones de ESTUDIANTE @smoke | 507ms | OK |
| login | [02-ca1-encargado-sembrado-inicia-sesion-y-accede-a-las-funciones-de-encar.webm](login/02-ca1-encargado-sembrado-inicia-sesion-y-accede-a-las-funciones-de-encar.webm) | CA1 - ENCARGADO sembrado inicia sesión y accede a las funciones de ENCARGADO @smoke | 591ms | OK |
| login | [03-ca2-contrasena-equivocada-no-da-acceso-y-muestra-credenciales-invalida.webm](login/03-ca2-contrasena-equivocada-no-da-acceso-y-muestra-credenciales-invalida.webm) | CA2 - Contraseña equivocada no da acceso y muestra "Credenciales inválidas" | 387ms | OK |
| login | [04-ca2b-correo-inexistente-muestra-exactamente-el-mismo-mensaje-credencia.webm](login/04-ca2b-correo-inexistente-muestra-exactamente-el-mismo-mensaje-credencia.webm) | CA2b - Correo inexistente muestra exactamente el mismo mensaje "Credenciales inválidas" | 430ms | OK |
| login | [05-ca3-estudiante-que-intenta-una-accion-de-encargado-ve-acceso-denegado.webm](login/05-ca3-estudiante-que-intenta-una-accion-de-encargado-ve-acceso-denegado.webm) | CA3 - ESTUDIANTE que intenta una acción de ENCARGADO ve "Acceso denegado" | 540ms | OK |
| login | [06-ca4-sin-sesion-se-pide-iniciar-sesion-y-no-se-ve-ningun-dato.webm](login/06-ca4-sin-sesion-se-pide-iniciar-sesion-y-no-se-ve-ningun-dato.webm) | CA4 - Sin sesión se pide iniciar sesión y no se ve ningún dato | 312ms | OK |
| login | [07-ca5-la-cuenta-admin-inicial-inicia-sesion-y-accede-a-las-funciones-de.webm](login/07-ca5-la-cuenta-admin-inicial-inicia-sesion-y-accede-a-las-funciones-de.webm) | CA5 - La cuenta ADMIN inicial inicia sesión y accede a las funciones de ADMIN @smoke | 525ms | OK |
| login | [08-sesion-recargar-la-pagina-restaura-la-sesion-con-la-cookie-de-renovaci.webm](login/08-sesion-recargar-la-pagina-restaura-la-sesion-con-la-cookie-de-renovaci.webm) | Sesión - recargar la página restaura la sesión con la cookie de renovación | 480ms | OK |
| login | [09-sesion-el-refresh-token-va-en-cookie-httponly-y-el-access-token-no-se.webm](login/09-sesion-el-refresh-token-va-en-cookie-httponly-y-el-access-token-no-se.webm) | Sesión - el refresh token va en cookie HttpOnly y el access token no se guarda en el navegador | 438ms | OK |
| login | [10-sesion-cerrar-sesion-revoca-la-sesion-y-las-rutas-protegidas-vuelven-a.webm](login/10-sesion-cerrar-sesion-revoca-la-sesion-y-las-rutas-protegidas-vuelven-a.webm) | Sesión - cerrar sesión revoca la sesión y las rutas protegidas vuelven a pedir inicio de sesión | 519ms | OK |
| login | [11-sesion-tras-iniciar-sesion-se-vuelve-a-la-ruta-que-se-habia-pedido.webm](login/11-sesion-tras-iniciar-sesion-se-vuelve-a-la-ruta-que-se-habia-pedido.webm) | Sesión - tras iniciar sesión se vuelve a la ruta que se había pedido | 406ms | OK |
| login | [12-sesion-la-cuenta-recien-registrada-inicia-sesion-desde-el-aviso-de-reg.webm](login/12-sesion-la-cuenta-recien-registrada-inicia-sesion-desde-el-aviso-de-reg.webm) | Sesión - la cuenta recién registrada inicia sesión desde el aviso de registro | 549ms | OK |
| login | [13-sesion-un-segundo-inicio-de-sesion-desplaza-al-primero-y-no-se-restaur.webm](login/13-sesion-un-segundo-inicio-de-sesion-desplaza-al-primero-y-no-se-restaur.webm) | Sesión - un segundo inicio de sesión desplaza al primero y no se restaura al recargar | 475ms | OK |
| solicitud-de-equipos | [01-ca1-solicitud-correcta-nace-solicitado-y-aparece-en-mis-solicitudes-sm.webm](solicitud-de-equipos/01-ca1-solicitud-correcta-nace-solicitado-y-aparece-en-mis-solicitudes-sm.webm) | CA1 - Solicitud correcta: nace SOLICITADO y aparece en mis solicitudes @smoke | 943ms | OK |
| solicitud-de-equipos | [02-ca2-sin-unidades-suficientes-muestra-el-detalle-y-no-crea-la-solicitud.webm](solicitud-de-equipos/02-ca2-sin-unidades-suficientes-muestra-el-detalle-y-no-crea-la-solicitud.webm) | CA2 - Sin unidades suficientes muestra el detalle y no crea la solicitud | 1.0s | OK |
| solicitud-de-equipos | [03-ca3-rango-de-8-dias-muestra-el-rango-maximo-es-de-7-dias-y-no-se-envia.webm](solicitud-de-equipos/03-ca3-rango-de-8-dias-muestra-el-rango-maximo-es-de-7-dias-y-no-se-envia.webm) | CA3 - Rango de 8 días muestra "El rango máximo es de 7 días" y no se envía | 908ms | OK |
| solicitud-de-equipos | [04-ca4-rango-de-7-dias-se-acepta-y-crea-la-solicitud.webm](solicitud-de-equipos/04-ca4-rango-de-7-dias-se-acepta-y-crea-la-solicitud.webm) | CA4 - Rango de 7 días se acepta y crea la solicitud | 815ms | OK |
| ciclo-prestamo | [01-ca1-del-registro-a-la-devolucion-el-estudiante-pide-el-encargado-aprue.webm](ciclo-prestamo/01-ca1-del-registro-a-la-devolucion-el-estudiante-pide-el-encargado-aprue.webm) | CA1 - Del registro a la devolución: el estudiante pide, el encargado aprueba, entrega y recibe, y la disponibilidad se libera @smoke | 2.7s | OK |
| ciclo-prestamo | [02-ca2-ciclo-con-desperfectos-la-devolucion-con-observacion-cierra-el-pre.webm](ciclo-prestamo/02-ca2-ciclo-con-desperfectos-la-devolucion-con-observacion-cierra-el-pre.webm) | CA2 - Ciclo con desperfectos: la devolución con observación cierra el préstamo y el estudiante ve el resultado por la API | 1.5s | OK |

## Comando usado

Stack aislado `prestalab-video` (MySQL, API con perfil `dev,e2e` y web en el puerto 14200; credenciales desechables por `--env-file`), sin copias tarde/noche. Desde `e2e/`, por cada spec (el video se activa con la variable opcional `E2E_VIDEO=on` de `playwright.config.ts`):

```
E2E_VIDEO=on E2E_BASE_URL=http://localhost:14200 E2E_MYSQL_CONTAINER=prestalab-video-mysql-1 E2E_MYSQL_ROOT_PASSWORD=<desechable> SEED_PASSWORD=<desechable> \
  npx playwright test tests/<spec>.spec.ts --workers=1 --output=<directorio temporal>
```

Specs: `registro`, `login`, `solicitar-prestamo` (con `--grep "CA[1-4] -"`) y `ciclo-prestamo`. Siempre headless.
