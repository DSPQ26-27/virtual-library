# US16 — Estadísticas básicas

API de estadísticas en `backend/prestamos-service`, paquete `estadistica`, y vista
React en `frontend/src/features/prestamos`. Reutiliza el repositorio de préstamos,
la seguridad JWT, el cliente de Catálogo y el cliente HTTP común del Gateway.
La tercera tarea valida el flujo completo y mide sus tiempos con el catálogo de 100.000 libros.

## Endpoints

Disponibles a través del Gateway (`http://localhost:8080`) y directamente en
Préstamos (`http://localhost:8083`). Ambos requieren sesión con rol `LIBRARIAN` o
`ADMIN`. Son consultas GET sin cuerpo ni CSRF; no modifican registros.

| Método y ruta | Respuesta HTTP 200 |
|---|---|
| `GET /api/prestamos/estadisticas/resumen` | Número de préstamos activos y vencidos. |
| `GET /api/prestamos/estadisticas/libros-mas-prestados` | Hasta diez libros del ranking histórico, sus títulos y número de préstamos. |

Resumen:

```json
{"activos":12,"vencidos":3}
```

Se mantiene el criterio de US13: activos son préstamos pendientes con vencimiento
posterior al instante de consulta; vencidos son pendientes con vencimiento menor
o igual a ese instante. No se solapan y se excluyen devueltos y cancelados. Ambos
recuentos usan el mismo instante y una sola consulta SQL con agregación. Sin
préstamos pendientes devuelve ambos contadores a cero; no depende de Catálogo.

Ranking:

```json
{"libros":[{"libroId":7,"titulo":"Don Quijote","totalPrestamos":15}],"datosIncompletos":false}
```

Se cuentan los registros de préstamo no cancelados de todo el histórico, incluidos
los activos, vencidos y devueltos. Los ejemplares se agrupan por `libroId`; renovar
un préstamo no suma otro registro. El orden es número de préstamos descendente y,
en empates, id de libro ascendente. La agrupación y el límite de diez se aplican
en la base de datos, sin cargar todas las entidades en memoria. Los libros sin
préstamos no aparecen; retirar un libro o ejemplar no borra su estadística histórica.
Sin registros devuelve `{"libros":[],"datosIncompletos":false}`.

Los títulos se solicitan en un único lote por API a Catálogo, mediante el cliente
existente (`POST /internal/libros/resumen` con `X-Internal-Token`), después de
cerrar la transacción local de lectura. No se consultan tablas de otros servicios.
Si Catálogo falla o no devuelve algún título, se mantienen los ids, el orden y los
recuentos; el título ausente es `null` y `datosIncompletos` es `true`. Un ranking
vacío no llama a Catálogo. Los contadores son enteros de 64 bits.

Sin sesión válida se devuelve HTTP 401; los estudiantes y otros roles reciben
HTTP 403. Los errores de seguridad mantienen el formato `ProblemDetail` común.
El Gateway ya enruta `/api/prestamos/**` al servicio de Préstamos.

OpenAPI y Swagger documentan las operaciones, los campos, los permisos y las
respuestas: `http://localhost:8080/v3/api-docs` y
`http://localhost:8080/swagger-ui/index.html`. No se requieren migraciones: las
consultas utilizan los registros y relaciones locales existentes.

## Vista React (tarea 2/3)

La navegación del personal incluye «Estadísticas», en `/admin/estadisticas`.
Solo bibliotecarios y administradores ven el enlace y pueden acceder por URL,
mediante `RutaProtegida` y los permisos existentes de la aplicación.

La página muestra dos tarjetas con préstamos activos dentro de plazo y vencidos,
y el ranking histórico con posición, título, id del libro y número de préstamos.
Conserva el orden devuelto por la API. Si falta un título muestra «Título no
disponible» y avisa de que los datos están incompletos, conservando el recuento.

Resumen y ranking se consultan de forma independiente con `usePeticion` y el
cliente HTTP común (`peticion`), que gestiona la URL del Gateway, cookie de sesión,
timeout, cancelación y errores 401/403. No se envían escrituras ni se consulta CSRF.
Un fallo en un bloque permite seguir viendo el otro. Cada bloque tiene carga,
error y reintento; «Actualizar» vuelve a consultar ambos. La carga o un error no
se presentan como ceros o lista vacía. Las peticiones se cancelan al salir o cambiar
de cuenta y se descartan sus respuestas tardías.

El diseño reutiliza las cabeceras, botones, avisos, tipografía y colores existentes.
Las tarjetas se apilan en móvil y se colocan en dos columnas desde `sm`; los títulos
y números extensos se ajustan al ancho disponible. El ranking no necesita scroll
horizontal. La navegación mantiene el comportamiento responsive de la aplicación.

## Pruebas

Desde `backend`, con Java 21 y Maven:

