# Rediseño visual de PrestaLab · Historias de usuario (borrador)

Claves provisionales HU-UI-xx (sin crear en Jira). No modifica `docs/historias-de-usuario.md`. Las historias no cambian reglas de negocio ni comportamiento: solo presentación, usabilidad y accesibilidad.

## Hallazgos del estado actual (verificados en `frontend/src/app`)

- No hay librería de UI: `package.json` solo trae Angular, rxjs y tslib. `styles.scss` está vacío; los estilos puntuales (colores `#0969da`, `#d0d7de`, `#57606a`) están sueltos en `layout.component.scss`. El resto de pantallas no tiene estilos.
- Pantallas existentes: inicio de sesión, registro, catálogo con búsqueda por fechas (`/catalog`), inventario y formulario de equipo (`/inventory`, ENCARGADO y ADMIN), solicitud de préstamo (`/loans/new`), mis solicitudes (`/loans/mine`), layout con navegación, y las páginas "Acceso denegado" y "Página no encontrada".
- Las devoluciones del ENCARGADO son un marcador ("Próximamente"); no se rediseñan. La bandeja de solicitudes del ENCARGADO ya existe (`features/loans/inbox.component.ts` e `inbox-loan-card.component.ts`) y muestra los resultados como tarjetas.
- Presentación actual de resultados de consulta: el inventario (`features/catalog/inventory.component.ts`) ya es tabla (6 columnas desde 768 px y tarjetas apiladas con `.table-stack` por debajo); el catálogo (`search.component.ts`), "Mis solicitudes" (`my-requests.component.ts`) y la bandeja los muestran como tarjetas o listas. Ver HU-UI-15.
- Estados de préstamo existentes: SOLICITADO, APROBADO, RECHAZADO, ENTREGADO, DEVUELTO, VENCIDO, CANCELADO. Estados de equipo: DISPONIBLE, MANTENIMIENTO (se muestra "No disponible"); en la búsqueda se deriva también "Agotado en estas fechas".
- El resumen de préstamo que recibe "Mis solicitudes" trae solo la fecha fin pactada (`endDate`), no la fecha fin efectiva (la del día de entrega cuando se entrega tarde). Por eso no se calculan días restantes ni de retraso (ver HU-UI-14).
- No existen modales ni notificaciones emergentes; los avisos son párrafos con `role="status"` o `role="alert"`. No existe imagen de equipo en el modelo. No hay iconos.
- Hay `data-testid` por todas partes (también `data-state` y `data-status`); deben conservarse.
- Hoy el nombre de la marca es el `h1` del layout y el título de cada página es un `h2`.

## Convenciones comunes de las historias

- Rol: ESTUDIANTE, ENCARGADO o ADMIN según quién usa la pantalla; "Todos los roles" para elementos compartidos.
- **Alcance técnico:** sin cambios en lógica de negocio, servicios, API, rutas, guards, modelos ni validaciones. Se permite estado de presentación (abrir/cerrar paneles, foco, contadores visuales). Sin dependencias nuevas; sin `!important` ni `::ng-deep`; sin emojis como iconos; textos en español.
- Anchos de verificación: 360, 768, 1024 y 1440 px. Rangos de diseño: menos de 768 px (compacto), de 768 a 1023 px (medio) y desde 1024 px (amplio).
- Los iconos son SVG propios incluidos en el repositorio (sin librería nueva) y llevan `aria-hidden="true"` cuando el texto ya transmite el significado.
- Fechas visibles en formato `dd/MM/yyyy` completo (por ejemplo, 12/03/2026).
- **Datos de prueba de las evidencias:** los estados difíciles de provocar (VENCIDO, equipo agotado, conflicto, error de red) se simulan con `page.route` de Playwright sobre las respuestas de la API; los escenarios que necesitan datos reales usan la semilla SQL de `e2e/support/sql.ts`. No se modifica el código del backend.
- HU-UI-01 y HU-UI-02 son **habilitadores técnicos**: no dan valor visible por sí solos al usuario y se aceptan como excepción al criterio de valor de INVEST; su valor se comprueba en las historias de pantalla que las usan.

### Definición de hecho común (accesibilidad y calidad)

Toda historia de pantalla (HU-UI-04 a HU-UI-09, HU-UI-12 y HU-UI-15) se da por hecha solo si cumple los cuatro escenarios comunes siguientes. Las historias los citan como EC-n.

**Escenario común EC-1: Conservar `data-testid` y contratos**
- Given las pruebas unitarias y E2E vigentes antes del cambio
- When se ejecutan sobre la pantalla rediseñada
- Then pasan sin modificar ningún selector `data-testid`, `data-state`, `data-status`, entrada ni salida de los componentes

**Escenario común EC-2: Sin desplazamiento horizontal**
- Given la pantalla cargada con datos
- When se mide a 360, 768, 1024 y 1440 px
- Then el ancho del documento no supera el del viewport

**Escenario común EC-3: Teclado, foco y área táctil**
- Given la pantalla a 360 px
- When se recorre con la tecla Tab
- Then cada control alcanzable muestra un foco visible con contraste de al menos 3:1, el orden de tabulación sigue el orden visual y, por debajo de 768 px, cada control mide al menos 44×44 px (excepto los enlaces dentro de un párrafo)

**Escenario común EC-4: Movimiento reducido y contraste**
- Given `prefers-reduced-motion: reduce` activo
- When se abre un panel o cambia un elemento de la pantalla
- Then no hay transiciones ni animaciones, y todo texto de la pantalla cumple los pares de contraste de HU-UI-01

Además, el título de cada pantalla es su único `h1` (la marca deja de ser encabezado, ver HU-UI-04) y todo campo tiene una etiqueta asociada.

## Índice y orden de implementación

| Orden | ID | Título | Rol | Prioridad | Estimación | Justificación |
|---|---|---|---|---|---|---|
| 1 | HU-UI-01 | Sistema de diseño: tokens y estilos base (habilitador técnico) | Todos los roles | Must | 5 pts | Sin tokens no hay coherencia; todo lo demás depende de esta base. |
| 2 | HU-UI-02 | Componentes base y migración de paginadores, avisos y estados (habilitador técnico) | Todos los roles | Must | 13 pts | Unifica lo repetido en tres pantallas (paginadores, avisos y estados de carga, vacío y error). |
| 3 | HU-UI-03 | Etiquetas de estado con color, icono y texto | Todos los roles | Must | 3 pts | Hoy el estado se ve como texto plano; es la información clave del préstamo. |
| 4 | HU-UI-04 | Layout y navegación responsive | Todos los roles | Must | 5 pts | Marco de todas las pantallas; sin él no hay móvil usable. |
| 5 | HU-UI-05 | Catálogo con búsqueda y filtros | ESTUDIANTE, ENCARGADO | Must | 8 pts | Es la puerta de entrada al préstamo y la pantalla más usada. |
| 6 | HU-UI-06 | Solicitud de préstamo | ESTUDIANTE | Must | 5 pts | Acción principal del negocio; debe ser clara y táctil. |
| 7 | HU-UI-07 | Mis solicitudes con estado y fecha fin legibles | ESTUDIANTE | Must | 3 pts | El estudiante necesita saber qué estado tiene lo pedido y cuándo vence. |
| 8 | HU-UI-15 | Resultados de consulta en tablas | ESTUDIANTE, ENCARGADO, ADMIN | Must | 8 pts | Petición expresa del usuario: toda pantalla que presenta resultados de una consulta usa tabla; afecta a las tres pantallas de trabajo diario (catálogo, mis solicitudes y bandeja). |
| 9 | HU-UI-08 | Acceso: inicio de sesión y registro | ESTUDIANTE, ENCARGADO, ADMIN | Should | 3 pts | Funciona hoy; mejora identidad y claridad de errores. |
| 10 | HU-UI-09 | Inventario y formulario de equipo | ENCARGADO, ADMIN | Should | 5 pts | Herramienta de trabajo diario con tabla densa; mejora eficiencia, no desbloquea el préstamo. |
| 11 | HU-UI-10 | Indicador visual de unidades disponibles | ESTUDIANTE | Should | 3 pts | Rasgo distintivo del catálogo; complementa el texto de HU-UI-05. |
| 12 | HU-UI-11 | Revisión final de accesibilidad | Todos los roles | Should | 2 pts | Los criterios viven en la definición de hecho; esta pasada final consolida y verifica estructura y anuncios. |
| 13 | HU-UI-12 | Páginas de acceso denegado y no encontrada | Todos los roles | Could | 2 pts | Páginas de baja frecuencia. |
| 14 | HU-UI-13 | Imagen del equipo con imagen de respaldo | ESTUDIANTE | Won't (esta entrega) | 3 pts | El modelo no trae imagen; mostrarla exige cambiar la API. |
| 15 | HU-UI-14 | Días restantes y de retraso en "Mis solicitudes" | ESTUDIANTE | Won't (esta entrega) | 3 pts | La API no expone la fecha fin efectiva; calcularlo con la fecha pactada daría datos erróneos. |

