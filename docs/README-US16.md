# US16 — Estadísticas básicas

API de estadísticas en `backend/prestamos-service`, paquete `estadistica`, y vista
React en `frontend/src/features/prestamos`. Reutiliza el repositorio de préstamos,
la seguridad JWT, el cliente de Catálogo y el cliente HTTP común del Gateway.
La validación completa de la historia corresponde a la tercera tarea.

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

- `EstadisticasServiceTests`: lectura sin servicios remotos para el resumen,
  límite del ranking, lote de títulos fuera de la transacción, contadores grandes,
  lista vacía, títulos ausentes y propagación de fallos de la base de datos.
- `EstadisticasIntegrationTests`: consultas reales sobre H2, agrupación entre
  ejemplares, histórico, renovaciones, cancelados, empates, límite, instante exacto
  de vencimiento, Catálogo caído/incompleto, autenticación, permisos y OpenAPI.
- `PostgresEstadisticasIT`: las mismas agregaciones sobre PostgreSQL real, incluido
  el límite exacto al microsegundo, ceros sin filas y límite con empates.
- `GatewayRoutingTests`: reenvío de ambas rutas y de la cookie de sesión a Préstamos.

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
está instalado). La prueba con React, Gateway y servicios reales queda para la
tercera tarea; este recorrido de navegador utiliza respuestas simuladas.

Verificación de la tarea 2 del 9 de diciembre de 2026: 21 pruebas nuevas (8 del
cliente HTTP, 12 de componentes React y 1 de navegador). Pasan las 193 pruebas
unitarias, 75 de componentes y 5 escenarios de navegador, sin fallos ni omisiones.
También pasan lint y build. Las capturas confirman el diseño responsive en móvil
y escritorio. La revisión e integración de estos cambios mediante PR quedan pendientes.