```powershell
mvn --batch-mode --no-transfer-progress -pl prestamos-service,gateway -am verify
```

Con Docker activo, para incluir PostgreSQL 17 mediante Testcontainers:

```powershell
mvn --batch-mode --no-transfer-progress -pl prestamos-service,gateway -am "-Dtest=*Tests,*Postgres*IT" verify
```

- `EstadisticasServiceUnitTests`: lectura sin servicios remotos para el resumen,
  límite del ranking, lote de títulos fuera de la transacción, contadores grandes,
  lista vacía, títulos ausentes y propagación de fallos de la base de datos.
- `EstadisticasIntegrationTests`: consultas reales sobre H2, agrupación entre
  ejemplares, histórico, renovaciones, cancelados, empates, límite, instante exacto
  de vencimiento, Catálogo caído/incompleto, autenticación, permisos y OpenAPI.
- `PostgresEstadisticasIT`: las mismas agregaciones sobre PostgreSQL real, incluido
  el límite exacto al microsegundo, ceros sin filas y límite con empates.
- `GatewayRoutingIntegrationTests`: reenvío de ambas rutas y de la cookie de sesión a Préstamos.

Las pruebas usan bases aisladas y datos propios; no se conectan a los datos locales.

Verificación de la tarea 1 del 9 de diciembre de 2026: 18 pruebas nuevas (6 unitarias, 9 de
integración del servicio, 2 de PostgreSQL y 1 de Gateway). Pasan 331 pruebas en
total: 283 de Préstamos, incluidos 28 casos PostgreSQL; 21 de Gateway y 27 de
Seguridad común. Ninguna fallida u omitida. `verify` y los controles JaCoCo pasan;
cobertura de líneas en Préstamos: 98,57 %. Los contenedores temporales quedaron
eliminados.

Para verificar la interfaz, desde `frontend`:

```powershell
npm run test:unit
npm run test:components
npm run test:browser
npm run lint
npm run build
```

- `estadisticas.test.js`: ambos contratos HTTP, sesión, valores válidos, errores,
  enteros seguros, ranking incompleto y cancelación de respuestas obsoletas.
- `EstadisticasPage.test.jsx`: permisos de ambos roles, acceso denegado, sesión
  pendiente/anónima, carga, ceros, vacío, errores parciales con reintento, títulos
  ausentes, actualización y cambio de cuenta.
- `tests/browser/estadisticas.spec.js`: recorrido con API simulada para comprobar
  errores parciales, reintento, ceros, vacío, protección y ausencia de desbordamiento
  en 320, 768 y 1280 px, incluso con títulos largos y contadores grandes. Genera
  capturas de móvil y escritorio en `frontend/test-results/browser/`.

El navegador usa Chromium de Playwright (`npx playwright install chromium` si no
está instalado). Este recorrido de navegador utiliza respuestas simuladas; la
validación con servicios reales se describe a continuación.

Verificación de la tarea 2 del 9 de diciembre de 2026: 21 pruebas nuevas (8 del
cliente HTTP, 12 de componentes React y 1 de navegador). Pasan las 193 pruebas
unitarias, 75 de componentes y 5 escenarios de navegador, sin fallos ni omisiones.
También pasan lint y build. Las capturas confirman el diseño responsive en móvil
y escritorio. La interfaz se integró mediante el PR #180.

## Validación con catálogo completo (tarea 3/3)

Desde `frontend`, con Java 21 (incluido `jar`), Maven, Docker y Chromium disponibles:

```powershell
# Toda la batería E2E, incluidas las comprobaciones anteriores de US13, US15 y US17.
npm run test:e2e

# Solo las seis pruebas de estadísticas, en un entorno temporal nuevo.
npm run test:e2e -- estadisticas.spec.js
```

`e2e/specs/estadisticas.spec.js` utiliza React, Vite, Gateway, Usuarios, Catálogo,
Préstamos y PostgreSQL 17.11 reales. El ejecutor existente crea el contenedor y
puertos temporales. Antes de cargar datos, el helper comprueba su id, etiqueta,
nombre de base y rol mediante `sql` del entorno E2E.

Se extraen los tres CSV de `catalogo/catalogo_100k.zip`, versionado en el repositorio:
libros, materias y relaciones. Se reutilizan las validaciones y la importación de
`scripts/importar_catalogo_100k.sql`, adaptando `COPY` a `\copy` para ejecutar con el
rol propio de Catálogo. Se verifican las 100.000 entradas del CSV, se conservan los
libros preexistentes y se registra el volumen total real junto con el SHA-256 del
ZIP. El total incluye también los libros de ejemplo y las fixtures de otros E2E.
El administrador del contenedor E2E concede `TEMPORARY` al rol de Catálogo solo
durante la carga y lo revoca al terminar, también si falla la preparación.
Las tablas temporales se indexan y analizan antes de validar sus relaciones;
la preparación masiva dispone de su propio plazo, separado de los umbrales HTTP.

