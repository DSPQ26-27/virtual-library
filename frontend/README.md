# Frontend de Biblioteca Virtual

React + Vite + Tailwind CSS 4. El catálogo US04 consume la API paginada de Spring Boot.

## Organización del código (#108) y cliente HTTP (#109)

```
src/
  main.jsx, index.css
  app/                 rutas (App.jsx) y marco de la aplicación (Layouts.jsx)
  shared/              lo común a todas las funcionalidades
    servicios/http.js  cliente HTTP único
    servicios/usePeticion.js estado de carga (datos, error, cargando, recargar)
    ui/                Button, formularios, Aviso, cabecera de página
    lib/               utilidades (cn, fechas)
  features/
    usuarios/          servicios (sesión, registro), sesion (AuthProvider, roles), components (login, registro, RutaProtegida)
    catalogo/          servicios (libros, gestión, ejemplares), hooks, lib (validación, portadas), components
    prestamos/         servicios (préstamos, lista de espera), hooks, components
    importacion/       vacía: aún no hay pantallas de importación
```

En cada funcionalidad, `servicios/` es el acceso a datos (no se llama `api/` para no confundirse con la ruta /api del Gateway), `hooks/` y `lib/` la lógica y
`components/` la presentación.

Ninguna pantalla llama a `fetch`: todos los servicios usan `src/shared/servicios/http.js`, que

- apunta a una única URL base, `VITE_API_URL` (por defecto `/api`, que Vite en
  desarrollo y Nginx en Docker reenvían al Gateway);
- envía la cookie de sesión y añade el token CSRF en POST, PUT y DELETE;
- aplica un timeout de 10 s y permite cancelar con `AbortSignal`;
- lanza siempre un `ApiError` (cada funcionalidad tiene su subclase: `CatalogError`,
  `LoanError`...) con `status`, `code`, `fieldErrors` y un mensaje uniforme: 401 sesión
  caducada, 403 sin permiso, 429 demasiadas peticiones, 5xx error del servidor, sin
  conexión, o el texto que envía el backend en los errores de negocio;
- ante un 401 avisa a `AuthProvider` (`alCaducarSesion`), que cierra la sesión, y las
  rutas protegidas llevan al login. Las pantallas no tienen que tratar el 401.

## Diseño (B2 · Portada tipográfica, #107)

Tema oscuro de "estantería": Manrope para la interfaz, Libre Caslon Display para los
títulos y un único acento coral. Las fuentes se sirven desde el propio bundle
(@fontsource), sin depender de Google Fonts.

- `src/index.css`: tokens del tema (`@theme`, nombres de shadcn/ui: background,
  card, muted, primary, destructive…).
- `src/shared/ui/`: componentes base al estilo shadcn/ui (Button y
  `buttonVariants`, Label, Input, Textarea, Select nativo, Aviso). Sin Radix:
  solo `class-variance-authority`, `clsx` y `tailwind-merge` (`src/shared/lib/utils.js`).
- `src/features/catalogo/components/PortadaGenerada.jsx`: portada de cada libro generada con CSS.
  El color y el dibujo dependen de la categoría (las 15 del catálogo importado,
  `src/features/catalogo/lib/portadas.js`); el título va en serif y la posición del dibujo cambia
  con el título. Si el libro trae `portadaUrl`, la foto se pone encima (si no
  carga, se queda la generada). Es decorativa (`aria-hidden`).
- `src/app/Layouts.jsx`: cabecera con navegación y pantallas de acceso con muro de
  portadas; `src/shared/ui/pagina.jsx`: cabecera de página y panel de mensajes.
- `src/shared/lib/fechas.js`: días que faltan o de retraso de cada préstamo.

Pantallas: login y registro, catálogo (rejilla de portadas), ficha del libro
(`/libros/:id`, con «En la misma balda»: otros libros de la misma categoría con
`GET /api/libros?categoria=`), mis préstamos (contador de días, cupo y aviso de
préstamo vencido), mis reservas, mi biblioteca y gestión (añadir/editar libro con
vista previa de la portada y ejemplares).

