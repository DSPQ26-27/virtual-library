# Contrato de préstamos

Implementado en el backend en la Issue #58 (US07 #7) y usado por el catálogo
React en la Issue #59. Documentado también en Swagger:
http://localhost:8080/swagger-ui.html, sección "Préstamos".

## Seguridad

- Requiere sesión. Sin sesión: HTTP 401.
- Solo STUDENT puede pedir préstamos. LIBRARIAN y ADMIN reciben HTTP 403.
- Exige el token CSRF (GET /api/auth/csrf) en la cabecera X-CSRF-TOKEN.
  Sin token válido: HTTP 403.
- El estudiante se toma de la sesión; no se envía en el JSON.

## Endpoint

| Petición | Qué hace | Éxito |
|---|---|---|
| POST /api/prestamos | Presta al estudiante de la sesión un ejemplar libre del libro | 201 |
| POST /api/prestamos/{id}/devolucion | Devuelve un préstamo activo del estudiante de la sesión, sin cuerpo | 200 |
| GET /api/prestamos/mios | Consulta activos e historial del estudiante de la sesión | 200 |

Petición:

```json
{ "libroId": 1 }
```

Respuesta 201:

```json
{
  "id": 12,
  "libroId": 1,
  "titulo": "Don Quijote de la Mancha",
  "ejemplarCodigo": "EJ-0001",
  "fechaPrestamo": "2026-11-17T12:40:00",
  "fechaVencimiento": "2026-12-17T12:40:00",
  "estado": "ACTIVO"
}
```

## Reglas

- El backend elige automáticamente el ejemplar: el más antiguo que esté activo,
  DISPONIBLE y sin préstamo activo.
- El préstamo vence a los 30 días y el ejemplar pasa a PRESTADO.
- Un estudiante puede tener como máximo 5 préstamos activos.
- Un estudiante con algún préstamo activo ya vencido está bloqueado (regla de la
  US12). El bloqueo desaparece en cuanto devuelve los préstamos vencidos.
- Todo se hace en una única transacción: si algo falla, no se crea el préstamo
  ni cambia el ejemplar.

## Errores

Formato: `{ "message": "...", "codigo": "...", "errors": { ... } }`.

| HTTP | codigo | Cuándo | message |
|---|---|---|---|
| 400 | DATOS_NO_VALIDOS | Falta libroId, no es positivo o el JSON no es válido | Revisa los datos del préstamo. (con el error del campo en errors.libroId) |
| 401 | — | Sin sesión | — |
| 403 | — | No es estudiante o falta el token CSRF | — |
| 404 | LIBRO_NO_ENCONTRADO | El libro no existe o está retirado | El libro no existe. |
| 409 | PRESTAMOS_VENCIDOS | Tiene préstamos vencidos sin devolver | Tienes préstamos vencidos sin devolver. Devuélvelos para poder pedir otro libro. |
| 409 | LIMITE_PRESTAMOS | Ya tiene 5 préstamos activos | Has alcanzado el límite de 5 préstamos activos. |
| 409 | SIN_EJEMPLARES | No queda ningún ejemplar libre | No quedan ejemplares disponibles de este libro. |

## Concurrencia

- Se bloquea la fila del estudiante: dos peticiones suyas a la vez se atienden
  de una en una y no pueden superar el límite de 5.
- Se bloquea la fila del libro: dos estudiantes que piden el mismo libro a la
  vez se atienden de uno en uno; el segundo ve las copias que quedan.
- Los bloqueos se toman siempre en el mismo orden (estudiante y después libro)
  para evitar esperas cruzadas.
- Red de seguridad en PostgreSQL: el índice `uq_prestamos_ejemplar_activo` (V10)
  impide dos préstamos activos del mismo ejemplar.

## Devolución autónoma (US08)

`GET /api/prestamos/mios` requiere sesión de estudiante; no recibe el ID del
usuario. Devuelve `{ "activos": [...], "historial": [...] }`. Cada elemento
incluye `id`, `libroId`, `titulo`, `fechaPrestamo`, `fechaVencimiento`,
`fechaDevolucion` (nula para activos), `estado` y `numeroRenovaciones` (de 0 a 2).
Los activos se ordenan por
vencimiento ascendente y el historial por devolución descendente, con ID
ascendente como desempate. Un historial vacío se devuelve como lista vacía.
Los libros retirados siguen apareciendo. Sin sesión responde 401 y con rol no
autorizado 403. El listado no está paginado.

`POST /api/prestamos/{id}/devolucion` requiere sesión de estudiante y la
cabecera `X-CSRF-TOKEN`. El identificador del estudiante se obtiene de la
sesión; el cliente no lo aporta. No se necesita cuerpo. Ejemplo de respuesta:

```json
{ "id": 12, "estado": "DEVUELTO", "fechaDevolucion": "2026-11-17T12:40:00" }
```

