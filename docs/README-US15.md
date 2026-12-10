# US15 — Avisos internos

Modelo y generación (#145), API de consulta/lectura (#146) e interfaz y validación
del flujo completo (#147). El backend vive en `backend/prestamos-service`, paquete
`aviso`; React reutiliza el cliente HTTP común y accede siempre por el Gateway.

## Modelo y generación

`Aviso` guarda id, destinatario, préstamo, tipo, mensaje, fecha, estado de lectura
y clave del evento. El destinatario es un id de Usuarios, sin FK entre servicios.
Los avisos nuevos son no leídos. La API permite consultar los propios y marcarlos
como leídos, como se describe a continuación.

## API de consulta y lectura (#146)

Todas las rutas requieren el rol STUDENT y se exponen a través del Gateway.
La identidad se obtiene del principal autenticado con la cookie `BIBLIOTECA_TOKEN`.
No se acepta un destinatario para consultar ni modificar otra cuenta; los
parámetros o cuerpos adicionales no sustituyen la identidad de la sesión.

| Método y ruta | Resultado |
|---|---|
| `GET /api/avisos` | HTTP 200: lista de avisos propios, leídos y no leídos, por fecha descendente y después id descendente. Sin resultados: `[]`. |
| `PATCH /api/avisos/{id}/leido` | HTTP 204 sin cuerpo: marca un aviso propio como leído. |
| `PATCH /api/avisos/leidos` | HTTP 204 sin cuerpo: marca todos los avisos propios como leídos. |

Los PATCH no necesitan cuerpo. Ambos requieren la cookie `XSRF-TOKEN` y el token
devuelto por `GET /api/auth/csrf` en la cabecera `X-CSRF-TOKEN`. Son idempotentes:
repetirlos no cambia la fecha ni el mensaje; marcar todos también es correcto
cuando no hay avisos pendientes. El cambio masivo se filtra por destinatario en SQL.

Ejemplo de respuesta del GET:

```json
[{"id":7,"prestamoId":12,"tipo":"PRESTAMO_REALIZADO","mensaje":"Préstamo registrado del ejemplar «EJ-1». Vence el 09/01/2027.","fecha":"2026-12-10T10:00:00","leido":false}]
```

El DTO no expone el destinatario ni la clave interna del evento. Errores:

- HTTP 401: falta una sesión válida.
- HTTP 403: otro rol o CSRF ausente/inválido.
- HTTP 404, `AVISO_NO_ENCONTRADO`: aviso ajeno o inexistente, con el mismo mensaje
  «El aviso no existe.» en ambos casos.
- HTTP 400, `DATOS_NO_VALIDOS`: identificador no numérico.

Los errores utilizan `ProblemDetail`, con `codigo` y `message`. OpenAPI y Swagger
documentan las operaciones y la cabecera CSRF: `http://localhost:8080/v3/api-docs`
y `http://localhost:8080/swagger-ui/index.html` (o directamente en Préstamos, 8083).
La API reutiliza la migración V5; esta tarea no añade tablas.

| Tipo | Cuándo se genera |
|---|---|
| `PRESTAMO_REALIZADO` | Al confirmar un préstamo, incluido el creado al asignar una reserva. |
| `VENCIMIENTO_PROXIMO` | Para préstamos activos que vencen después del momento de revisión y hasta tres días después, inclusive. |
| `DEVOLUCION_REALIZADA` | Al confirmar la devolución, para el propietario del préstamo devuelto. |
| `RESERVA_DISPONIBLE` | Cuando el flujo FIFO asigna el ejemplar devuelto al siguiente estudiante elegible. |

La asignación de una reserva produce dos avisos de tipos distintos: confirma el
nuevo préstamo y comunica la disponibilidad de la reserva. Los estudiantes
inactivos o no elegibles que se omiten en la cola no reciben esos avisos.

Los mensajes usan el código del ejemplar y su vencimiento, datos locales de
Préstamos; la generación no necesita nuevas llamadas a Usuarios ni a Catálogo.
Se guarda el mensaje como texto histórico, junto con su fecha de creación.

## Transacciones y duplicados

- Los avisos de préstamo, devolución y reserva se guardan en la misma transacción
  que la operación. Si se revierte, también se revierten los avisos.
- Se utiliza el bloqueo existente `coordinacion_prestamos`, también durante las
  revisiones de vencimientos, para serializar ejecuciones entre instancias.
- La clave única combina tipo y préstamo. Para vencimientos incluye además el
  número de renovación: se avisa una vez por cada vencimiento, sin impedir otro
  aviso cuando se acerca la nueva fecha tras renovar.
- Repetir un evento conserva el aviso original y su estado de lectura.

Flyway `V5__crear_avisos.sql` crea la tabla, la restricción única, las validaciones
y los índices de destinatario/lectura/fecha y estado/vencimiento. La FK al préstamo
es local. La devolución conserva préstamo y avisos; un borrado físico del préstamo
elimina sus avisos mediante `ON DELETE CASCADE`.

## Revisión automática de vencimientos

La primera revisión se ejecuta a los cinco segundos del arranque; las siguientes,
cada hora. No avisa de préstamos ya vencidos, devueltos o cancelados. El plazo de
tres días es la decisión inicial para esta tarea y no cambia la fecha del préstamo.

- `avisos.intervalo` / variable `AVISOS_INTERVALO`: intervalo, por defecto `1h`.
- `avisos.retraso-inicial`: espera inicial, por defecto `5s`.
- `avisos.vencimientos-automaticos=false`: desactiva solo la revisión programada;
  los avisos de las operaciones siguen generándose.

El trabajo programado del outbox vive en su configuración condicional para que
ambos planificadores puedan activarse independientemente. Las pruebas de backend
desactivan los trabajos de fondo y controlan el momento de revisión explícitamente.

## Interfaz del estudiante (#147)

La campana junto a la cuenta muestra el número de avisos no leídos y abre
`/mis-avisos`. Solo se muestra a estudiantes con sesión comprobada; la ruta usa
la protección existente. La lista muestra tipo, mensaje, fecha y estado, permite
marcar uno o todos como leídos y conserva los avisos leídos como historial.

Contador y lista comparten una consulta a `GET /api/avisos`. Se actualizan tras
pedir o devolver un préstamo, al navegar, al recuperar el foco y cada 30 segundos
con la pestaña visible. Los avisos de reservas y vencimientos aparecen en la
siguiente actualización. Tras marcar, se consulta de nuevo el estado confirmado
por el servidor. Las escrituras usan el CSRF del
cliente común, sin enviar un destinatario.

La pantalla distingue carga, error con reintento y lista vacía. La campana muestra
«…» durante la carga inicial y «!» si falla la consulta, evitando presentar un
fallo como cero avisos. Durante una actualización conserva la lista anterior;
si la consulta falla, muestra el error. Un fallo de escritura conserva el estado
anterior y permite repetir la acción. Los botones se bloquean durante la operación
para evitar envíos duplicados.

Al cerrar sesión o cambiar de cuenta se desmonta el estado del estudiante y se
cancelan sus peticiones pendientes. Una respuesta anterior no puede poblar los
avisos de la nueva cuenta. Los errores 401 siguen el cierre de sesión común.
El diseño usa los componentes y estilos existentes, con mensajes que se ajustan
al ancho de la pantalla.

## Pruebas

Desde `backend`, con Java 21 y Maven:

```powershell
mvn --batch-mode --no-transfer-progress -pl prestamos-service -am verify
```

Para incluir PostgreSQL 17 real mediante Testcontainers, con Docker activo:

```powershell
mvn --batch-mode --no-transfer-progress -pl prestamos-service -am "-Dtest=*Tests,*Postgres*IT" verify
```

Se añaden ocho pruebas de integración/persistencia en `AvisoIntegrationTests`,
dos casos de planificación en `PlanificadoresIntegrationTests` y dos pruebas PostgreSQL en
`PostgresAvisosIT`. Cubren los cuatro tipos, los límites del plazo, duplicados,
lectura persistente, renovaciones, rollback, planificación independiente y dos
revisiones simultáneas. Las bases son de pruebas; no se usan los datos locales.

Verificación de #145 del 9 de diciembre de 2026: 276 tests correctos (249 de Préstamos,
incluidos 25 PostgreSQL, y 27 de Seguridad común), ninguno fallido u omitido.
Se añaden 12 tests. `verify` y JaCoCo pasan con un 98,48 % de cobertura de líneas
en Préstamos. Los contenedores temporales se han eliminado al finalizar.

Para verificar la API, el Gateway y PostgreSQL juntos, desde `backend`, con Docker activo:

```powershell
mvn --batch-mode --no-transfer-progress -pl prestamos-service,gateway -am "-Dtest=*Tests,*Postgres*IT" verify
```

`AvisoApiIntegrationTests` usa Spring, H2, JWT válidos y pares cookie/cabecera CSRF
del protocolo de Usuarios para comprobar aislamiento por estudiante, orden,
lectura individual y masiva, idempotencia, lista vacía, errores, permisos y OpenAPI.
`GatewayRoutingIntegrationTests` comprueba el reenvío de GET/PATCH y las cookies/cabeceras;
`PostgresAvisosIT` comprueba también el filtro de destinatario y la lectura masiva
en PostgreSQL real.

Verificación de #146 del 9 de diciembre de 2026: se añaden 18 tests (16 de API,
uno de Gateway y uno de PostgreSQL). Resultado final: 313 tests correctos (266 de
Préstamos, incluidos 26 PostgreSQL; 20 de Gateway y 27 de Seguridad común), ninguno
fallido u omitido. `verify` y JaCoCo pasan; cobertura de líneas: 98,53 % en Préstamos
y 88,17 % en Gateway. Los contenedores temporales se han eliminado al finalizar.