`GET /api/libros` devuelve `categoria` y `portadaUrl` de cada libro (campos
añadidos en catalogo-service para este diseño), así que la rejilla dibuja cada
portada con el color de su categoría o con su foto. Los libros sin categoría
("Sin clasificar") tienen portada neutra.

## Uso del catálogo

- Escribe título, autor o ISBN y pulsa Buscar o Enter. Escribir no hace peticiones.
- Categoría y vista se aplican inmediatamente y conservan la búsqueda confirmada.
- TODOS muestra registros bibliográficos, aunque no existan copias.
- BIBLIOTECA exige algún ejemplar activo, aunque esté prestado.
- DISPONIBLES exige algún ejemplar activo en estado DISPONIBLE.
- Cambiar filtros vuelve a la primera página. Limpiar filtros restaura TODOS.
- Anterior/Siguiente solicitan páginas de 20 libros al servidor, ordenadas por
  título e id. Actualizar/Reintentar conserva los filtros y la página.
- Un fallo de categorías no bloquea las demás búsquedas.

Endpoints autenticados: GET /api/libros y GET /api/libros/categorias.
Contrato, ejemplos, mediciones y límites: ../docs/contrato-catalogo.md.

## Gestión del catálogo (#52)

Solo para bibliotecarios y administradores (roles LIBRARIAN y ADMIN). Para los
estudiantes el catálogo no cambia. Usa la API de la Issue #51; contrato en
../docs/contrato-gestion-catalogo.md.

- Menú y cabecera del catálogo: enlace "Añadir libro" → /admin/libros/nuevo.
- Cada tarjeta del catálogo: "Editar" → /admin/libros/:id/editar y "Retirar".
- Retirar pide confirmación dentro de la tarjeta. Es una retirada lógica: el libro
  desaparece del catálogo, pero se conserva en la base de datos con sus ejemplares.
- El formulario valida en el navegador con las mismas reglas y mensajes que el
  backend y muestra los errores del servidor (400, 409 ISBN duplicado) junto a
  cada campo. Ante 401 expira la sesión.

Archivos:

- src/features/catalogo/servicios/catalogAdmin.js: getBook, createBook, updateBook y
  retireBook; errores como CatalogAdminError (el CSRF lo pone el cliente HTTP).
- src/features/catalogo/lib/bookValidation.js: validación y conversión formulario ↔ API.
- src/features/usuarios/sesion/roles.js: canManageCatalog(user).
- src/features/usuarios/components/RutaProtegida.jsx con rol="personal": si no, "No tienes permiso".
- src/features/catalogo/components/BookForm.jsx: formulario de crear y editar.

Ocultar los botones no es la seguridad: el backend responde 403 a los
estudiantes y exige el token CSRF (SecurityConfig).

Para probarlo, un usuario registrado (rol ESTUDIANTE) se convierte en bibliotecario con:

```powershell
docker exec biblioteca-postgres psql -U biblioteca_user -d biblioteca_db -c "UPDATE usuarios SET rol = 'BIBLIOTECARIO' WHERE email = 'correo@example.com';"
```

Después hay que cerrar sesión y volver a entrar para que la sesión tenga el rol nuevo.

Validación del 16/11/2026: 69 tests Node (19 nuevos en tests/catalogAdmin.test.js),
lint sin avisos y build correctos. Prueba manual con backend y PostgreSQL reales:
validación en el navegador, ISBN duplicado (409), alta (201), aparición en el
catálogo, edición (200), retirada con confirmación (204), libro conservado en la
base de datos con retirado = true y, como estudiante, sin botones de gestión y
"No tienes permiso" en /admin/libros/nuevo.

## Gestión de ejemplares (US06)

