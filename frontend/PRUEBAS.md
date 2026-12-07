# Pruebas del frontend

## Inventario y auditoría

La aplicación ofrece registro, sesión, catálogo con búsqueda, categorías y vistas,
ejemplares, préstamos, renovaciones, devoluciones, reservas y gestión de libros y
ejemplares para personal. La ordenación del catálogo se solicita por título de
forma fija: actualmente no hay selector de ordenación. La ficha de ejemplares es
la vista de detalle disponible. El hook propio `useAuth` expone el contexto de
sesión; los demás efectos y estados viven en los componentes.

Antes de estos cambios había 128 pruebas Node, sin script npm. Todas simulan
`fetch` y comprueban lógica de servicios, no un backend real:

| Archivo en `tests/` | Cobertura principal |
| --- | --- |
| `auth.test.js` | Registro, validación, duplicado y red. |
| `session.test.js` | Sesión, login, logout, cookies y CSRF. |
| `books.test.js` | Consulta de catálogo, filtros, paginación, errores y cancelación. |
| `catalogAdmin.test.js` | Gestión de libros, validación y roles. |
| `ejemplares.test.js` | Gestión de ejemplares, estados y errores. |
| `loans.test.js` | Peticiones de préstamo, permisos y errores. |
| `myLoans.test.js` | Listado, historial y errores. |
| `renewLoan.test.js` | Renovaciones, CSRF, errores y respuestas inválidas. |
| `returnLoan.test.js` | Devolución, CSRF y resultado incierto. |
| `waitlist.test.js` | Alta, consulta y cancelación de reservas. |
| `supervision.test.js` | Cliente de supervisión US13: filtros, paginación, contrato, permisos de interfaz, errores y cancelación. |
| `serviciosControlados.test.js` | Infraestructura E2E: transmisión TCP, corte/recuperación y autorización del control de fallos. |

Los módulos `catalog.browser.mjs`, `ejemplares.browser.mjs`,
`renewLoan.browser.mjs` y `waitlist.browser.mjs` son pruebas de interfaz en
Playwright con respuestas HTTP simuladas; ahora se ejecutan con `test:browser`.
`renewLoan.postgres.mjs` es un recorrido real anterior de renovación, pensado
para un entorno PostgreSQL preparado manualmente. No se ejecuta automáticamente
ni se confunde con las pruebas simuladas o con la nueva suite aislada.

Se conserva Node Test Runner para servicios. Vitest + Testing Library cubre
componentes React y el contexto de autenticación con jsdom y servicios simulados.
Playwright cubre tanto los escenarios simulados existentes como, por separado,
los recorridos reales. No se incorporó Jest, que duplicaría herramientas.

## Ejecución

Requisitos: Node.js compatible con las versiones del `package-lock.json`, Java
21, Maven, Docker en ejecución y acceso a la imagen `postgres:17.11`. Desde
`frontend`:

```powershell
npm ci
npx playwright install chromium
npm run test:unit
npm run test:components
npm run test:browser
npm run test:e2e
```

`test:browser` utiliza el puerto local 5179 y falla si está ocupado. Sus cuatro
escenarios interceptan la API y no son E2E. `test:e2e` crea un contenedor Docker
PostgreSQL nuevo con nombre, etiqueta y puerto aleatorios, sin volúmenes de
Compose; arranca Spring Boot y Vite en puertos locales, aplica Flyway y crea
datos reproducibles. Los tests usan Chromium, API y sesión reales sin interceptar
respuestas. El contenedor se elimina al finalizar; las imágenes quedan en caché.
El usuario administrador se crea mediante registro y se promueve solo dentro del
contenedor identificado y etiquetado por el ejecutor. No usa `biblioteca_db`.

Las trazas y capturas de fallos están bajo `test-results/e2e` o
`test-results/browser`. Cada ejecución de un grupo sustituye los resultados
anteriores de ese grupo. En Windows, Maven debe estar disponible en `PATH`.

## Límites conocidos

La interfaz deshabilita la tercera renovación y oculta el botón de préstamo
sin ejemplares; no expone una acción con la que provocar esos rechazos desde
la interfaz. La suite comprueba esos controles y las pruebas de servicios y
backend cubren respuestas de rechazo. No hay selector de orden para probarlo.
Las pruebas de componentes cubren una selección priorizada, no todas las
páginas ni todos los estados de red. Las pruebas E2E no demuestran concurrencia,
rendimiento ni ausencia de errores en otros navegadores.