Una devolución válida registra la fecha real, conserva el préstamo en el
historial y deja disponible el ejemplar activo. Préstamo inexistente o ajeno:
404 (`PRESTAMO_NO_ENCONTRADO`); ya devuelto: 409 (`PRESTAMO_YA_DEVUELTO`).
Sin autorización se devuelve 401; rol incorrecto o CSRF inválido, 403. El
filtro CSRF puede responder 403 a una petición anónima que carezca de token.
Los errores de negocio incluyen `message`, `codigo` y `errors`; los de
seguridad usan `message`.

El servicio usa una transacción y bloqueos pesimistas en orden usuario, libro,
ejemplar y préstamo; comprueba propiedad y estado antes de cerrar el préstamo.
Si la liberación falla, se revierte también el cierre. El libro puede estar
retirado. La disponibilidad se vuelve a reflejar en el catálogo.

US10 no está implementada: el punto donde se libera la copia está identificado
en `PrestamoService.devolver` para integrar la futura cola FIFO. La asignación
de reservas y el criterio FIFO no están cumplidos por esta implementación.
La página React «Mis préstamos» muestra ambas listas y permite confirmar o
cancelar una devolución. Bloquea envíos simultáneos y vuelve a consultar el
listado tras la operación, también cuando no puede confirmar el resultado.
Si falla la recarga, se debe reintentar antes de volver a operar. Un timeout
no garantiza que el servidor haya terminado: una lectura inmediata podría
preceder a la confirmación de la transacción; conviene actualizar de nuevo antes
de un reintento. El catálogo vuelve a consultar la disponibilidad al visitarlo.

Validación del 17/11/2026: suite Maven en H2, 140 pruebas, 0 fallos y 1
omitida (prueba exclusiva de PostgreSQL); 24 pruebas de servicio y API en
PostgreSQL 17 aislado, todas correctas. Incluyen sesión real, permisos, CSRF,
historial, catálogo, rollback, devoluciones simultáneas, devolución frente a
solicitud e índice único parcial. Son pruebas automatizadas, no una prueba de
carga ni una demostración de ausencia total de interbloqueos.

Validación de la interfaz, 17/11/2026: 114 pruebas Node, lint y build correctos;
Maven: 143 pruebas, 0 fallos y 1 omitida (exclusiva de PostgreSQL). Se realizó
un recorrido sin respuestas simuladas con React, Spring Boot y PostgreSQL 17
aislado: registro e inicio de sesión, préstamo de Don Quijote, devolución y
recarga del historial y catálogo. La fila quedó DEVUELTO y el ejemplar EJ-0001
DISPONIBLE. El POST incluyó CSRF. Las pruebas de errores y respuesta obsoleta en
navegador utilizaron respuestas simuladas. Se comprobaron anchos 320, 768 y
1280 px sin desbordamiento horizontal; no se validaron lector de pantalla ni
zoom. No se ha probado carga ni se garantiza ausencia de carreras en todos los
escenarios posibles.

Modelo de datos en [modelo-prestamos.md](modelo-prestamos.md) y validación en
[validacion-prestamos.md](validacion-prestamos.md).

## Supervisión de préstamos (US13, #138)

Implementada en el microservicio `prestamos-service`. El Gateway ya enruta
`GET /api/prestamos` hacia él; no hay implementación en un monolito.
La interfaz React de #139 consume este contrato en `/admin/prestamos`.

### Seguridad y consulta

- Requiere la cookie de autenticación emitida por Usuarios. Sin autenticación:
  401. Solo LIBRARIAN y ADMIN: cualquier otro rol, incluido STUDENT, recibe 403.
- Es una lectura GET y no necesita CSRF. Las rutas de estudiante, como
  `/api/prestamos/mios`, mantienen sus permisos y comportamiento.
- `estado` es opcional: omitirlo consulta todos los préstamos vigentes y
  devueltos; valores válidos: `ACTIVO`, `VENCIDO`, `DEVUELTO`.
- `ACTIVO`: pendiente de devolución y con vencimiento posterior al instante de
  consulta. `VENCIDO`: pendiente de devolución y con vencimiento anterior o
  igual a ese instante. `DEVUELTO`: préstamo cerrado con fecha de devolución,
  independientemente de si se devolvió tarde.
- `VENCIDO` es un estado calculado para la respuesta: en persistencia sigue
  siendo ACTIVO. Los CANCELADO quedan fuera de las tres vistas, incluido el
  listado sin filtro; no se presentan como préstamos activos ni devoluciones.
- `page`: entero desde 0, por defecto 0. `size`: de 1 a 100, por defecto 20.
- `sort`: `fechaPrestamo,asc`, `fechaPrestamo,desc`, `fechaDevolucion,asc` o
  `fechaDevolucion,desc`. Por defecto `fechaPrestamo,desc`. Se añade siempre
  `id,asc` para desempatar. El historial de React utiliza fechaDevolucion.