Cada libro del catálogo abre su ficha (`/libros/:id`), que muestra los ejemplares
activos. Para bibliotecarios y administradores, **Ejemplares** (en la tarjeta) y
**Gestionar ejemplares** (en la ficha) abren `/libros/:id/ejemplares`, que
cualquier usuario con sesión puede consultar. Ahí se ven el identificador, código y estado de cada
ejemplar, el total registrado (incluidos los retirados) y los disponibles.

Los bibliotecarios y administradores pueden registrar y editar con un único
formulario, y retirar después de confirmar. La retirada conserva el registro.
La API rechaza retirar ejemplares prestados o con préstamos activos, y marcar
como disponible un ejemplar con un préstamo activo. La pantalla muestra el
motivo y conserva los datos. Los préstamos activos no cuentan como disponibles.
La API exige esos roles y token CSRF para las escrituras. Tras cada cambio se
actualizan la lista y los contadores.

Implementación, reglas y endpoints: [gestión de ejemplares](../docs/gestion-ejemplares.md).
Pruebas completas con React, Spring y PostgreSQL:
[validación de ejemplares](../docs/validacion-gestion-ejemplares.md).

## Préstamos (#59)

Solo para estudiantes (rol STUDENT). Usa POST /api/prestamos de la Issue #58.

- Cada tarjeta de un libro disponible muestra "Pedir préstamo". Bibliotecarios y
  administradores no ven este botón (el backend también les responde 403).
- Pide confirmación antes de enviar. Mientras se envía, los botones se desactivan
  para no crear solicitudes duplicadas.
- El backend elige automáticamente un ejemplar libre. Al confirmarse se muestra el
  ejemplar y la fecha de devolución (30 días) y se recarga el catálogo para
  actualizar la disponibilidad.
- Los rechazos muestran el mensaje del backend: límite de 5 préstamos, préstamos
  vencidos sin devolver o sin ejemplares disponibles (en este caso también se
  recarga el catálogo). Ante 401 expira la sesión.

Archivos:

- src/features/prestamos/servicios/loans.js: requestLoan, LoanError (con status y code) y formatDueDate.
- src/features/prestamos/components/LoanButton.jsx: botón, confirmación y envío.
- src/features/catalogo/components/CatalogPage.jsx: muestra el botón y el resultado.
- src/features/usuarios/sesion/roles.js: isStudent.
- tests/loans.test.js: 9 pruebas del servicio, de los roles y del formato de fecha.

Probado a mano con PostgreSQL: un estudiante pide «Don Quijote de la Mancha»,
recibe EJ-0001 con vencimiento a 30 días y el libro pasa a "Sin ejemplares
disponibles"; un bibliotecario no ve el botón.

## Renovación de préstamos (US09)

En «Mis préstamos», cada préstamo activo muestra el vencimiento, las
renovaciones utilizadas y las restantes. «Renovar préstamo» pide confirmación
y llama a `POST /api/prestamos/{id}/renovacion` con sesión y CSRF. Admite dos
renovaciones; al agotarlas se desactiva el botón con un mensaje.

La renovación y la devolución reutilizan el mismo servicio HTTP. Durante el
envío se bloquean las acciones para evitar duplicados. Después se recarga el
listado, también ante un resultado incierto, y se muestran los motivos de
rechazo del backend. Si la recarga falla, es necesario reintentar antes de
volver a operar. Se mantienen las tarjetas y los estilos responsive existentes.

Pruebas del servicio en `tests/renewLoan.test.js` y del flujo de navegador en
`tests/renewLoan.browser.mjs` (recibe una Page de Playwright del entorno, como
los escenarios de catálogo y ejemplares). La validación detallada figura en
[renovacion-prestamos.md](../docs/renovacion-prestamos.md).

El recorrido con React, Spring Boot y PostgreSQL reales se ejecuta con
`tests/renewLoan.postgres.mjs`, sin respuestas HTTP simuladas. Requiere un
entorno temporal y Playwright disponible; preparación y resultados en
[validacion-renovaciones.md](../docs/validacion-renovaciones.md).