Total estimado (sin HU-UI-13 ni HU-UI-14): 65 puntos (Must 50, Should 13, Could 2).

Dependencias: HU-UI-01 antes que todo; HU-UI-02 y HU-UI-03 antes de las pantallas; HU-UI-04 antes de verificar responsive de cualquier pantalla. HU-UI-05 a HU-UI-09, HU-UI-12 y HU-UI-15 son independientes entre sí en su alcance, pero **HU-UI-15 sustituye la presentación en tarjetas** de RN-UI-05.2, RN-UI-05.3 y RN-UI-07.5 (prevalece HU-UI-15; el resto de HU-UI-05 y HU-UI-07 se mantiene) y reutiliza el estado de HU-UI-03 y el indicador de HU-UI-10 donde existan. **HU-UI-10 depende de HU-UI-05** (la fila del catálogo y el texto "N unidades disponibles") **y de HU-UI-07** (en "Mis solicitudes" no aparece este indicador; la fecha fin que HU-UI-07 destaca es la base de HU-UI-14). HU-UI-11 va al final, después de todas las pantallas. HU-UI-14 depende de HU-UI-07 y de un cambio de API fuera de alcance. Cada historia se entrega con evidencias Playwright a los cuatro anchos.

---

## Must

### HU-UI-01 · Sistema de diseño: tokens y estilos base
**Prioridad:** Must (habilitador técnico)
**Historia:** Como ESTUDIANTE, ENCARGADO o ADMIN quiero que toda la aplicación use los mismos colores, tipografía, espaciados y formas para reconocer PrestaLab como un solo producto y encontrar lo importante sin esfuerzo.

**Reglas de negocio**
- RN-UI-01.1 Existe un único conjunto de variables CSS globales (`--…`) para color, tipografía, espaciado, radios, sombras y duraciones, definido en los estilos globales.
- RN-UI-01.2 Los valores de color, espaciado, radio, sombra y duración de los estilos de componentes se escriben con `var(--…)`. Excepciones: los puntos de corte (definidos en un único mixin o variable SCSS), el valor `0`, bordes de `1px` y porcentajes.
- RN-UI-01.3 La paleta usa estos valores hexadecimales: fondo de página `#F5F7FA`, superficie `#FFFFFF`, texto `#1F2933`, texto secundario `#52606D`, primario `#0B5FA5`, texto sobre primario `#FFFFFF`, borde de control `#7B8794`, información (texto `#0B5FA5` sobre `#E8F1FA`), éxito (`#067647` sobre `#ECFDF3`), advertencia (`#8A4B00` sobre `#FFF7E6`), error (`#B42318` sobre `#FEF3F2`) y neutro (`#3E4C59` sobre `#EEF1F4`).
- RN-UI-01.4 Cada par de texto y fondo alcanza como mínimo el contraste de esta tabla (valores esperados; se verifican midiendo):

| Texto | Fondo | Contraste mínimo |
|---|---|---|
| `#1F2933` | `#FFFFFF` | 14:1 |
| `#1F2933` | `#F5F7FA` | 13:1 |
| `#52606D` | `#FFFFFF` | 6:1 |
| `#52606D` | `#F5F7FA` | 5,5:1 |
| `#FFFFFF` | `#0B5FA5` | 6:1 |
| `#0B5FA5` | `#FFFFFF` | 6:1 |
| `#0B5FA5` | `#E8F1FA` | 5:1 |
| `#067647` | `#ECFDF3` | 5:1 |
| `#8A4B00` | `#FFF7E6` | 6:1 |
| `#B42318` | `#FEF3F2` | 5,5:1 |
| `#3E4C59` | `#EEF1F4` | 7:1 |
| `#7B8794` (borde de control) | `#FFFFFF` | 3,5:1 |

- RN-UI-01.5 Hay como máximo 2 variables de sombra (`--shadow-sm`, `--shadow-md`) y ningún `linear-gradient` en los estilos.
- RN-UI-01.6 La tipografía usa la pila de fuentes del sistema; no se añaden ni reemplazan librerías de UI ni fuentes externas.
- RN-UI-01.7 Hay dos variables de ancho: `--content-max-width: 1280px` (contenido principal) y `--text-max-width: 75ch` (solo bloques de texto corrido).

**Criterios de aceptación**
**Escenario 1: Variables disponibles**
- Given que la aplicación está cargada
- When se inspeccionan los estilos globales
- Then existen variables para color, tipografía, espaciado, radios, sombras y duraciones, y las de ancho valen `1280px` y `75ch` (RN-UI-01.1, RN-UI-01.7)

**Escenario 2: Sin valores sueltos**
- Given los estilos de los componentes
- When se buscan literales hexadecimales, `rgb(`, `hsl(` y propiedades de sombra, espaciado, radio o duración con valor distinto de `var(`, `0`, `1px` o porcentaje
- Then no aparece ninguno fuera del archivo de variables y del mixin de puntos de corte (RN-UI-01.2)

**Escenario 3: Paleta fija**
- Given el archivo de variables
- When se comparan sus colores con la lista de RN-UI-01.3
- Then los valores hexadecimales coinciden con los definidos (RN-UI-01.3)

**Escenario 4: Contraste de la paleta**
- Given la paleta definida
- When se mide el contraste de cada par de la tabla
- Then todos alcanzan o superan el mínimo indicado (RN-UI-01.4)

**Escenario 5: Sombras y degradados**
- Given los estilos de la aplicación
- When se buscan variables de sombra y `linear-gradient`
- Then hay como máximo 2 variables de sombra y ningún `linear-gradient` (RN-UI-01.5)

**Escenario 6: Sin dependencias nuevas**
- Given el archivo de dependencias del frontend
- When se compara con el estado previo al rediseño
- Then no hay librerías ni fuentes externas agregadas (RN-UI-01.6)

---

### HU-UI-02 · Componentes base y migración de paginadores, avisos y estados
**Prioridad:** Must (habilitador técnico)
**Historia:** Como ESTUDIANTE, ENCARGADO o ADMIN quiero que botones, campos, tarjetas, avisos, paginación y estados de pantalla se vean y se comporten igual en catálogo, mis solicitudes e inventario para saber qué hacer sin volver a aprender cada pantalla.

Nota de alcance (Opción A): esta historia migra los paginadores, avisos y estados (cargando, vacío, error con reintento) de las tres pantallas. HU-UI-05, HU-UI-07 y HU-UI-09 solo tratan la composición propia de su pantalla. Si 13 puntos resultan grandes para una iteración, se puede dividir en "componentes" y "migración" sin cambiar las reglas.