Para verificar la interfaz, desde `frontend`:

```powershell
npm run test:unit
npm run test:components
npm run test:browser
npm run lint
npm run build
npm run test:e2e
```

Las pruebas nuevas de `avisos.test.js` y `MisAvisosPage.test.jsx` cubren el contrato
HTTP, CSRF, permisos, cancelación, contador compartido, los cuatro tipos de aviso,
lectura individual y masiva, estados de carga/error/vacío, actualización periódica,
aislamiento entre sesiones y bloqueo de escrituras duplicadas. Los escenarios
antiguos con API simulada incorporan la consulta de avisos de la cabecera.

`e2e/specs/avisos.spec.js` incorpora cinco recorridos con React, Gateway, Usuarios,
Catálogo, Préstamos y PostgreSQL reales, sin interceptar las respuestas HTTP:

- Préstamo, devolución y asignación FIFO generan sus avisos; dos estudiantes solo
  ven los propios. Marcar uno o todos persiste tras recargar y no afecta al otro.
- El planificador genera el aviso de vencimiento próximo sin duplicarlo. Solo se
  ajustan las fechas del préstamo de prueba; no se insertan avisos desde el test.
- Sin sesión o con rol de bibliotecario/administrador se impiden consulta y lectura.
- Un corte real del enlace TCP entre Gateway y Préstamos permite comprobar errores,
  conservación del estado y recuperación de consulta y lectura.
- Campana y lista sin desbordamiento en 320, 768 y 1280 px, con capturas en los extremos.

El ejecutor aislado crea un contenedor temporal con esquemas separados y puertos
libres. Solo en este entorno revisa vencimientos cada segundo para no esperar una
hora. Al finalizar elimina contenedor y procesos. Requiere Java 21, Maven, Docker
y Chromium de Playwright instalado (`npx playwright install chromium`).

Verificación de #147 del 9 de diciembre de 2026: 28 pruebas nuevas (9 del cliente,
14 de componentes React y 5 E2E). Pasan las 185 pruebas unitarias del frontend,
63 de componentes, 4 escenarios de navegador con API simulada y los 26 recorridos
E2E con servicios reales, sin fallos ni omisiones. También pasan lint, build y las
313 pruebas de Seguridad común, Gateway y Préstamos, incluidos los 26 casos de
PostgreSQL. La revisión de capturas confirma el diseño responsive. Los contenedores
y servidores temporales quedan eliminados; la revisión e integración mediante PR
siguen siendo necesarias antes de dar la historia por Done.