## Supervisión de préstamos (US13, #139)

La ruta `/admin/prestamos` y el enlace **Supervisión de préstamos** se reservan a
LIBRARIAN y ADMIN mediante `RutaProtegida` y los roles de la sesión. La pantalla
muestra estudiante, libro, ejemplar y fechas; permite consultar todos los estados,
activos, vencidos o el historial de devoluciones. Los vencidos llevan etiqueta,
icono y color de aviso. Las tarjetas se adaptan al ancho de pantalla.

Se mantienen las capas de `features/prestamos/`: `servicios/supervision.js` usa
el cliente HTTP común, `hooks/useSupervisionPrestamos.js` gestiona filtros y
paginación, y `components/SupervisionPrestamosPage.jsx` presenta los datos.
Los filtros y el orden vuelven a la primera página; actualizar conserva la
consulta. Las peticiones anteriores se cancelan y sus respuestas se descartan.
Se diferencian carga, error con reintento y lista vacía. Un 401 sigue el mecanismo
común de caducidad de sesión.

### Contrato de la API de #138

El frontend envía `GET /api/prestamos` al Gateway con `page` (desde 0), `size`
(20 en el panel) y `sort`. `estado` se omite para consultar todos; sus valores
son `ACTIVO`, `VENCIDO` y `DEVUELTO`. La ordenación es `fechaPrestamo,desc`
o `fechaPrestamo,asc`; en el historial cambia a `fechaDevolucion,desc` o
`fechaDevolucion,asc`.

Ejemplo: `GET /api/prestamos?estado=VENCIDO&page=0&size=20&sort=fechaPrestamo,desc`.
La respuesta 200 sigue el formato paginado del catálogo:

