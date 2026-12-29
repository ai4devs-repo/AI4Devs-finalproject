# Resultado E2E: rechazo-automatico

<!-- evidencia:inicio (generado por e2e/support/evidence.ts; no editar dentro del bloque) -->
## Matriz de resultados: rechazo-automatico

Resumen: 7 de 7 pruebas OK.

| Criterio | Prueba | Resultado | Evidencias |
|---|---|---|---|
| CA1 | CA1 - Una solicitud con inicio ayer pasa a RECHAZADO "Sin resolver a tiempo", con historial del sistema, y el estudiante lo ve y recibe la alerta @smoke | OK | [mis-solicitudes-rechazada-sin-resolver-a-tiempo](ca1-una-solicitud-con-inicio-ayer-pasa-a-rechazado-sin-resol-01-mis-solicitudes-rechazada-sin-resolver-a-tiempo.png)<br>[resultado-final](ca1-una-solicitud-con-inicio-ayer-pasa-a-rechazado-sin-resol-02-resultado-final.png) |
| CA2 | CA2 - Una solicitud con inicio hoy no se cierra: sigue SOLICITADO y sin alerta | OK | [solicitud-de-hoy-sigue-solicitada](ca2-una-solicitud-con-inicio-hoy-no-se-cierra-sigue-solicita-01-solicitud-de-hoy-sigue-solicitada.png)<br>[resultado-final](ca2-una-solicitud-con-inicio-hoy-no-se-cierra-sigue-solicita-02-resultado-final.png) |
| CA3 | CA3 - Ejecutar la revisión dos veces deja un solo historial de rechazo y una sola alerta | OK | [una-sola-alerta-tras-varias-ejecuciones](ca3-ejecutar-la-revision-dos-veces-deja-un-solo-historial-de-01-una-sola-alerta-tras-varias-ejecuciones.png)<br>[resultado-final](ca3-ejecutar-la-revision-dos-veces-deja-un-solo-historial-de-02-resultado-final.png) |
| CA4 | CA4 - El rechazo automático libera el cupo: el préstamo cerrado ya no cuenta entre los 3 en curso | OK | [cupo-liberado-tras-el-rechazo-automatico](ca4-el-rechazo-automatico-libera-el-cupo-el-prestamo-cerrado-01-cupo-liberado-tras-el-rechazo-automatico.png)<br>[resultado-final](ca4-el-rechazo-automatico-libera-el-cupo-el-prestamo-cerrado-02-resultado-final.png) |
| CA5 | CA5 - Endpoint interno: sin secreto, secreto incorrecto o vacío responden 401 INVALID_CRON_SECRET; un nombre desconocido, 404 solo con el secreto válido | OK | [endpoint-interno-protegido-por-secreto](ca5-endpoint-interno-sin-secreto-secreto-incorrecto-o-vacio--01-endpoint-interno-protegido-por-secreto.png)<br>[resultado-final](ca5-endpoint-interno-sin-secreto-secreto-incorrecto-o-vacio--02-resultado-final.png) |
| CA6 | CA6 - Un access token de ADMIN o de ENCARGADO no sirve en /api/internal/** | OK | [el-token-de-admin-no-sirve-en-las-tareas-internas](ca6-un-access-token-de-admin-o-de-encargado-no-sirve-en-api--01-el-token-de-admin-no-sirve-en-las-tareas-internas.png)<br>[resultado-final](ca6-un-access-token-de-admin-o-de-encargado-no-sirve-en-api--02-resultado-final.png) |
| CA4 | CA4 - La solicitud vencida cerrada por el sistema no ocupa el cupo: el estudiante conserva sus 3 solicitudes en curso reales | OK | [cupo-sin-la-solicitud-vencida](ca4-la-solicitud-vencida-cerrada-por-el-sistema-no-ocupa-el--01-cupo-sin-la-solicitud-vencida.png)<br>[resultado-final](ca4-la-solicitud-vencida-cerrada-por-el-sistema-no-ocupa-el--02-resultado-final.png) |
<!-- evidencia:fin -->