**Reglas de negocio**
- RN-UI-02.1 Hay una sola definición visual de: botón (primario, secundario, peligro, deshabilitado), campo con etiqueta y mensaje de error, tarjeta, tabla, aviso (éxito, información, advertencia, error), paginación y estados de pantalla (cargando, vacío, error con reintento, éxito).
- RN-UI-02.2 Los componentes reutilizan los mismos `data-testid`, `role`, `aria-*`, entradas y salidas que hoy usan las pantallas y las pruebas.
- RN-UI-02.3 Todo control interactivo muestra un foco visible con contraste de 3:1 y, por debajo de 768 px, mide al menos 44×44 px (excepto los enlaces dentro de un párrafo).
- RN-UI-02.4 Un error nunca se comunica solo por color: el mensaje lleva icono (`aria-hidden="true"`) y texto, se anuncia con `role="alert"`, el campo con error lleva `aria-invalid="true"` y se enlaza al mensaje con `aria-describedby`.
- RN-UI-02.5 No hay tarjetas dentro de tarjetas.
- RN-UI-02.6 Los tres paginadores (catálogo, mis solicitudes e inventario) se ven idénticos y conservan sus textos "Anterior", "Siguiente" y "Página X de Y".
- RN-UI-02.7 Los avisos y los estados de carga, vacío y error con "Reintentar" de catálogo, mis solicitudes e inventario usan las definiciones de RN-UI-02.1 y conservan sus textos.
- RN-UI-02.8 No se añaden modales ni notificaciones emergentes mientras no exista una pantalla que los necesite.

**Criterios de aceptación**
**Escenario 1: Consistencia visual**
- Given las pantallas de catálogo, mis solicitudes e inventario
- When se comparan sus botones de acción y su paginador a 1024 px
- Then tienen el mismo tamaño, color, radio y tipografía (RN-UI-02.1, RN-UI-02.6)

**Escenario 2: Botón deshabilitado durante el envío**
- Given que se está enviando un formulario
- When se observa el botón principal
- Then se ve deshabilitado, conserva su texto y su atributo `disabled` impide activarlo con teclado y toque (RN-UI-02.1)

**Escenario 3: Error accesible**
- Given un campo con un error de validación
- When aparece el mensaje
- Then el mensaje tiene `role="alert"`, icono con `aria-hidden="true"` y texto, y el campo tiene `aria-invalid="true"` y `aria-describedby` apuntando al mensaje (RN-UI-02.4, RN-UI-02.2)

**Escenario 4: Estados migrados en las tres pantallas**
- Given una respuesta con error en cada una de las tres pantallas
- When aparece el estado de error
- Then cada una muestra el mismo diseño de error con su texto actual y el botón "Reintentar" (RN-UI-02.7)

**Escenario 5: Paginador idéntico**
- Given una lista con más de una página en cada pantalla
- When se mide el paginador a 360 px
- Then los botones "Anterior" y "Siguiente" miden al menos 44×44 px, muestran "Página X de Y" y tienen foco visible (RN-UI-02.3, RN-UI-02.6)

**Escenario 6: Sin tarjetas anidadas**
- Given cualquier pantalla con tarjetas
- When se inspecciona el DOM
- Then ninguna tarjeta contiene otra tarjeta (RN-UI-02.5)

**Escenario 7: Sin modales**
- Given las pantallas actuales
- When se buscan diálogos, modales o avisos emergentes
- Then no existe ninguno (RN-UI-02.8)

**Escenario 8: Pruebas existentes intactas**
- Given las pruebas unitarias y E2E actuales
- When se ejecutan tras el cambio
- Then pasan sin modificar sus selectores `data-testid` (RN-UI-02.2)

---

### HU-UI-03 · Etiquetas de estado con color, icono y texto
**Prioridad:** Must
**Historia:** Como ESTUDIANTE quiero ver el estado de cada préstamo y la disponibilidad de cada equipo con color, icono y texto para entender en qué punto está mi solicitud sin depender solo del color.

**Reglas de negocio**
- RN-UI-03.1 Cada estado de préstamo existente (SOLICITADO, APROBADO, ENTREGADO, VENCIDO, DEVUELTO, RECHAZADO, CANCELADO) tiene una combinación fija y única de color, icono y texto con la etiqueta actual ("Solicitado", "Aprobado", etc.).
- RN-UI-03.2 Los estados de equipo tienen estas etiquetas: en el inventario, "Disponible" y "No disponible" (mantenimiento); en la búsqueda, "N unidades disponibles" (con N mayor que 1), "1 unidad disponible", "Agotado en estas fechas" y "No disponible".
- RN-UI-03.3 El texto de cada etiqueta cumple contraste de 4,5:1 sobre su fondo, usando los pares de HU-UI-01.
- RN-UI-03.4 Las etiquetas conservan `data-testid`, `data-status` y `data-state` actuales.
- RN-UI-03.5 Dos estados distintos nunca comparten icono; "Disponible" y "N unidades disponibles" son el mismo estado en dos contextos y comparten icono.

**Criterios de aceptación**
**Escenario 1: Siete estados distinguibles**
- Given préstamos en los siete estados
- When se listan en "Mis solicitudes"
- Then cada uno muestra su icono, color y texto propios (RN-UI-03.1)

**Escenario 2: Visualización sin color**
- Given la lista en escala de grises
- When se comparan dos estados
- Then se distinguen por icono y texto (RN-UI-03.5)

**Escenario 3: Equipo en mantenimiento**
- Given un equipo con estado MANTENIMIENTO
- When aparece en el catálogo
- Then muestra la etiqueta "No disponible" con su icono y sin botón "Solicitar" (RN-UI-03.2)

**Escenario 4: Singular y plural**
- Given un equipo con 1 unidad libre y otro con 3
- When aparecen en los resultados
- Then se leen "1 unidad disponible" y "3 unidades disponibles" (RN-UI-03.2)

**Escenario 5: Estado en el inventario**
- Given un equipo DISPONIBLE y otro en MANTENIMIENTO
- When el ENCARGADO abre el inventario
- Then ve las etiquetas "Disponible" y "No disponible" con iconos distintos (RN-UI-03.2, RN-UI-03.5)

**Escenario 6: Contraste de etiquetas**
- Given todas las etiquetas de estado
- When se mide el contraste de su texto sobre su fondo
- Then todas alcanzan 4,5:1 (RN-UI-03.3)

**Escenario 7: Atributos de prueba**
- Given una etiqueta de estado
- When se inspecciona el DOM
- Then conserva `data-testid` y `data-status` o `data-state` (RN-UI-03.4)

---

### HU-UI-04 · Layout y navegación responsive
**Prioridad:** Must
**Historia:** Como ESTUDIANTE, ENCARGADO o ADMIN quiero una cabecera y una navegación que se adapten al tamaño de mi pantalla para llegar a cualquier sección con el pulgar en el móvil y verla completa en el escritorio.

**Reglas de negocio**
- RN-UI-04.1 Por debajo de 768 px la navegación es compacta (menú desplegable) y el nombre de la aplicación, el usuario y "Cerrar sesión" siguen accesibles.
- RN-UI-04.2 Desde 768 px la navegación se muestra en una barra horizontal; la sección activa se distingue por forma (subrayado o indicador) además del color y conserva `aria-current="page"`.
- RN-UI-04.3 Los enlaces visibles dependen del rol exactamente como hoy; no cambian rutas ni permisos.
- RN-UI-04.4 El contenido principal tiene un ancho máximo de 1280 px (`--content-max-width`), centrado; solo los bloques de texto corrido se limitan a 75 caracteres (`--text-max-width`).
- RN-UI-04.5 Hay un enlace "Saltar al contenido" visible al recibir el foco, que lleva al contenido principal.
- RN-UI-04.6 El nombre de la marca deja de ser un encabezado (`h1`) y conserva `data-testid="app-title"`; el título de cada página pasa a ser el `h1`.
- RN-UI-04.7 Se conservan los `data-testid` de cabecera, navegación, usuario, rol, cierre de sesión y contenido.

**Criterios de aceptación**
**Escenario 1: Menú compacto en móvil**
- Given un viewport de 360 px y una sesión de ESTUDIANTE
- When abro el menú
- Then veo solo las secciones de mi rol y puedo activarlas con toque y teclado (RN-UI-04.1, RN-UI-04.3)