```json
{
  "content": [{
    "id": 12,
    "usuarioId": 5,
    "estudianteNombre": "Ana García",
    "estudianteEmail": "ana@example.com",
    "libroId": 1,
    "titulo": "Don Quijote de la Mancha",
    "ejemplarId": 3,
    "ejemplarCodigo": "EJ-0003",
    "fechaPrestamo": "2026-11-01T10:00:00",
    "fechaVencimiento": "2026-12-01T10:00:00",
    "fechaDevolucion": null,
    "estado": "VENCIDO"
  }],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

`VENCIDO` representa un préstamo pendiente de devolución cuyo vencimiento se ha
alcanzado: lo calcula el servidor y no requiere añadir ese estado a la persistencia.
El filtro `ACTIVO` excluye los vencidos. Un préstamo devuelto siempre se presenta
como `DEVUELTO`, con `fechaDevolucion`; en los demás casos esa fecha es null.
Sin resultados se devuelve `content: []`, `totalElements: 0` y `totalPages: 0`.

Los nombres, correos y títulos pueden ser null si no están disponibles; los
identificadores siguen siendo obligatorios. Se muestra «Nombre no disponible»
o «Título no disponible» conservando el préstamo. Los filtros y totales se
calculan en el servidor antes de paginar; el frontend no filtra una página de
resultados como si fuera el conjunto completo.

La API está implementada en `prestamos-service` (#138), con autorización para
LIBRARIAN y ADMIN. La ruta existente del Gateway expone la consulta. Usuarios
proporciona nombres y correos mediante una API interna protegida; Catálogo
proporciona los títulos por su API interna existente. Si faltan datos remotos,
la respuesta conserva las filas y añade `datosIncompletos: true`. Los préstamos
cancelados quedan fuera de estas tres vistas: no son préstamos vigentes ni
devoluciones. Los detalles están en [contrato-prestamos.md](../docs/contrato-prestamos.md#supervisión-de-préstamos-us13-138).
Las pruebas del panel de #139 simulan las respuestas de la API. La validación
de #140 añade siete escenarios E2E con PostgreSQL y servicios reales: roles,
filtros, historial, paginación, recuperación tras fallos de comunicación y
responsive. Se ejecutan con `npm run test:e2e` o, para este panel,
`npm run test:e2e -- supervision.spec.js`. Preparación y resultados en
[validacion-supervision-prestamos.md](../docs/validacion-supervision-prestamos.md).

## Desarrollo y pruebas

Desde frontend, usando las dependencias existentes:

```powershell
npm.cmd run dev
node --test tests/*.test.js
npm.cmd run lint
npm.cmd run build
```

En otros sistemas puede usarse npm en lugar de npm.cmd. Vite redirige /api al
backend en localhost:8080; para el uso real debe existir una sesión autenticada.
Los tests Node simulan fetch y no requieren Spring ni PostgreSQL.

### Escenario automatizado de navegador

El archivo tests/catalog.browser.mjs exporta una función que recibe una Page
compatible con Playwright. Utilizar una página/contexto dedicado en el entorno
que ya disponga de Playwright; no se ha añadido esta dependencia al proyecto.

Arrancar Vite en un terminal:

```powershell
npm.cmd run dev -- --host 127.0.0.1 --port 5174 --strictPort
```

Desde ese entorno de automatización, con page disponible:

```javascript
import validateCatalog from './tests/catalog.browser.mjs';
const resultado = await validateCatalog(page, 'http://127.0.0.1:5174');
console.log(resultado);
```

El escenario intercepta /api, simula la sesión y las respuestas paginadas y no
usa la base de datos. Falla mediante excepciones si una comprobación no se
cumple. Retira las rutas y termina en about:blank. No se ejecuta con node --test;
requiere el navegador y la Page proporcionados por el entorno externo.

Cubre filtros combinados, borrador sin aplicar, Enter/Buscar, limpieza, páginas,
reintentos, fallo independiente de categorías, carga, respuesta obsoleta,
401/403, foco con teclado y anchos 1280/768/320 px.

## Backend

Desde backend:

```powershell
mvn test
```

En Windows puede usarse mvnw.cmd test; en Unix, ./mvnw test. Las clases de prueba
usan @ActiveProfiles("test") y application-test.properties: H2 en memoria,
independiente de PostgreSQL. Flyway prepara ese esquema temporal de pruebas.
No ejecutar spring-boot:run para probar migraciones sobre la base local.

## Estado de validación y pendientes

El 16/11/2026 pasan 50 tests Node y 58 tests Maven; build y lint correctos.
El escenario de navegador pasó con HTTP simulado. Se midieron SELECT en la
PostgreSQL de pruebas autorizada con 100.980 libros, sin modificar datos.
Esto no acredita el recorrido completo con una sesión real de Spring.

Antes de cerrar US04: revisar el flujo autenticado con backend real, lector de
pantalla, zoom nativo al 200 %, objetivos de latencia y carga concurrente.
El catálogo devuelve disponibilidad, no una garantía de préstamo posterior.

### Intento de integración real #49

El 16/11/2026 se arrancó una instancia de validación contra PostgreSQL real con
100.980 libros: Spring en 8081 (Flyway desactivado, esquema en validate,
conexiones Hikari de lectura) y Vite 5174 con proxy temporal, sin cambiar archivos
de configuración. Sin mocks, se verificó health 200, catálogo/categorías 401 sin
sesión y login 403 sin CSRF. Este 403 no prueba la denegación de catálogo por rol.

El usuario confirmó login manual, pero la automatización no pudo acceder a su
Chrome: la herramienta rechazó el acceso y el host de pestañas no estaba
disponible. No se copiaron credenciales o cookies. Las búsquedas autenticadas y
las siete series de tiempos HTTP están pendientes; no se sustituyen por tests
simulados ni por los tiempos SQL anteriores. Matriz completa y procedimiento de
medición pendiente en ../docs/contrato-catalogo.md. #49 no se considera completada.
