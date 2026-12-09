# US16 — Estadísticas básicas

Primera tarea: API de estadísticas en `backend/prestamos-service`, paquete
`estadistica`. Reutiliza `PrestamoRepository`, la seguridad JWT y el cliente de
Catálogo existentes. La interfaz React y la validación completa de la historia
corresponden a las siguientes tareas.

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

Verificación del 9 de diciembre de 2026: 18 pruebas nuevas (6 unitarias, 9 de
integración del servicio, 2 de PostgreSQL y 1 de Gateway). Pasan 331 pruebas en
total: 283 de Préstamos, incluidos 28 casos PostgreSQL; 21 de Gateway y 27 de
Seguridad común. Ninguna fallida u omitida. `verify` y los controles JaCoCo pasan;
cobertura de líneas en Préstamos: 98,57 %. Los contenedores temporales quedan
eliminados. La revisión e integración mediante PR quedan pendientes.