**Escenario 2: Navegación completa en escritorio**
- Given un viewport de 1440 px y una sesión de ENCARGADO
- When cargo cualquier pantalla
- Then la barra muestra solo las secciones de ENCARGADO y marca la activa con indicador y `aria-current="page"` (RN-UI-04.2, RN-UI-04.3)

**Escenario 3: Marco sin desplazamiento horizontal**
- Given la cabecera, la navegación y el marco del contenido principal
- When se miden a 360, 768, 1024 y 1440 px
- Then ninguno de los tres supera el ancho del viewport (RN-UI-04.1, RN-UI-04.2)

**Escenario 4: Ancho máximo del contenido**
- Given un viewport de 1440 px
- When cargo cualquier pantalla
- Then el contenido principal mide como máximo 1280 px y queda centrado (RN-UI-04.4)

**Escenario 5: Salto al contenido**
- Given la página recién cargada
- When pulso Tab una vez
- Then aparece "Saltar al contenido" con foco visible (RN-UI-04.5)

**Escenario 6: Marca sin encabezado**
- Given cualquier pantalla con sesión iniciada
- When se inspecciona la cabecera
- Then el elemento con `data-testid="app-title"` existe, muestra el nombre de la aplicación y no es un `h1` (RN-UI-04.6, RN-UI-04.7)

---

### HU-UI-05 · Catálogo con búsqueda y filtros
**Prioridad:** Must
**Historia:** Como ESTUDIANTE quiero buscar equipos con filtros claros y ver tarjetas con categoría y disponibilidad para elegir rápidamente qué solicitar en mis fechas. El ENCARGADO y el ADMIN usan la misma pantalla para consultar disponibilidad, sin la acción "Solicitar".

Esta historia trata la composición propia del catálogo; paginador, avisos y estados vienen de HU-UI-02. **Nota:** desde HU-UI-15 los resultados se presentan en tabla desde 768 px y en filas apiladas por debajo; por eso RN-UI-05.2 (cuadrícula) y la forma de tarjeta de RN-UI-05.3 quedan sustituidas por HU-UI-15, que conserva el contenido de RN-UI-05.3. Los escenarios 1, 4, 5 y 7 de esta historia se verifican sobre la fila de la tabla.

**Reglas de negocio**
- RN-UI-05.1 Los filtros (nombre, categoría, fecha de inicio, fecha de fin) están visibles y agrupados por encima de los resultados. Por debajo de 768 px se recogen en un panel desplegable cuyo contador indica los filtros aplicados: cuenta 1 si el nombre no está vacío y 1 si la categoría es distinta de "Todas"; las fechas no cuentan.
- RN-UI-05.2 Los resultados se muestran en cuadrícula: 1 columna por debajo de 768 px, 2 de 768 a 1023 px, 3 de 1024 a 1279 px y 4 desde 1280 px.
- RN-UI-05.3 Cada tarjeta muestra nombre, categoría, descripción (si existe), la etiqueta de disponibilidad de HU-UI-03 ("N unidades disponibles" o "1 unidad disponible", "Agotado en estas fechas", "No disponible") y la acción "Solicitar" solo en los casos y para los roles en que hoy se ofrece.
- RN-UI-05.4 Los mensajes y validaciones de rango de fechas no cambian y se muestran junto al campo con el diseño de HU-UI-02.
- RN-UI-05.5 El texto de estado vacío es el actual: "No se encontraron equipos con esos criterios."

**Criterios de aceptación**
**Escenario 1: Cuadrícula adaptable**
- Given resultados de búsqueda
- When veo la pantalla a 360, 768, 1024 y 1440 px
- Then se muestran 1, 2, 3 y 4 columnas respectivamente (RN-UI-05.2)

**Escenario 2: Filtros en móvil**
- Given un viewport de 360 px
- When abro el panel de filtros, cambio la categoría a una distinta de "Todas" y pulso "Buscar"
- Then el panel se cierra, los resultados se actualizan y el contador muestra 1 filtro aplicado (RN-UI-05.1)

**Escenario 3: Rango inválido**
- Given una fecha de fin anterior a la de inicio
- When pulso "Buscar"
- Then veo "La fecha fin no puede ser anterior a la fecha inicio" junto al campo, con icono, y no se lanza la búsqueda (RN-UI-05.4)

**Escenario 4: Equipo agotado**
- Given un equipo sin unidades libres en el rango
- When aparece en los resultados
- Then muestra "Agotado en estas fechas" y no ofrece "Solicitar" (RN-UI-05.3)

**Escenario 5: Equipo con unidades**
- Given un equipo con 3 unidades libres y sesión de ESTUDIANTE
- When aparece en los resultados
- Then la tarjeta muestra nombre, categoría, "3 unidades disponibles" y "Solicitar" (RN-UI-05.3)

**Escenario 6: Sin resultados**
- Given una búsqueda sin coincidencias
- When termina la carga
- Then veo "No se encontraron equipos con esos criterios." con el estilo de estado vacío (RN-UI-05.5)

**Escenario 7: Consulta del ENCARGADO**
- Given una sesión de ENCARGADO y un equipo con unidades libres
- When abro el catálogo
- Then veo la tarjeta con su disponibilidad y sin el botón "Solicitar" (RN-UI-05.3)

Cumple además EC-1 a EC-4.

---

### HU-UI-06 · Solicitud de préstamo
**Prioridad:** Must
**Historia:** Como ESTUDIANTE quiero ver las condiciones, las fechas, los equipos y la acción principal de la solicitud en un orden claro para enviar mi solicitud sin errores.

**Reglas de negocio**
- RN-UI-06.1 El orden visible es: avisos de elegibilidad, fechas, búsqueda para añadir equipos, equipos solicitados con cantidades, errores generales y botón principal de envío.
- RN-UI-06.2 Las condiciones que hoy muestra o valida la pantalla (rango máximo de 7 días, máximo de 3 préstamos en curso, préstamo vencido pendiente) se presentan en un resumen visible; no se agregan textos con reglas nuevas.
- RN-UI-06.3 El aviso de elegibilidad (`loan-request-warning`) es un párrafo informativo con `role="status"`, icono y texto, sin enlace.
- RN-UI-06.4 El enlace "Ver mis solicitudes" (`loan-request-view-mine`) aparece solo dentro del error general que sigue a un envío rechazado con LOAN_LIMIT_REACHED u OVERDUE_LOAN_PENDING.
- RN-UI-06.5 Cada equipo solicitado muestra nombre, unidades disponibles informativas, cantidad editable y "Quitar", en una fila que por debajo de 768 px se apila.
- RN-UI-06.6 El botón de envío es el único primario de la pantalla, se deshabilita mientras se envía y mantiene su texto actual.
- RN-UI-06.7 Los errores por campo y de carrito conservan su texto, código y `data-testid`, y siguen el diseño de HU-UI-02.

**Criterios de aceptación**
**Escenario 1: Envío correcto**
- Given fechas válidas y un equipo con cantidad 1
- When pulso el botón de envío
- Then el botón se deshabilita durante el envío y llego a "Mis solicitudes" con el aviso de solicitud creada (RN-UI-06.6)

**Escenario 2: Unidades insuficientes**
- Given una cantidad mayor a las unidades libres
- When envío la solicitud
- Then veo "Unidades insuficientes" junto al equipo, con icono y texto (RN-UI-06.7)

**Escenario 3: Aviso por préstamo vencido**
- Given que tengo un préstamo VENCIDO sin devolver
- When abro la solicitud
- Then veo el aviso informativo actual con icono y texto, sin enlace, visible sin desplazarme a 1024 px (RN-UI-06.2, RN-UI-06.3)

**Escenario 4: Límite alcanzado al enviar**
- Given que ya tengo 3 préstamos en curso
- When envío la solicitud
- Then veo el error general con icono y texto y debajo el enlace "Ver mis solicitudes" (RN-UI-06.4)