- Los filtros se aplican en SQL antes de contar y paginar. Se usa el mismo
  instante para filtrar y clasificar la página. La consulta no toma el bloqueo
  global de coordinación ni cambia préstamos, circulación o outbox.

Ejemplo:

```text
GET /api/prestamos?estado=VENCIDO&page=0&size=20&sort=fechaPrestamo,desc
```

Respuesta 200:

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
  "totalPages": 1,
  "datosIncompletos": false
}
```

En DEVUELTO, `fechaDevolucion` contiene la fecha; en los demás casos es null.
Una copia antigua sin código se identifica por `#` seguido de su id.
Sin coincidencias se responde 200 con `content: []`, `totalElements: 0` y
`totalPages: 0`. Una página fuera de rango también tiene `content: []`, pero
conserva los totales reales para que el panel pueda volver a la última página.

Un estado desconocido, paginación inválida, desplazamiento superior al admitido
por JPA u orden no permitido devuelve 400 ProblemDetail, con
`codigo: FILTROS_NO_VALIDOS` y `message`. No se admiten campos arbitrarios
para ordenar.

### Datos de Usuarios y Catálogo

Tras terminar la transacción local de lectura, Préstamos hace una consulta por
lotes a cada servicio, solo con los ids de la página y sin duplicados:

- Usuarios: `POST /internal/usuarios/resumen`, cuerpo `{"ids":[5,8]}`;
  devuelve `[{"id":5,"nombre":"Ana García","email":"ana@example.com"}]`.
  Su validación acepta hasta 1000 ids; los desconocidos se omiten, se eliminan
  duplicados y se ordena por id. Incluye cuentas inactivas para identificar el
  historial; no incluye contraseñas, hashes ni roles.
- Catálogo: `POST /internal/libros/resumen`, API existente para obtener títulos,
  incluidos los de libros retirados.

Ambas llamadas envían `X-Internal-Token`, con timeouts existentes de 1 s de
conexión y 2 s de lectura. El Gateway bloquea `/internal/**` desde fuera.
La API de estado de Usuarios utilizada para prestar y asignar FIFO se mantiene
separada, con su política de fallo cerrado.

Para supervisión, si falla un servicio remoto o falta un registro, se conserva
el préstamo, su estado, sus fechas y los totales; nombre/correo o título son
null y `datosIncompletos` es true. No se repiten estas lecturas descriptivas.
Una página vacía no provoca llamadas a Usuarios ni Catálogo. El frontend
utiliza los textos de sustitución documentados en su README.

### OpenAPI y alcance de las pruebas

Swagger muestra el grupo **Supervisión de préstamos**, los cuatro parámetros,
la página de respuesta y los errores 400/401/403. Es accesible a través del
Gateway en `/swagger-ui/index.html` y `/v3/api-docs`.

Las pruebas de #138 incluyen reglas del servicio, SQL y permisos con H2
aislado, contrato HTTP del cliente de Usuarios, proveedor de la nueva API
interna y encaminamiento del Gateway con destinos simulados. La validación
completa del panel con los servicios reales se realiza en #140 y se documenta
en [validacion-supervision-prestamos.md](validacion-supervision-prestamos.md).

Validación local del 7 de diciembre de 2026, ejecutada desde `backend`:

```powershell
mvn --batch-mode --no-transfer-progress -pl prestamos-service,usuarios-service,gateway -am verify
```

Resultado: BUILD SUCCESS, 274 pruebas, cero fallos, cero errores y ninguna
omitida en esta ejecución. JaCoCo supera el mínimo del 80 % de líneas en todos
los módulos comprobados:

| Módulo | Pruebas | Cobertura de líneas |
|---|---:|---:|
| comun-seguridad | 27 | 97,00 % |
| gateway | 19 | 87,91 % |
| usuarios-service | 38 | 97,54 % |
| prestamos-service | 190 | 98,02 % |

Los informes se generan en `backend/<modulo>/target/surefire-reports/` y
`backend/<modulo>/target/site/jacoco/`. No se ejecutó la suite PostgreSQL de
Testcontainers porque Docker estaba detenido. Estos resultados corresponden
a H2 y a las pruebas HTTP indicadas; no acreditan por sí mismos el recorrido
E2E. Posteriormente, #140 ha validado el panel con PostgreSQL 17.11 y los
servicios reales: siete escenarios nuevos y los cinco recorridos E2E
existentes superados, con los resultados y límites en el documento enlazado.

## Renovación de préstamos (US09)

`POST /api/prestamos/{id}/renovacion` renueva un préstamo propio y devuelve
`id`, `estado`, `numeroRenovaciones` y `fechaVencimiento`. Requiere sesión de
estudiante y CSRF, sin cuerpo. Admite dos renovaciones de 30 días sobre el
vencimiento actual. Las reglas, errores e integración con la lista de espera
se describen en [renovacion-prestamos.md](renovacion-prestamos.md).