Se añaden 100.000 registros de préstamo distribuidos entre 1.010 libros importados:
2 pendientes dentro de plazo, 1 vencido, 1 cancelado y 99.996 devueltos. Los
contadores esperados suman los registros anteriores, comprobados en SQL, y los
incrementos conocidos de la fixture. El primer libro tiene 13.999 préstamos no
cancelados; los dos últimos del top diez empatan a 5.000 y se ordenan por id. Se
usan varios ejemplares del mismo libro y renovaciones para comprobar la agrupación.

Los seis casos automatizados verifican:

- Administrador y bibliotecario reciben los resultados conocidos por API y los ven
  en React, con títulos reales y orden estable.
- Un estudiante recibe HTTP 403 en ambos endpoints y no puede acceder a la vista;
  una sesión anónima recibe HTTP 401 y se redirige al acceso.
- Un corte del enlace TCP con Catálogo provoca HTTP 503 en su API. Estadísticas
  conserva los recuentos, devuelve títulos `null` con `datosIncompletos=true` y la
  vista muestra el aviso. Al restablecer el enlace recupera los títulos.
- Un préstamo y su devolución por las APIs reales actualizan el resumen. El ranking
  aumenta con el préstamo y conserva ese registro tras devolverlo.
- Se miden ambos endpoints y la actualización de React con todo el catálogo cargado;
  además se comprueba el diseño en 320, 768 y 1280 px con capturas reales.

### Método y umbrales de tiempo

Se usan cinco peticiones de calentamiento y treinta muestras medidas por endpoint,
secuenciales, con un usuario. Se comprueba también el contenido de cada respuesta.
Los tiempos abarcan el recorrido HTTP por Vite, Gateway y Préstamos, más la consulta
a Catálogo en el ranking. Se registran media, p50, p95 y máximo; los percentiles se
calculan por rango más próximo y tienen tres pruebas unitarias específicas.

Se adopta para esta comprobación un p95 menor de 2.000 ms por endpoint y un máximo
menor de 5.000 ms. La actualización de la vista, desde pulsar «Actualizar» hasta que
ambas consultas terminan y el botón vuelve a estar disponible, se mide diez veces
y debe tener p95 menor de 3.000 ms. Estas condiciones están en el test y provocan
un fallo si se incumplen. Los resultados describen esta máquina, este volumen y
una concurrencia de uno.

El informe `estadisticas-100k.json` queda adjunto al resultado de Playwright en
`frontend/test-results/e2e/` e incluye las muestras, volumen real, hash del catálogo,
entorno y umbrales. El informe HTML está en `frontend/playwright-report/e2e/`.
Las fixtures de préstamos y ejemplares se eliminan al terminar su suite; el catálogo
importado permanece para los siguientes E2E hasta que el ejecutor elimina el
contenedor completo. Los CSV extraídos y todos los servidores temporales se limpian.

### Resultados del 9 de diciembre de 2026

Medición final a las 16:45 CET: catálogo de **100.037 libros** (100.000 del CSV y
37 de ejemplo/pruebas), 86.665 materias y 446.341 relaciones. Préstamos: 100.000
registros de la fixture y 8 de las operaciones/recorridos, **100.008 en total**.
Entorno: Windows 10.0.26300, Intel Core i3-1315U, 8 CPU lógicas, 15,7 GiB de RAM,
Node 26.13.0, Java 21 y PostgreSQL 17.11, con concurrencia de un usuario.

| Operación | Muestras | Media (ms) | p50 (ms) | p95 (ms) | Máximo (ms) |
|---|---:|---:|---:|---:|---:|
| Resumen | 30 | 10,71 | 10,64 | 12,37 | 12,75 |
| Libros más prestados | 30 | 31,97 | 31,49 | 34,61 | 35,76 |
| Actualización de React | 10 | 114,09 | 78,64 | 432,32 | 432,32 |

Se cumplen los umbrales definidos. El ZIP utilizado tiene SHA-256
`073ca31a246d9b4f2f6980dd2dcf63bc97c9c6916e056e202f59b66ebecf28ca`.
Las mediciones proceden de una ejecución completa sin interrupciones durante la
ventana medida; se descartó una ejecución anterior afectada por una pausa del entorno.

Se añaden 9 pruebas: 3 unitarias de medición y 6 E2E con servicios reales. Pasan
las 196 unitarias del frontend, 75 de componentes, 5 escenarios con API simulada
y los **32 E2E reales**, sin fallos ni omisiones. También pasan lint y build.
Los datos conocidos, permisos, caída/recuperación de Catálogo y actualización tras
préstamo/devolución quedan verificados. La revisión e integración mediante PR
siguen pendientes antes de dar la historia por Done.