## Panel React de supervisión (US13, #139)

`tests/supervision.test.js` usa Node y simula `fetch`. Las pruebas de
`tests/components/SupervisionPrestamosPage.test.jsx` usan Vitest y Testing
Library, con el servicio de supervisión simulado y las rutas, navegación y
componentes de autenticación reales del frontend. Comprueban:

- Acceso de LIBRARIAN y ADMIN; ausencia de enlace y de consultas para STUDENT.
- Espera de sesión y redirección al login cuando no hay usuario.
- Carga, datos y fechas, vencidos identificados y devoluciones históricas.
- Filtros enviados al servidor, paginación, ordenación y reinicio de página.
- Errores con reintento, listas vacías y cancelación de respuestas obsoletas.
- Recuperación cuando desaparece la última página.

Se ejecutan con `npm run test:unit` y `npm run test:components`.
El contrato está en [README.md](README.md#supervisión-de-préstamos-us13-139).
Estos casos verifican el frontend. La API se incorpora en `prestamos-service`
en #138 con sus propias pruebas. La validación con servicios reales y E2E de
#140 se recoge en el apartado siguiente.

Validación local del 7 de diciembre de 2026: 158 pruebas Node y 26 pruebas
Vitest superadas; lint y compilación de producción correctos. Revisión visual
del panel compilado en Chrome headless, con sesión y API simuladas, a 320,
768 y 1280 px: sin desbordamiento horizontal del documento ni errores de
JavaScript. Esta revisión responsive no valida el backend ni constituye una
prueba E2E con los servicios reales.

## Integración real de supervisión (US13, #140)

`e2e/specs/supervision.spec.js` incorpora siete escenarios con React, Gateway,
Préstamos, Usuarios, Catálogo y PostgreSQL 17.11 reales. Comprueba los dos
roles de personal, los tres filtros, datos y fechas, paginación, historial,
rechazo de estudiantes y diseño responsive. Dos escenarios cortan y recuperan
los enlaces TCP locales hacia Usuarios y Catálogo: el Gateway observa el fallo
real y el panel mantiene las filas con los datos descriptivos no disponibles.
No se interceptan ni sustituyen respuestas HTTP de la aplicación.

El ejecutor crea un contenedor sin volúmenes de Compose, puertos propios y
secretos aleatorios. Las fixtures verifican la etiqueta del contenedor antes
de escribir datos. Los enlaces se recuperan tras cada caso; el ejecutor para
sus procesos y elimina su contenedor al terminar. Los nuevos helpers están
en `e2e/helpers/` y no forman parte del código de la aplicación.

Desde `frontend`, `npm run test:e2e` ejecuta la suite completa;
`npm run test:e2e -- supervision.spec.js` ejecuta solo los siete casos nuevos.
Docker debe estar en ejecución y Chromium instalado para Playwright.

Validación local del 7 de diciembre de 2026:

| Comprobación | Resultado |
|---|---|
| Node: servicios e infraestructura | 161 pruebas superadas, incluidas 3 nuevas del control E2E |
| Vitest: componentes | 26 pruebas superadas |
| Playwright E2E | 12 casos superados: 5 existentes y 7 nuevos de supervisión |
| Lint y compilación | Correctos |
| Responsive con datos reales | 320, 768 y 1280 px, sin desbordamiento horizontal |
| Limpieza | Contenedor temporal eliminado y puertos de los procesos propios liberados |

Informe HTML en `playwright-report/e2e/index.html`; capturas de móvil y
escritorio adjuntas al informe y en `test-results/e2e/`. Ambas carpetas están
excluidas de Git y el workflow existente las publica como artefactos.
Preparación, matriz, evidencias y límites en
[validacion-supervision-prestamos.md](../docs/validacion-supervision-prestamos.md).

## Sincronización corregida al editar libros

En una repetición, el selector parcial de «Autor» coincidió con el buscador
«Buscar por título o autor» antes de completar la navegación al formulario.
La prueba espera ahora la URL y el encabezado de edición y usa una etiqueta
que empieza por «Autor»; comprueba el valor, el JSON enviado y el catálogo. Tampoco empieza a
rellenar el alta antes de confirmar la navegación. No se modificó producción.