**Escenario 5: Orden de la pantalla**
- Given un aviso de elegibilidad, fechas y un equipo añadido
- When recorro la pantalla de arriba abajo
- Then el orden es avisos, fechas, búsqueda de equipos, equipos solicitados, errores generales y botón de envío (RN-UI-06.1)

**Escenario 6: Móvil**
- Given un viewport de 360 px y tres equipos solicitados
- When reviso la pantalla
- Then cada fila se apila y sus controles miden al menos 44×44 px (RN-UI-06.5)

Cumple además EC-1 a EC-4.

---

### HU-UI-07 · Mis solicitudes con estado y fecha fin legibles
**Prioridad:** Must
**Historia:** Como ESTUDIANTE quiero ver mis solicitudes con su estado y su fecha fin destacados para saber qué debo hacer y cuándo vencen mis préstamos en curso.

Esta historia trata la composición propia de la lista; filtro, avisos, paginador y estados vienen de HU-UI-02. **Nota:** desde HU-UI-15 la lista se presenta en tabla desde 768 px; RN-UI-07.5 (columnas de tarjetas) queda sustituida por HU-UI-15, y el escenario 7 de esta historia deja de aplicar. El contenido de RN-UI-07.1 a RN-UI-07.4 se mantiene.

**Reglas de negocio**
- RN-UI-07.1 Cada solicitud muestra número, etiqueta de estado (HU-UI-03), rango de fechas en formato `dd/MM/yyyy`, equipos con cantidades y, para RECHAZADO y CANCELADO, el motivo.
- RN-UI-07.2 La fecha fin se muestra destacada con el rótulo "Fecha fin" solo en las solicitudes ENTREGADO y VENCIDO. En las demás no se destaca. Se usa la fecha fin pactada; no se calculan días ni se llama "devolución".
- RN-UI-07.3 El texto de lista vacía es el actual: sin filtro, "Aún no tienes solicitudes. Busca un equipo en el catálogo para pedir tu primer préstamo."; con filtro por estado, "No tienes solicitudes con ese estado." Difiere del texto de SH-01 en `docs/historias-de-usuario.md` ("No tienes préstamos con ese filtro"); esta entrega no cambia textos y la diferencia queda para que producto decida.
- RN-UI-07.4 El enlace "Nueva solicitud" es visible tanto con lista como con lista vacía.
- RN-UI-07.5 Por debajo de 1024 px cada solicitud es una tarjeta en una columna; desde 1024 px se muestran en dos columnas.

**Criterios de aceptación**
**Escenario 1: Fecha fin en préstamo entregado**
- Given una solicitud ENTREGADO del 10/03/2026 al 12/03/2026
- When la veo en la lista
- Then muestra la etiqueta "Entregado" y "Fecha fin: 12/03/2026" destacada (RN-UI-07.2)

**Escenario 2: Fecha fin en préstamo vencido**
- Given una solicitud VENCIDO del 05/03/2026 al 07/03/2026
- When la veo en la lista
- Then muestra la etiqueta "Vencido" y "Fecha fin: 07/03/2026" destacada (RN-UI-07.2)

**Escenario 3: Aprobado sin fecha destacada**
- Given una solicitud APROBADO del 10/03/2026 al 12/03/2026
- When la veo en la lista
- Then el rango se muestra con el texto normal y no aparece el rótulo "Fecha fin" destacado (RN-UI-07.2)

**Escenario 4: Motivo de rechazo**
- Given una solicitud RECHAZADO con motivo "No recogido"
- When la veo en la lista
- Then el motivo aparece en la tarjeta (RN-UI-07.1)

**Escenario 5: Sin solicitudes**
- Given que no tengo solicitudes
- When abro la pantalla
- Then veo el texto de lista vacía actual y el enlace "Nueva solicitud" bien visible (RN-UI-07.3, RN-UI-07.4)

**Escenario 6: Filtro sin coincidencias**
- Given que filtro por "Devuelto" sin préstamos devueltos
- When se actualiza la lista
- Then veo "No tienes solicitudes con ese estado." (RN-UI-07.3)

**Escenario 7: Columnas según ancho**
- Given al menos 2 solicitudes
- When veo la lista a 360, 1023 y 1024 px
- Then se muestra 1 columna a 360 y 1023 px, y 2 columnas a 1024 px (RN-UI-07.5)

Cumple además EC-1 a EC-4.

---

### HU-UI-15 · Resultados de consulta en tablas
**Prioridad:** Must
**Historia:** Como ESTUDIANTE, ENCARGADO o ADMIN quiero que las pantallas de búsqueda y de consulta (catálogo, mis solicitudes y bandeja de solicitudes) muestren sus resultados en tablas con columnas fijas para comparar varios resultados de un vistazo y encontrar el dato que busco sin recorrer tarjetas.

Alcance: catálogo (ESTUDIANTE, ENCARGADO y ADMIN), "Mis solicitudes" (ESTUDIANTE) y bandeja de solicitudes (ENCARGADO). El inventario ya es tabla (HU-UI-09) y sirve de referencia visual. No cambia datos, filtros, orden, paginación ni acciones; solo la presentación de los resultados. Si 8 puntos resultan grandes para una iteración, se puede dividir por pantalla (una historia por pantalla) sin cambiar las reglas.

**Reglas de negocio**
- RN-UI-15.1 Desde 768 px, cada una de las tres pantallas muestra sus resultados en una tabla semántica: `<table>` con `<caption>` (puede ocultarse visualmente) o `aria-label`, encabezados `<th scope="col">` y, en cada fila, la primera celda como `<th scope="row">`. No se usa una tabla para maquetar los filtros ni los avisos.
- RN-UI-15.2 Columnas del catálogo, en este orden: Equipo (nombre y descripción si existe), Categoría, Disponibilidad (`app-equipment-state-badge` con el texto de HU-UI-03 y, si existe HU-UI-10, `app-units-indicator`) y Acción ("Solicitar", solo en los casos y para los roles en que hoy se ofrece; en los demás casos la celda queda vacía).
- RN-UI-15.3 Columnas de "Mis solicitudes", en este orden: Estado (etiqueta de HU-UI-03), Fechas (`dd/MM/yyyy`, con el rótulo "Fecha fin" destacado solo en ENTREGADO y VENCIDO, según RN-UI-07.2), Equipos (con cantidades) y Motivo (solo con valor en RECHAZADO y CANCELADO; vacío en los demás). El número de solicitud se conserva en la primera celda de la fila.
- RN-UI-15.4 Columnas de la bandeja, en este orden: Solicitante, Fechas, Equipos (con cantidades), Estado y Acciones. En Acciones, "Aprobar" y "Rechazar" aparecen solo en las solicitudes en que hoy se ofrecen; la confirmación de aprobación y el campo de motivo del rechazo se despliegan en la misma celda (inline), no en un modal ni fuera de la fila. Los avisos de aprobación, rechazo, ocupado, error y faltantes por solicitud se muestran dentro de la fila con su texto actual.
- RN-UI-15.5 Por debajo de 768 px cada fila se convierte en una tarjeta con la clase `.table-stack`: cada celda lleva `data-label` con el nombre de su columna, que se muestra como rótulo. La tarjeta muestra las mismas celdas que la tabla, en el mismo orden y sin perder ninguna.
- RN-UI-15.6 Se conservan, sin cambios, el paginador (`app-pager`, con "Anterior", "Siguiente" y "Página X de Y"), los filtros de cada pantalla, el contador de la bandeja (`inbox-total`) y los estados de carga, vacío y error con "Reintentar" con sus textos actuales; la tabla solo se muestra cuando hay resultados.
- RN-UI-15.7 Se conservan todos los `data-testid`, `data-state` y `data-status` actuales y los textos visibles. Los identificadores que hoy tienen las tarjetas quedan en la fila (`<tr>`) o en su celda: `equipment-card-*`, `equipment-availability-*`, `equipment-request-*`, `loan-card-*`, `loan-status-*`, `loan-dates-*`, `loan-end-date-*`, `loan-item-*`, `loan-reason-*`, `inbox-card-*`, `inbox-status-*`, `inbox-requester-*`, `inbox-dates-*`, `inbox-item-*`, `inbox-approve-*`, `inbox-reject-*` y los de confirmación, motivo, aviso y error de la bandeja. Los contenedores `search-results`, `my-requests-list` e `inbox-list` pasan a ser el `<tbody>` o la tabla, sin cambiar de id.
- RN-UI-15.8 Ni la tabla ni las tarjetas apiladas generan desplazamiento horizontal a 360, 768, 1024 y 1440 px; el texto largo (nombres, motivos, listas de equipos) se ajusta en varias líneas en lugar de ensancharse.
- RN-UI-15.9 Por debajo de 768 px todo control dentro de las filas ("Solicitar", "Aprobar", "Rechazar", confirmar y cancelar) mide al menos 44×44 px. Desde 768 px el encabezado de la tabla es visible y, si la tabla excede la altura de la pantalla, no se pierde al desplazar (mismo comportamiento que el inventario).
- RN-UI-15.10 No hay tarjetas dentro de tarjetas (RN-UI-02.5): en móvil la fila-tarjeta no contiene otra tarjeta, y los avisos dentro de la fila usan el componente de aviso de HU-UI-02.
- RN-UI-15.11 La clase `.table-stack` y la tabla se definen una sola vez en los estilos compartidos y se reutilizan las tres pantallas y el inventario, sin duplicar CSS por pantalla.

