# Validación del panel de supervisión — US13, #140

## Alcance

Validación del panel React de #139 y de la API de #138 mediante el recorrido
React → Gateway → Préstamos → Usuarios/Catálogo, con PostgreSQL 17.11.
Los datos personales, títulos y respuestas de préstamos proceden de los
servicios reales. Los escenarios E2E no interceptan ni sustituyen respuestas
HTTP de la aplicación.

## Entorno aislado

`frontend/e2e/run-isolated.mjs` crea un contenedor PostgreSQL temporal con
nombre y etiqueta `biblioteca-e2e-*`, sin volúmenes persistentes de Compose.
Utiliza los esquemas, roles y migraciones reales de los cuatro servicios,
secretos de prueba generados por ejecución y puertos locales independientes.
Arranca Usuarios, Préstamos, Catálogo, Importación, Gateway y Vite.

La preparación de supervisión registra las cuentas mediante la API pública.
Los roles de dos cuentas de prueba se cambian solo en el contenedor temporal,
antes del login: LIBRARIAN y ADMIN. Se crean seis estudiantes y 24 préstamos
reproducibles: 21 activos, uno vencido y dos devueltos. Cada estudiante tiene
menos de cinco préstamos pendientes. Los títulos, ejemplares y fechas se
preparan como fixtures en los esquemas correspondientes. Los filtros y datos
del panel se consultan después por las APIs reales.

Antes de cada escritura SQL, el helper comprueba el identificador completo del
contenedor, su etiqueta, la base esperada y el rol del esquema. La limpieza de
fixtures elimina solo los libros, copias y préstamos de esta preparación. Al
terminar, el ejecutor para sus procesos y elimina su contenedor tras volver
a comprobar la etiqueta. No utiliza los volúmenes ni los datos locales de la
biblioteca.

## Comprobaciones automatizadas

`frontend/e2e/specs/supervision.spec.js` incorpora siete escenarios:

| Caso | Comprobación |
|---|---|
| Bibliotecario | Acceso al panel y coincidencia de estudiante, correo, libro, ejemplar y estado con las fixtures reales. |
| Administrador | El mismo acceso y contrato con un JWT emitido para ADMIN. |
| Filtros e historial | ACTIVO, VENCIDO y DEVUELTO contienen solo su estado; paginación de activos, reinicio de página, vencidos destacados y orden por devolución. |
| Estudiante | Sin enlace, rechazo de la URL del panel, 403 en las cuatro consultas generales y acceso conservado a sus propios préstamos. |
| Usuarios sin comunicación | El Gateway responde 503 al consultar Usuarios; el panel conserva ids y totales con nombres/correos no disponibles y los recupera al restablecer la conexión. |
| Catálogo sin comunicación | El Gateway responde 503 al consultar Catálogo; el panel conserva préstamos y estudiantes con títulos no disponibles y los recupera al restablecer la conexión. |
| Responsive | Panel con datos reales a 320, 768 y 1280 px, sin desbordamiento horizontal; capturas de móvil y escritorio. |

La suite completa incluye también los cinco recorridos anteriores: registro
y sesión, catálogo, préstamos/renovaciones/devolución, FIFO y gestión de libros
y ejemplares.

## Cómo se provocan los fallos

El ejecutor crea enlaces TCP locales hacia Usuarios y Catálogo. Mientras están
activos, transmiten los bytes originales de las peticiones y respuestas.
Las pruebas pueden cerrar el enlace y sus conexiones, provocando un fallo de
comunicación real para Gateway y Préstamos, y volver a abrirlo en el mismo
puerto. Los procesos de los servicios continúan funcionando.

El control existe únicamente en el ejecutor Node de E2E, escucha en
`127.0.0.1`, exige un token aleatorio de cada ejecución y solo permite pausar
o reanudar esos dos enlaces. No forma parte de la aplicación ni de sus APIs.
Cada prueba restablece los enlaces en su limpieza.

`tests/serviciosControlados.test.js` añade tres pruebas Node: transmisión de
peticiones/respuestas, corte y recuperación, y autorización/restricciones del
control. Son pruebas de infraestructura de test, no E2E del producto.

## Ejecución reproducible

Requisitos: Docker en ejecución, Java 21 y Maven en PATH, y las dependencias
de `frontend/package-lock.json`. Desde `frontend`:

```powershell
npm ci
npx playwright install chromium
npm run test:unit
npm run test:components
npm run lint
npm run build
npm run test:e2e
```

Para ejecutar solo los siete escenarios de supervisión, también en un entorno
temporal nuevo:

```powershell
npm run test:e2e -- supervision.spec.js
```

Los argumentos se reenvían a Playwright. No se debe ejecutar directamente el
spec contra una base de desarrollo: las fixtures requieren el contenedor
temporal identificado y etiquetado por el ejecutor.

## Informes y evidencias

Ejecución local del 7 de diciembre de 2026:

| Comprobación | Resultado |
|---|---|
| `npm run test:unit` | 161 pruebas superadas |
| `npm run test:components` | 26 pruebas superadas |
| `npm run lint` | Correcto |
| `npm run build` | Correcto |
| `npm run test:e2e` | 12 casos superados; ninguno fallido u omitido en la ejecución final |
| Responsive | 320, 768 y 1280 px sin desbordamiento horizontal |
| Limpieza | Sin contenedores E2E residuales ni procesos escuchando en los puertos utilizados |

Se añaden 10 pruebas: siete escenarios E2E y tres de infraestructura Node.
La primera ejecución detectó una espera incorrecta de las nuevas pruebas:
buscaban el título exacto «Catálogo» tras el login, mientras que la pantalla
muestra «Todo el catálogo». Se corrigió esa espera y se repitió la suite
completa; el resultado final fue 12/12. No se necesitaron cambios en las APIs
ni en la interfaz del panel.

- Informe HTML: `frontend/playwright-report/e2e/index.html`.
- Capturas de supervisión: `frontend/test-results/e2e/**/supervision-320.png`
  y `supervision-1280.png`, también adjuntas al informe HTML.
- Capturas, contexto y trazas de los fallos: `frontend/test-results/e2e/`.

Las carpetas de informes y resultados están excluidas de Git. El workflow
existente de GitHub Actions ejecuta `npm run test:e2e` y publica esas carpetas
como artefactos; los nuevos escenarios quedan incluidos en ese comando.

## Límites

La inyección cubre interrupción y recuperación de comunicación con Usuarios
y Catálogo. No simula corrupción de bases de datos, pérdida de información,
caídas de PostgreSQL, carga o concurrencia masiva. La comprobación de navegador
utiliza Chromium; no acredita el comportamiento de otros navegadores ni una
auditoría completa de accesibilidad. La validación local y su integración
posterior mediante Pull Request son comprobaciones distintas.