**Criterios de aceptación**
**Escenario 1: Catálogo en tabla desde 768 px**
- Given una búsqueda con equipos con unidades libres y una sesión de ESTUDIANTE
- When abro el catálogo a 1024 px
- Then veo una tabla con `<caption>` o `aria-label` y las columnas Equipo, Categoría, Disponibilidad y Acción, con "Solicitar" en cada equipo con unidades (RN-UI-15.1, RN-UI-15.2)

**Escenario 2: Catálogo sin acción para equipos no solicitables**
- Given un equipo "Agotado en estas fechas", uno "No disponible" y una sesión de ESTUDIANTE
- When los veo en la tabla del catálogo
- Then ambas filas muestran su etiqueta de disponibilidad y la celda de Acción queda sin "Solicitar" (RN-UI-15.2)

**Escenario 3: Catálogo para ENCARGADO**
- Given una sesión de ENCARGADO y un equipo con unidades libres
- When abro el catálogo a 1440 px
- Then la fila muestra la disponibilidad y no existe el botón "Solicitar" (RN-UI-15.2)

**Escenario 4: Mis solicitudes con fecha fin solo en entregados y vencidos**
- Given una solicitud ENTREGADO del 10/03/2026 al 12/03/2026 y otra APROBADO del 10/03/2026 al 12/03/2026
- When abro "Mis solicitudes" a 1024 px
- Then ambas filas muestran estado, fechas y equipos, y solo la ENTREGADO muestra "Fecha fin: 12/03/2026" destacada (RN-UI-15.3)

**Escenario 5: Mis solicitudes con motivo**
- Given una solicitud RECHAZADO con motivo "No recogido" y una APROBADO
- When las veo en la tabla
- Then el motivo "No recogido" aparece en la columna Motivo de la fila RECHAZADO y la celda Motivo de la APROBADO está vacía (RN-UI-15.3)

**Escenario 6: Bandeja con aprobación inline**
- Given una solicitud SOLICITADO en la bandeja y una sesión de ENCARGADO
- When pulso "Aprobar" en su fila a 1024 px
- Then la confirmación aparece dentro de la misma celda de Acciones, con los botones de confirmar y cancelar, y no se abre ningún modal (RN-UI-15.4)

**Escenario 7: Bandeja con rechazo y motivo obligatorio**
- Given la confirmación de rechazo abierta en una fila de la bandeja
- When confirmo sin escribir motivo
- Then veo el mensaje de motivo requerido actual dentro de la misma fila y la solicitud sigue en SOLICITADO (RN-UI-15.4)

**Escenario 8: Filas convertidas en tarjetas en móvil**
- Given una pantalla con resultados a 767 px
- When la reviso
- Then no se ve el encabezado de la tabla, cada fila es una tarjeta con la clase `.table-stack` y cada celda tiene su `data-label` visible como rótulo (RN-UI-15.5)

**Escenario 9: Mismo contenido en tabla y en tarjeta**
- Given la bandeja con una solicitud a 768 px y a 767 px
- When comparo las celdas visibles de la fila
- Then a 767 px aparecen las mismas cinco celdas (Solicitante, Fechas, Equipos, Estado, Acciones) con el mismo texto y en el mismo orden que a 768 px (RN-UI-15.5)

**Escenario 10: Paginación, filtros y estados conservados**
- Given más de una página de resultados en las tres pantallas
- When pulso "Siguiente", aplico un filtro, provoco un error de red y una búsqueda sin resultados
- Then el paginador muestra "Página X de Y", el filtro actualiza la tabla, el error muestra "Reintentar" y el vacío muestra su texto actual, sin tabla en estos dos últimos casos (RN-UI-15.6)

**Escenario 11: Identificadores de prueba conservados**
- Given las pruebas unitarias y E2E vigentes
- When se ejecutan sobre las tres pantallas en tabla
- Then pasan sin modificar ningún selector, y cada identificador `equipment-card-*`, `loan-card-*` e `inbox-card-*` existe en la fila o en una celda de ella (RN-UI-15.7)

**Escenario 12: Sin desplazamiento horizontal con texto largo**
- Given resultados con un nombre de equipo de 80 caracteres y un motivo de 200 caracteres
- When mido las tres pantallas a 360, 768, 1024 y 1440 px
- Then el ancho del documento no supera el del viewport y el texto largo se ajusta en varias líneas (RN-UI-15.8)

**Escenario 13: Controles táctiles en móvil**
- Given la bandeja a 360 px con una solicitud pendiente
- When recorro con Tab "Aprobar", "Rechazar" y los botones de confirmación
- Then cada control mide al menos 44×44 px y muestra foco visible (RN-UI-15.9)

**Escenario 14: Estructura semántica**
- Given una de las tres tablas a 1024 px
- When inspecciono su estructura
- Then tiene `<caption>` o `aria-label`, los encabezados de columna son `<th scope="col">` y la primera celda de cada fila es `<th scope="row">` (RN-UI-15.1)

Cumple además EC-1 a EC-4. Las evidencias Playwright de esta historia incluyen cada pantalla a 360 y 1024 px.

---

## Should

### HU-UI-08 · Acceso: inicio de sesión y registro
**Prioridad:** Should
**Historia:** Como ESTUDIANTE, ENCARGADO o ADMIN quiero un inicio de sesión simple, con la identidad de PrestaLab y errores claros, para entrar sin dudas; y, si aún no tengo cuenta, un registro igual de claro para crear la mía de ESTUDIANTE.

**Reglas de negocio**
- RN-UI-08.1 Las pantallas de acceso muestran el nombre y la descripción de PrestaLab, un solo formulario centrado y un enlace al otro flujo: "Crear cuenta" en el inicio de sesión e "Inicia sesión" en el registro.
- RN-UI-08.2 Los mensajes (credenciales inválidas, bloqueo, sesión expirada o desplazada, cuenta creada) no cambian de texto y no revelan si un correo existe.
- RN-UI-08.3 Cada mensaje de error se ubica junto al formulario, lleva icono (`aria-hidden="true"`) y texto, y el de credenciales o sesión tiene `role="alert"`.
- RN-UI-08.4 Los campos mantienen sus atributos de autocompletado y tipos actuales.
- RN-UI-08.5 Al enviar con errores de validación, cada campo con error muestra su mensaje y lleva `aria-invalid="true"`; el foco no se mueve automáticamente.

**Criterios de aceptación**
**Escenario 1: Inicio correcto**
- Given una cuenta válida
- When envío el formulario
- Then el botón muestra "Ingresando..." deshabilitado y luego llego al catálogo (RN-UI-08.1)

**Escenario 2: Credenciales incorrectas**
- Given un correo o contraseña incorrectos
- When envío el formulario
- Then veo "Credenciales inválidas" con icono y `role="alert"`, junto al formulario y sin indicar qué dato falla (RN-UI-08.2, RN-UI-08.3)

**Escenario 3: Campos vacíos**
- Given el formulario de inicio de sesión vacío
- When envío
- Then veo "Ingresa tu correo" e "Ingresa tu contraseña" junto a cada campo, ambos con `aria-invalid="true"` (RN-UI-08.5)

**Escenario 4: Enlace entre flujos**
- Given la pantalla de registro
- When la abro
- Then veo el nombre de PrestaLab, un solo formulario y el enlace "Inicia sesión" (RN-UI-08.1)

**Escenario 5: Autocompletado**
- Given el formulario de inicio de sesión
- When inspecciono los campos de correo y contraseña
- Then conservan sus tipos y atributos de autocompletado actuales (RN-UI-08.4)

**Escenario 6: Móvil**
- Given un viewport de 360 px
- When abro el inicio de sesión
- Then los campos y el botón miden al menos 44 px de alto (RN-UI-08.1)

Cumple además EC-1 a EC-4.

---

### HU-UI-09 · Inventario y formulario de equipo
**Prioridad:** Should
**Historia:** Como ENCARGADO o ADMIN quiero una tabla de inventario densa y legible, y un formulario de equipo ordenado, para revisar y mantener el catálogo rápidamente en el escritorio y en el móvil.

Esta historia trata la composición propia del inventario; paginador, avisos y estados vienen de HU-UI-02.

**Reglas de negocio**
- RN-UI-09.1 Desde 768 px el inventario es una tabla con las columnas actuales (Nombre, Código, Categoría, Unidades, Estado, Acciones), encabezado fijo al desplazar verticalmente y números alineados a la derecha.
- RN-UI-09.2 Por debajo de 768 px cada fila se convierte en tarjeta que muestra las mismas columnas con su nombre de campo.
- RN-UI-09.3 El estado del equipo usa la etiqueta de HU-UI-03; "Editar" y "Nuevo equipo" siguen el estilo de botones de HU-UI-02.
- RN-UI-09.4 El formulario agrupa los campos en dos columnas desde 768 px y en una por debajo; errores por campo y error general conservan su texto.
- RN-UI-09.5 Ante un conflicto de edición, el formulario se cierra, se muestra el aviso actual en `inventory-notice` con icono y texto, y la tabla se recarga; lo escrito no se conserva (como hoy).
- RN-UI-09.6 Solo ENCARGADO y ADMIN acceden; un ESTUDIANTE es redirigido a "Acceso denegado" como hoy.

**Criterios de aceptación**
**Escenario 1: Tabla en escritorio**
- Given 20 equipos y un viewport de 1440 px
- When abro el inventario
- Then veo la tabla con las seis columnas, el encabezado fijo al desplazar y los números alineados a la derecha (RN-UI-09.1)

**Escenario 2: Tarjetas en móvil**
- Given el mismo inventario a 360 px
- When lo reviso
- Then cada equipo es una tarjeta con sus campos rotulados y el botón "Editar" de al menos 44×44 px (RN-UI-09.2, RN-UI-09.3)

**Escenario 3: Edición con conflicto**
- Given que otro usuario modificó el equipo
- When guardo mis cambios
- Then el formulario se cierra, aparece el aviso en `inventory-notice` con icono y texto, y la tabla se recarga (RN-UI-09.5)

**Escenario 4: Formulario en dos columnas**
- Given el formulario de equipo abierto a 1024 px
- When lo reviso
- Then los campos aparecen en dos columnas, y a 360 px en una (RN-UI-09.4)

**Escenario 5: Permisos**
- Given que soy ESTUDIANTE
- When intento abrir `/inventory`
- Then soy redirigido a "Acceso denegado" como hoy (RN-UI-09.6)

Cumple además EC-1 a EC-4.

---

### HU-UI-10 · Indicador visual de unidades disponibles
**Prioridad:** Should
**Historia:** Como ESTUDIANTE quiero un indicador visual de cuántas unidades quedan de un equipo para decidir de un vistazo.

Depende de HU-UI-05 (tarjeta y texto "N unidades disponibles", que ya incluye) y de HU-UI-07 (en "Mis solicitudes" no se muestra este indicador; el tiempo restante pasó a HU-UI-14).

**Reglas de negocio**
- RN-UI-10.1 En cada tarjeta del catálogo con unidades libres se muestra un punto por unidad disponible hasta 5; si hay más de 5, se muestran 5 puntos y un "+". Solo usa el dato de unidades disponibles que la API ya entrega; no inventa totales.
- RN-UI-10.2 El indicador acompaña, sin reemplazar, al texto "N unidades disponibles" o "1 unidad disponible" de HU-UI-05; los puntos llevan `aria-hidden="true"`.
- RN-UI-10.3 El indicador no tiene animación en ningún caso.
- RN-UI-10.4 Un equipo "Agotado en estas fechas" o "No disponible" no muestra indicador.

**Criterios de aceptación**
**Escenario 1: Unidades disponibles**
- Given un equipo con 3 unidades libres
- When veo su tarjeta
- Then veo 3 puntos junto al texto "3 unidades disponibles" (RN-UI-10.1, RN-UI-10.2)

**Escenario 2: Más de cinco unidades**
- Given un equipo con 8 unidades libres
- When veo su tarjeta
- Then veo 5 puntos y un "+" junto al texto "8 unidades disponibles" (RN-UI-10.1)

**Escenario 3: Una unidad**
- Given un equipo con 1 unidad libre
- When veo su tarjeta
- Then veo 1 punto junto al texto "1 unidad disponible" (RN-UI-10.2)

**Escenario 4: Equipo agotado**
- Given un equipo sin unidades libres
- When veo su tarjeta
- Then no aparece ningún punto (RN-UI-10.4)

**Escenario 5: Sin animación**
- Given una búsqueda que actualiza los resultados
- When el indicador aparece o cambia
- Then no tiene transición ni animación (RN-UI-10.3)

---

### HU-UI-11 · Revisión final de accesibilidad
**Prioridad:** Should
**Historia:** Como ESTUDIANTE, ENCARGADO o ADMIN con discapacidad visual, motriz o que usa teclado quiero que todas las pantallas se hayan revisado en conjunto para pedir y gestionar préstamos en igualdad de condiciones.

Los criterios de contraste, foco, tabulación, etiquetas, área táctil y movimiento reducido se verifican en cada historia mediante la definición de hecho (EC-3 y EC-4). Esta historia es la pasada final después de HU-UI-04 a HU-UI-09, HU-UI-12 y HU-UI-15.

**Reglas de negocio**
- RN-UI-11.1 Se completa una lista de revisión manual por cada pantalla existente con: contraste, foco visible y no oculto, orden de tabulación, etiquetas de campos, objetivos táctiles, movimiento reducido y HTML semántico.
- RN-UI-11.2 Cada pantalla tiene un único `h1`, que es su título, y encabezados sin saltos de nivel; el nombre de la marca no es un encabezado y conserva `data-testid="app-title"`.
- RN-UI-11.3 Cada mensaje de carga, éxito o error aparece en un solo elemento con `role="status"` o `role="alert"`, sin duplicarse.
- RN-UI-11.4 No se añade la herramienta automática axe mientras el usuario no apruebe la dependencia; la revisión es manual con la lista de RN-UI-11.1.

**Criterios de aceptación**
**Escenario 1: Lista manual completa**
- Given la lista de revisión de RN-UI-11.1 para cada pantalla
- When se revisa la pantalla solo con teclado
- Then todos los puntos de la lista quedan marcados como cumplidos o con un defecto registrado (RN-UI-11.1)

**Escenario 2: Estructura de encabezados**
- Given una pantalla cualquiera
- When reviso su estructura de encabezados
- Then hay un único `h1` con el título de la pantalla y ningún salto de nivel (RN-UI-11.2)

**Escenario 3: Marca sin encabezado**
- Given una pantalla con sesión iniciada
- When inspecciono el elemento `app-title`
- Then no es un encabezado y sigue mostrando el nombre de la aplicación (RN-UI-11.2)

**Escenario 4: Anuncio de errores**
- Given un envío con error de validación
- When aparece el mensaje
- Then existe un único elemento con `role="alert"` que lo contiene (RN-UI-11.3)

**Escenario 5: Sin herramienta automática**
- Given el archivo de dependencias de desarrollo
- When se compara con el estado previo
- Then no contiene axe, salvo aprobación explícita del usuario (RN-UI-11.4)

---

## Could

### HU-UI-12 · Páginas de acceso denegado y no encontrada
**Prioridad:** Could
**Historia:** Como ESTUDIANTE, ENCARGADO o ADMIN quiero que las páginas de error de navegación tengan el mismo diseño y una salida clara para volver a mi pantalla de trabajo.

**Reglas de negocio**
- RN-UI-12.1 "Página no encontrada" muestra el título "Página no encontrada", la explicación "La dirección que buscas no existe." y el enlace "Ir al catálogo".
- RN-UI-12.2 "Acceso denegado" muestra el título "Acceso denegado", el mensaje actual "Acceso denegado" (`role="alert"`), la explicación nueva "No tienes permiso para ver esta página." y el enlace "Ir al catálogo".
- RN-UI-12.3 Ambas páginas usan el diseño base de HU-UI-02 y conservan rutas y `data-testid`; el enlace "Ir al catálogo" no cambia de texto ni destino.

**Criterios de aceptación**
**Escenario 1: Ruta inexistente**
- Given una ruta que no existe
- When la abro
- Then veo "Página no encontrada", "La dirección que buscas no existe." y el enlace "Ir al catálogo" (RN-UI-12.1)

**Escenario 2: Acceso denegado**
- Given que soy ESTUDIANTE
- When intento abrir `/inventory`
- Then veo "Acceso denegado", "No tienes permiso para ver esta página." y el enlace "Ir al catálogo" (RN-UI-12.2)

**Escenario 3: Móvil**
- Given un viewport de 360 px
- When abro cualquiera de las dos
- Then el texto se ve completo y el enlace "Ir al catálogo" mide al menos 44×44 px (RN-UI-12.3)

Cumple además EC-1 a EC-4.

---

## Won't (esta entrega)

### HU-UI-13 · Imagen del equipo con imagen de respaldo
**Prioridad:** Won't
**Historia:** Como ESTUDIANTE quiero ver una foto del equipo, o una imagen de respaldo si no la tiene, para reconocer el equipo en el catálogo.

**Reglas de negocio**
- RN-UI-13.1 La tarjeta del catálogo reserva un espacio de imagen con proporción fija para no desplazar el contenido.
- RN-UI-13.2 Si el equipo no tiene imagen o esta falla, se muestra una imagen de respaldo ilustrativa neutra (no datos ficticios).
- RN-UI-13.3 Toda imagen informativa tiene texto alternativo.

**Criterios de aceptación**
**Escenario 1: Equipo con imagen**
- Given un equipo con imagen
- When veo la tarjeta
- Then se muestra con su texto alternativo y sin desplazamiento de diseño (RN-UI-13.1, RN-UI-13.3)

**Escenario 2: Equipo sin imagen**
- Given un equipo sin imagen
- When veo la tarjeta
- Then veo la imagen de respaldo (RN-UI-13.2)

**Escenario 3: Imagen rota**
- Given una imagen cuya dirección falla
- When se carga la tarjeta
- Then se sustituye por la imagen de respaldo (RN-UI-13.2)

---

### HU-UI-14 · Días restantes y de retraso en "Mis solicitudes"
**Prioridad:** Won't
**Historia:** Como ESTUDIANTE quiero ver cuántos días me quedan para devolver un préstamo, o cuántos llevo de retraso, para planificar mi devolución.

Queda fuera de esta entrega porque requiere que la API exponga la fecha fin efectiva (hoy el resumen solo trae la fecha fin pactada). Depende de HU-UI-07.

**Reglas de negocio**
- RN-UI-14.1 Aplica a las solicitudes ENTREGADO y VENCIDO; el cálculo es solo de presentación, con la fecha de la institución y la fecha fin efectiva.
- RN-UI-14.2 N es el número entero de días calendario entre hoy y la fecha fin efectiva: "Faltan N días" (N mayor que 1), "Falta 1 día", "Vence hoy" (N = 0) y "N días de retraso" (hoy posterior a la fecha fin efectiva).
- RN-UI-14.3 El texto no depende del color.

**Criterios de aceptación**
**Escenario 1: Tiempo restante**
- Given un préstamo ENTREGADO cuya fecha fin efectiva es dentro de 2 días
- When lo veo en "Mis solicitudes"
- Then muestra "Faltan 2 días" (RN-UI-14.2)

**Escenario 2: Vence hoy**
- Given un préstamo ENTREGADO cuya fecha fin efectiva es hoy
- When lo veo en la lista
- Then muestra "Vence hoy" (RN-UI-14.2)

**Escenario 3: Préstamo vencido**
- Given un préstamo VENCIDO con fecha fin efectiva de hace 3 días
- When lo veo en la lista
- Then muestra "3 días de retraso" con la etiqueta "Vencido" (RN-UI-14.2, RN-UI-14.3)

---

## Decisiones tomadas

1. **Imagen del equipo (HU-UI-13):** se pospone a otra entrega (Won't). No se añaden iconos por categoría en esta entrega.
2. **Indicador de disponibilidad (HU-UI-10):** un punto por unidad hasta 5; con más de 5, 5 puntos y "+"; siempre acompañado del texto "N unidades disponibles" o "1 unidad disponible" y sin animación. No hay barra proporcional porque la API no entrega el total.

## Preguntas abiertas

1. **Axe en Playwright (HU-UI-11):** requiere una dependencia de desarrollo nueva. Queda fuera salvo aprobación del usuario; mientras tanto, revisión manual con lista.
2. **Modo oscuro:** no está en el brief; se asume que queda fuera.
3. **Fuente tipográfica:** se asume la pila del sistema, sin fuentes externas. ¿Se aprueba?
4. **Fecha fin efectiva (HU-UI-14):** ¿se amplía el resumen de préstamo de la API para exponerla? Hasta entonces la historia sigue en Won't.
5. **Texto de lista vacía (HU-UI-07):** el texto actual de "Mis solicitudes" difiere del de SH-01 ("No tienes préstamos con ese filtro"). ¿Se unifica en una entrega futura?

## Sugerencias: pantallas del brief que no existen hoy

No se cubren en estas historias. Cada una requeriría primero una historia funcional propia (y, en su caso, cambios de API):

- Inicio o panel del estudiante (hoy la ruta raíz redirige al catálogo).
- Detalle de equipo y detalle de préstamo (el dominio ya define que un préstamo ajeno responde 404 a un ESTUDIANTE).
- Bandeja de aprobación de solicitudes y registro de entregas y devoluciones del ENCARGADO (hoy son marcadores "Próximamente").
- Administración de cuentas y sesiones del ADMIN, panel de métricas y exportación a CSV.
- Filtros y ordenamiento en el inventario (antes RN-UI-09.6), y modal de confirmación para acciones destructivas como la baja de equipos (HU-02b aún no tiene pantalla).
- Notificaciones o alertas de vencimiento (SH-06).

## Registro de revisión

| Ronda | Hallazgos atendidos | Estado |
|---|---|---|
| 1 (us-reviewer, CAMBIOS REQUERIDOS) | B1 a B13 y M1 a M21 aplicados según la lista recibida. | Pendiente de nueva revisión por us-reviewer |
| Alta de HU-UI-15 (petición del usuario) | Nueva historia Must de resultados en tablas; índice, orden, total (65 pts), dependencias y notas de HU-UI-05 y HU-UI-07 actualizados. | Pendiente de revisión por us-reviewer |
