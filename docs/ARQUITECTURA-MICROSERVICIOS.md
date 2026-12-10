# Arquitectura de microservicios — Sprint 3

> Tareas: #97 *Definir límites de microservicios y contratos API* y #98 *Diseñar asignación atómica de ejemplares y FIFO entre Catálogo y Préstamos* (épica #96).
> Estado: **implementado** (#99-#106, 6 dic 2026). El monolito ya no existe: Gateway, Usuarios, Catálogo, Préstamos e Importación, cada uno con su esquema, su rol y su Flyway (ver §11.5). Las secciones 2 y 10 describen el punto de partida y cómo se hizo la separación.

## 1. Resumen de la decisión

| Pregunta | Decisión |
|---|---|
| Servicios | **Gateway**, **Usuarios**, **Catálogo**, **Préstamos**, **Importación** |
| Persistencia | Un contenedor PostgreSQL 17 con **una sola base de datos `biblioteca` y un esquema por servicio** (`usuarios`, `catalogo`, `prestamos`, `importacion`). Cada servicio tiene su propio rol, con privilegios solo sobre su esquema, y su propio historial de Flyway. Ningún servicio lee tablas de otro. |
| Asignación atómica de ejemplares | **Préstamos es la autoridad de la disponibilidad.** Guarda su propia copia de los ejemplares (`ejemplares_circulacion`) y hace préstamo, devolución, renovación y FIFO en **una transacción local**, igual que hoy. |
| Sincronización con Catálogo | Catálogo da de alta y retira ejemplares llamando a Préstamos (PUT idempotente). Préstamos devuelve el estado PRESTADO/DISPONIBLE a Catálogo con un **outbox** en su base de datos y un envío programado. |
| Autenticación | Usuarios emite un **JWT en cookie HttpOnly**. Gateway y servicios lo validan con un módulo común. Las llamadas internas usan `/internal/**` con un token compartido y el Gateway las bloquea desde fuera. |
| Comunicación | REST síncrono con `RestClient` y timeouts cortos. Ningún broker de mensajes. |
| Contenedores | Un contenedor por servicio más Postgres y frontend, en la red `biblioteca-net`. Solo se publican el Gateway (8080) y el frontend (5173). Ver sección 11. |
| Datos comunes del equipo | Datos reproducibles desde el repositorio: Flyway para esquema y datos de prueba, importación automática de los 100 000 libros desde el zip versionado. Base de datos en la nube solo como entorno de demo opcional. Ver sección 12. |
| Plan B (mitad de sprint) | Catálogo y Préstamos comparten un esquema (`circulacion`). El código sigue separado en dos servicios. |

Se descartan dos alternativas (sección 5): fusionar Catálogo y Préstamos en un solo servicio desde el principio, y una saga de reserva con compensación entre los dos servicios.

## 2. Estado de partida (monolito, antes de #99)

Paquetes de `backend/src/main/java/com/biblioteca/backend/`:

```mermaid
graph LR
  auth --> usuario
  espera --> catalogo
  espera --> usuario
  prestamo --> catalogo
  prestamo --> espera
  prestamo --> usuario
  catalogo --> prestamo
```

Acoplamientos que hay que romper:

| Origen | Destino | Uso | Qué pasa en la nueva arquitectura |
|---|---|---|---|
| `prestamo.PrestamoService` | `catalogo.LibroRepository`, `EjemplarRepository` | Bloquear libro, elegir el primer ejemplar libre, marcarlo PRESTADO | Se resuelve en local con `ejemplares_circulacion` (sección 4) |
| `prestamo.PrestamoService` | `usuario.UsuarioRepository` | Bloquear al estudiante, comprobar activo y rol (FIFO) | Llamada a Usuarios (`/internal/usuarios/estado`). El bloqueo global ya serializa al usuario |
| `prestamo.PrestamoService` | `espera.SolicitudEsperaRepository` | Bloqueo `coordinacion_prestamos`, cola FIFO | `espera` se integra en el servicio de Préstamos |
| `prestamo.Prestamo` (JPA) | `catalogo.Ejemplar`, `usuario.Usuario` | `@ManyToOne` | Pasan a ser `ejemplarId` (FK local a `ejemplares_circulacion`) y `usuarioId` (sin FK) |
| `prestamo.PrestamoRepository.listarPropios` | `Libro.titulo` | JOIN para «Mis préstamos» | Préstamos pide los títulos a Catálogo en lote |
| `catalogo.EjemplarGestionService` | `prestamo.PrestamoRepository` | Estado de cada ejemplar y prohibir retirar con préstamo activo | Estado: réplica local en `ejemplares.estado`. Retirada: Catálogo pregunta a Préstamos |
| `catalogo.LibroSpecifications` (vista DISPONIBLES) | `prestamo.Prestamo` | Subconsulta de préstamos activos | Se usa solo `ejemplares.estado`, que mantiene Préstamos |
| `espera.SolicitudEspera` | `catalogo.Libro`, `usuario.Usuario` | `@ManyToOne` | `libroId`, `usuarioId` sin FK |
| `auth` | `usuario` | Login y registro | Mismo servicio (Usuarios) |

Concurrencia actual (`docs/asignacion-fifo.md`): toda operación de préstamo, devolución, renovación o alta en espera bloquea primero `coordinacion_prestamos` (id=1) con `SELECT ... FOR UPDATE`, después usuario y libro. El índice único parcial `uq_prestamos_ejemplar_activo` (V10) impide dos préstamos activos del mismo ejemplar.

## 3. Servicios y propiedad de los datos

```mermaid
graph TD
  FE[Frontend React] -->|/api/**| GW[Gateway :8080]
  GW --> US[Usuarios :8081]
  GW --> CA[Catálogo :8082]
  GW --> PR[Préstamos :8083]
  GW --> IM[Importación :8084]
  PR -->|estado usuarios| US
  PR -->|títulos en lote, lectura| CA
  PR -.->|outbox: estado ejemplares| CA
  CA -->|alta/retirada ejemplar y libro| PR
  IM -->|lotes de libros| CA
  subgraph BD["PostgreSQL: base biblioteca"]
    DBU[(esquema usuarios)]
    DBC[(esquema catalogo)]
    DBP[(esquema prestamos)]
    DBI[(esquema importacion)]
  end
  US --- DBU
  CA --- DBC
  PR --- DBP
  IM --- DBI
```

Línea continua: llamada síncrona. Línea discontinua: envío asíncrono desde el outbox.

**Una base, un esquema por servicio.** Todos los servicios usan la misma base `biblioteca`, pero cada uno se conecta con su propio rol (`usuarios_user`, `catalogo_user`, `prestamos_user`, `importacion_user`), que es dueño de su esquema y no tiene `USAGE` sobre los demás. Así PostgreSQL impide que un servicio lea o escriba las tablas de otro, igual que con bases separadas, pero con un solo contenedor, una sola copia de seguridad y menos memoria en los portátiles y en CI. Cada servicio lleva su propio historial de Flyway dentro de su esquema (`spring.flyway.schemas`, `spring.flyway.default-schema` y `spring.jpa.properties.hibernate.default_schema` apuntando a él). El script `docker/postgres/init/01-esquemas-y-roles.sh` crea esquemas y roles la primera vez que se crea el volumen.

| Servicio | Paquetes actuales | Tablas que posee | Historias del sprint |
|---|---|---|---|
| **Gateway** | `config` (CORS, parte de seguridad) | ninguna | todas (enrutado) |
| **Usuarios** | `auth`, `usuario` | `usuarios` | US14 (búsqueda de estudiantes), US17 |
| **Catálogo** | `catalogo` | `libros`, `materias`, `libro_materias`, `ejemplares` (con `estado` como réplica de lectura) | — |
| **Préstamos** | `prestamo`, `espera` | `ejemplares_circulacion`, `prestamos`, `solicitudes_espera`, `coordinacion_prestamos`, `outbox_ejemplares`; nuevas: `configuracion_prestamos` (US18), `avisos` (US15) | US13, US14, US15, US16, US18 |
| **Importación** | `scripts/` (Python + COPY) | `importaciones` (trabajos, filas, errores) | — |

Reglas:

- Un servicio solo escribe y lee su esquema. Las referencias a otro servicio son IDs sin clave foránea (`prestamos.usuario_id`, `solicitudes_espera.libro_id`).
- Se valida que el ID existe en el momento de escribir, llamando al servicio dueño.
- La única FK que cruza tablas del dominio de Préstamos es `prestamos.ejemplar_id → ejemplares_circulacion.ejemplar_id`, que es local.

## 4. Asignación atómica de ejemplares y FIFO (#98)

### 4.1 Idea

El problema de partir el monolito es que la transacción actual bloquea coordinación, usuario, libro y ejemplar a la vez. Si el ejemplar se queda en Catálogo, un préstamo pasa a necesitar dos bases de datos y hace falta una saga.

La propuesta separa los dos significados de «ejemplar»:

- **Ficha del ejemplar** (código, libro, activo): la gestiona el bibliotecario en **Catálogo**.
- **Circulación del ejemplar** (prestable, prestado, retirado): la decide **Préstamos**, que guarda una fila por ejemplar en `ejemplares_circulacion`.

Así préstamo, devolución, renovación, alta en espera y asignación FIFO siguen siendo **una sola transacción local en el esquema `prestamos`**, con el mismo bloqueo `coordinacion_prestamos` y el mismo índice V10. Los tests de concurrencia actuales (`AsignacionFifoIntegrationTests` y similares) se mueven casi sin cambios.

Las escrituras que cruzan servicios son raras (alta o retirada de un ejemplar o libro, por un bibliotecario) y se hacen con PUT idempotentes.

### 4.2 Tablas del esquema `prestamos`

```sql
CREATE TABLE ejemplares_circulacion (
    ejemplar_id    BIGINT PRIMARY KEY,          -- mismo id que catalogo.ejemplares
    libro_id       BIGINT NOT NULL,
    activo         BOOLEAN NOT NULL DEFAULT TRUE,
    libro_retirado BOOLEAN NOT NULL DEFAULT FALSE,
    estado         VARCHAR(20) NOT NULL DEFAULT 'DISPONIBLE'
                   CHECK (estado IN ('DISPONIBLE','PRESTADO')),
    version        BIGINT NOT NULL DEFAULT 0    -- crece en cada cambio de estado
);
CREATE INDEX idx_ejcirc_libro ON ejemplares_circulacion (libro_id, activo, estado);

-- prestamos.ejemplar_id REFERENCES ejemplares_circulacion(ejemplar_id)
-- prestamos.usuario_id y solicitudes_espera.(libro_id, usuario_id) sin FK
-- uq_prestamos_ejemplar_activo (V10) y coordinacion_prestamos (V13) se mantienen

CREATE TABLE outbox_ejemplares (
    ejemplar_id BIGINT PRIMARY KEY,   -- un solo aviso pendiente por ejemplar
    libro_id    BIGINT NOT NULL,
    estado      VARCHAR(20) NOT NULL,
    version     BIGINT NOT NULL,
    creado_en   TIMESTAMP NOT NULL DEFAULT now()
);
```

### 4.3 Préstamo (`POST /api/prestamos`)

```mermaid
sequenceDiagram
  participant FE as Frontend
  participant GW as Gateway
  participant PR as Préstamos
  participant US as Usuarios
  FE->>GW: POST /api/prestamos {libroId} (cookie JWT)
  GW->>PR: reenvía con JWT
  PR->>US: GET /internal/usuarios/{id}/estado
  US-->>PR: {activo, rol}
  Note over PR: BEGIN<br/>FOR UPDATE coordinacion_prestamos<br/>vencidos / límite 5 (local)<br/>primer ejemplar_circulacion DISPONIBLE, activo, libro no retirado<br/>INSERT prestamo, ejemplar PRESTADO<br/>UPSERT outbox_ejemplares<br/>COMMIT
  PR-->>FE: 201 PrestamoResponse
```

1. Antes de abrir la transacción se pide a Usuarios el estado del estudiante. Si Usuarios no responde: **503** y no se cambia nada (se falla en cerrado).
2. Dentro de la transacción todo es local: bloqueo global, reglas de vencidos y límite de 5, elección del ejemplar, inserción del préstamo y fila en el outbox.
3. El índice V10 sigue siendo la red de seguridad.

La comprobación de que el libro existe ya no necesita Catálogo: si no hay ninguna fila en `ejemplares_circulacion` para ese `libro_id`, la respuesta es la misma que hoy cuando no hay ejemplares (o 404 si el equipo prefiere distinguirlo, consultando Catálogo antes de abrir la transacción).

### 4.4 Devolución y FIFO (`POST /api/prestamos/{id}/devolucion`)

1. `BEGIN`, bloqueo `coordinacion_prestamos`, préstamo → DEVUELTO, ejemplar → DISPONIBLE, `flush`.
2. Se leen las solicitudes PENDIENTES del libro en orden (`fecha_solicitud`, `id`).
3. Se pide a Usuarios el estado de esos estudiantes **en una sola llamada** (`POST /internal/usuarios/estado {ids}`). Los vencidos y el límite de 5 se calculan en local.
4. Primer estudiante elegible: préstamo de 30 días, solicitud ASIGNADA, ejemplar PRESTADO.
5. Fila en el outbox y `COMMIT`.

Si Usuarios no responde, la devolución se revierte entera y devuelve 503. Se prefiere esto a dejar el ejemplar DISPONIBLE con cola pendiente, porque rompería el orden FIFO y obligaría a un proceso de reasignación. La llamada se hace con el bloqueo tomado, así que lleva un timeout corto (2 s) y es un único lote.

Renovación y alta en espera funcionan igual: todo local salvo el estado del usuario.

### 4.5 Alta y retirada de ejemplares y libros (Catálogo → Préstamos)

| Operación en Catálogo | Llamada a Préstamos | Respuesta |
|---|---|---|
| Crear ejemplar | `PUT /internal/circulacion/ejemplares/{id}` `{libroId, activo:true}` | 200 (upsert idempotente) |
| Reactivar ejemplar | mismo PUT con `activo:true` | 200 |
| Retirar ejemplar | `POST /internal/circulacion/ejemplares/{id}/retirada` | 200, o **409** si tiene préstamo activo |
| Retirar libro | `POST /internal/circulacion/libros/{id}/retirada` | 200 (marca `libro_retirado` en sus ejemplares) |

Orden dentro de Catálogo: se abre la transacción local, se hace el cambio, se llama a Préstamos y, si responde bien, se hace `COMMIT`. Si Préstamos responde 409 o no responde, se revierte y el bibliotecario ve el error (409 ya existe hoy como `EjemplarConPrestamoActivoException`).

Caso raro: Préstamos acepta y el `COMMIT` de Catálogo falla. Como las llamadas son idempotentes, basta con reintentar la operación. Además se añade `POST /internal/circulacion/sincronizacion` (solo bibliotecario/admin o al arrancar) que recibe la lista completa `{ejemplarId, libroId, activo, libroRetirado}` de Catálogo y corrige diferencias. Sirve también para la carga inicial de los 100 000 libros.

### 4.6 Estado PRESTADO/DISPONIBLE hacia Catálogo (outbox)

Catálogo necesita el estado para la vista DISPONIBLES del buscador y para la lista de ejemplares del bibliotecario. Pedirlo a Préstamos en cada búsqueda paginada sobre 100 000 libros no escala, así que Catálogo guarda una **réplica de lectura** en la columna `ejemplares.estado`, que ya existe.

1. Cada transacción de Préstamos que cambia un ejemplar hace `UPSERT outbox_ejemplares` en la misma transacción (es atómico con el préstamo).
2. Un `@Scheduled` cada 2 s lee el outbox, llama a `PUT /internal/ejemplares/estado` de Catálogo con un lote `[{ejemplarId, estado, version}]` y borra lo enviado.
3. Catálogo solo aplica un cambio si `version` es mayor que la guardada, así que los reintentos y los mensajes desordenados no hacen daño.

Consecuencia: la vista DISPONIBLES puede ir hasta unos segundos por detrás. Es aceptable porque solo filtra el buscador. Quien decide si se puede prestar es siempre Préstamos. `LibroSpecifications` pierde la subconsulta a `Prestamo` y usa solo `ejemplares.estado`.

### 4.7 Invariantes y cómo se prueban

| Invariante | Dónde se garantiza | Test |
|---|---|---|
| Un ejemplar, como mucho un préstamo activo | Índice V10 en el esquema `prestamos` | Testcontainers, préstamos concurrentes (se reutiliza) |
| Máx. 5 activos, sin vencidos | Transacción local con bloqueo global | Tests actuales movidos a `prestamos-service` |
| FIFO por `fecha_solicitud, id` | Transacción local | `AsignacionFifoIntegrationTests` movido; Usuarios simulado con WireMock |
| No se retira un ejemplar prestado | Préstamos responde 409 | Test de contrato Catálogo ↔ Préstamos |
| Catálogo converge al estado real | Outbox + `version` | Test: cambios desordenados y reintentos |
| Fallo de Usuarios no deja estados a medias | 503 antes o rollback dentro | Test con WireMock caído / lento |

## 5. Alternativas descartadas

**A. Catálogo y Préstamos en un solo servicio y una base de datos.** Es lo más rápido y seguro, pero deja solo tres servicios reales y el objetivo del sprint pide separar la persistencia. Se queda como plan B (sección 9), en una versión más suave.

**B. Ejemplares solo en Catálogo con reserva y compensación (saga).** Préstamos pediría `POST /internal/ejemplares/reservas` con clave de idempotencia, Catálogo marcaría RESERVADO con `FOR UPDATE SKIP LOCKED`, y Préstamos confirmaría o liberaría. Es el ejemplo «de libro», pero obliga a gestionar reservas caducadas, timeouts entre servicios dentro de cada préstamo, la devolución con FIFO repartida entre dos bases de datos y tests de concurrencia distribuidos. Con un sprint y cuatro personas, el riesgo es demasiado alto y las ventajas no se notan en este dominio.

La opción elegida obtiene la separación de datos de B con la seguridad transaccional de A, a cambio de una réplica de datos de referencia (ejemplares) que solo cambia cuando un bibliotecario edita el catálogo.

## 6. Contratos REST

### 6.1 API pública (a través del Gateway, sin cambios para el frontend)

El frontend sigue llamando a `/api/**` en el puerto 8080. Las rutas actuales se mantienen:

| Ruta | Servicio |
|---|---|
| `/api/auth/**` (`csrf`, `login`, `me`, `logout`, `register`) | Usuarios |
| `/api/usuarios/**` (nuevo: US14 búsqueda, US17 administración) | Usuarios |
| `/api/libros/**`, incluido `/api/libros/{id}/ejemplares/**` | Catálogo |
| `/api/prestamos/**`, `/api/espera/**` | Préstamos |
| `GET /api/prestamos` (US13: supervisión, solo LIBRARIAN y ADMIN; [contrato](contrato-prestamos.md#supervisión-de-préstamos-us13-138)) | Préstamos |
| `/api/admin/espera/**` (US14), `/api/admin/estadisticas/**` (US16), `/api/admin/configuracion-prestamos` (US18), `/api/avisos/**` (US15) | Préstamos |
| `/api/importaciones/**` | Importación |
| `/api/health` | Gateway (agrega `/actuator/health` de cada servicio) |
| `/internal/**` | **Bloqueado** en el Gateway (404) |

Cada servicio publica su OpenAPI en `/v3/api-docs`. El Gateway expone Swagger UI con los cinco documentos.

### 6.2 API interna

Todas bajo `/internal/**`, con cabecera `X-Internal-Token` (secreto compartido por variable de entorno) y solo accesibles en la red de Docker.

**Usuarios**

| Método y ruta | Cuerpo / respuesta | Lo usa |
|---|---|---|
| `GET /internal/usuarios/{id}/estado` | → `{id, activo, rol}` | Préstamos (préstamo, renovación, espera) |
| `POST /internal/usuarios/estado` | `{ids:[…]}` → `[{id, activo, rol}]` | Préstamos (FIFO) |
| `POST /internal/usuarios/resumen` | `{ids:[…]}` → `[{id, nombre, email}]` | Préstamos (US13, US14) |

**Catálogo**

| Método y ruta | Cuerpo / respuesta | Lo usa |
|---|---|---|
| `POST /internal/libros/resumen` | `{ids:[…]}` → `[{id, titulo, autor, isbn}]` | Préstamos (Mis préstamos, US13, US16) |
| `PUT /internal/ejemplares/estado` | `[{ejemplarId, estado, version}]` → 204 | Préstamos (outbox) |
| `POST /internal/libros/lote` | `[{isbn, titulo, autor, …}]` → `{insertados, actualizados, errores}` (upsert por ISBN) | Importación |
| `GET /internal/circulacion/snapshot` | → `[{ejemplarId, libroId, activo, libroRetirado}]` | Sincronización inicial |

**Préstamos**

| Método y ruta | Cuerpo / respuesta | Lo usa |
|---|---|---|
| `PUT /internal/circulacion/ejemplares/{id}` | `{libroId, activo}` → 200 | Catálogo |
| `POST /internal/circulacion/ejemplares/{id}/retirada` | → 200 / 409 `EJEMPLAR_CON_PRESTAMO_ACTIVO` | Catálogo |
| `POST /internal/circulacion/libros/{id}/retirada` | → 200 | Catálogo |
| `POST /internal/circulacion/sincronizacion` | lista completa → `{creados, actualizados}` | Arranque / administración |

### 6.3 Formato de error común

Todos los servicios usan `ProblemDetail` (RFC 9457) con un campo `codigo`, que conserva los códigos actuales (`LIMITE_RENOVACIONES`, `LISTA_ESPERA_PENDIENTE`, …). Cuando falla un servicio del que se depende: **503** con `codigo: SERVICIO_NO_DISPONIBLE` y el nombre del servicio.

## 7. Seguridad entre servicios

- **Login** en Usuarios: valida credenciales y devuelve una cookie `HttpOnly`, `SameSite=Lax` con un JWT firmado (HS256, secreto `JWT_SECRET`, caducidad 30 min, claims `sub`=id, `rol`, `nombre`). Sustituye a la sesión HTTP en memoria, que no se puede compartir entre servicios.
- **CSRF**: se mantiene el contrato actual del frontend (`GET /api/auth/csrf` con `headerName: X-CSRF-TOKEN`), pero con `CookieCsrfTokenRepository` (doble envío, sin estado), así que cualquier servicio puede validarlo.
- **Módulo `comun-seguridad`**: filtro que lee el JWT de la cookie, construye la autenticación y comprueba `X-Internal-Token` en `/internal/**`. Lo usan Gateway y los cuatro servicios. Los servicios validan el token por sí mismos, así que no dependen de cabeceras que se puedan falsificar.
- Los roles actuales (`STUDENT`/`ESTUDIANTE`, `LIBRARIAN`, `ADMIN`) se mantienen. Conviene unificar el nombre del rol estudiante durante la migración.

## 8. Fallos de comunicación (#105)

Valores reales (configurables con `servicios.<destino>.timeout-*`, `reintentos` y `reintento-espera-ms`). Solo se repiten llamadas idempotentes y solo ante fallos transitorios: error de red o timeout, 502, 503 y 504 (`comun-seguridad/.../http/FalloTransitorio`); un 4xx o un 500 nunca. Espera entre intentos ×2.

| Llamada | Timeout | Reintentos | ¿Idempotente? | Si falla |
|---|---|---|---|---|
| Gateway → cualquier servicio (proxy) | 2 s conexión, 10 s lectura (`GATEWAY_TIMEOUT_*`) | 0: no sabe si un préstamo o una devolución llegó a hacerse | — | 503 `SERVICIO_NO_DISPONIBLE` con `servicio` y `Retry-After: 5`; los 4xx/5xx que responde el servicio pasan tal cual |
| Préstamos → Usuarios `GET /internal/usuarios/{id}/estado` (préstamo, renovación, espera) | 1 s / 2 s | 1 (200 ms), antes de abrir la transacción | Sí (lectura) | 503, sin cambios (falla en cerrado) |
| Préstamos → Usuarios `POST /internal/usuarios/estado` (cola FIFO de la devolución) | 1 s / 2 s | 0: se hace con el bloqueo `coordinacion_prestamos` tomado; lo retiene como mucho 3 s | Sí, pero no se repite | 503 y se revierte la devolución entera |
| Préstamos → Catálogo `GET /internal/libros/{id}/resumen` | 1 s / 2 s | 1 (200 ms), sin bloqueo ni transacción | Sí | 503 |
| Préstamos → Catálogo `POST /internal/libros/resumen` (títulos) | 1 s / 2 s | 0: ya se degrada | Sí | Lista con `titulo: null` y `datosIncompletos: true` |
| Préstamos → Catálogo `PUT /internal/ejemplares/estado` (outbox) | 1 s / 2 s | El planificador lo repite cada 3 s (`outbox.intervalo`) | Sí (versión) | Los avisos esperan en el outbox |
| Catálogo → Préstamos `PUT /internal/ejemplares/{id}` y `/libros/{id}/retirada` | 1 s / 2 s | 1 (200 ms); cada intento toma y suelta el bloqueo en Préstamos | Sí | 503 y rollback en Catálogo; 409 sin reintento |
| Importación → Catálogo lote, recuento y sincronización | 1 s / 30 s (`IMPORTACION_TIMEOUT_LOTE`) | 2 (1 s y 2 s) | Sí (upsert) | La importación queda `FALLIDA` con el error |

`GET /api/health` del gateway responde siempre 200 con `estado` (`UP` o `DEGRADADO`) y `servicios` (`UP`/`DOWN` de cada uno, según su `/actuator/health`, 1 s como máximo en paralelo).

Herramientas: `RestClient` con interfaces `@HttpExchange` y `@Retryable` de Spring Framework 7 (`@EnableResilientMethods`). Sin Resilience4j ni broker. No hay `@ConcurrencyLimit`: los timeouts cortos y el pool de Tomcat ya limitan cuántas peticiones esperan a un servicio caído. Docker Compose usa `healthcheck` y `depends_on: condition: service_healthy`.

## 9. Plan B de mitad de sprint

Si en la revisión de mitad de sprint la sincronización Catálogo ↔ Préstamos no funciona:

- Catálogo y Préstamos usan el **mismo esquema** (`circulacion`), cada uno con su rol y su historial de Flyway (`flyway.table` distinta).
- Préstamos sigue usando `ejemplares_circulacion`, pero Catálogo lee el estado directamente de esa tabla (solo lectura) en lugar del outbox.
- Las llamadas `/internal/circulacion/**` se mantienen.
- Usuarios, Importación y el Gateway no cambian. La presentación lo explica como decisión consciente (diapositiva 8).

El diseño propuesto hace que el plan B cueste menos de un día, porque solo cambia la configuración y una consulta.

## 10. Cómo se separa el monolito (#99, #106)

### 10.1 De paquetes a módulos Maven

Hoy hay un solo proyecto (`backend/`) que genera un solo `.jar`. Pasa a ser un **proyecto Maven multi-módulo**: un pom padre y un módulo por servicio. Cada módulo genera su propio `.jar` ejecutable y su propia imagen Docker.

```
backend/
├── pom.xml                    pom padre (packaging pom): Java 21, Spring Boot 4.0.x,
│                              Spring Cloud 2025.1, versiones comunes, JaCoCo, Surefire
├── comun-seguridad/           librería (sin main): filtro JWT, token interno, ProblemDetail
├── gateway/                   Spring Cloud Gateway Server Web MVC
├── usuarios-service/
├── catalogo-service/
├── prestamos-service/
└── importacion-service/
```

Cada `*-service/` tiene la estructura de siempre (`src/main/java`, `src/main/resources/db/migration`, `src/test`, su `application.properties` y su `Dockerfile`). El paquete raíz pasa a ser `com.biblioteca.<servicio>`.

### 10.2 Qué código y qué tablas van a cada servicio

| Servicio | Código que se mueve desde el monolito | Código nuevo | Tablas (Flyway propio) |
|---|---|---|---|
| **Gateway** | parte de `config/SecurityConfig` (CORS, rutas públicas) | rutas, bloqueo de `/internal/**`, salud agregada | — |
| **Usuarios** | `auth/*`, `usuario/*`, `config/AuthenticationConfig` | emisión del JWT, endpoints `/internal/usuarios/*` | `usuarios` (V1 + V2 actuales) |
| **Catálogo** | `catalogo/*` | cliente a Préstamos (alta/retirada), `PUT /internal/ejemplares/estado`, `/internal/libros/lote` y `/resumen` | `libros`, `materias`, `libro_materias`, `ejemplares` (V3, V4, V5, V6, V7) |
| **Préstamos** | `prestamo/*`, `espera/*` | `ejemplares_circulacion`, outbox, clientes a Usuarios y Catálogo | `ejemplares_circulacion`, `prestamos` (V8, V9, V10, V11), `solicitudes_espera` (V12), `coordinacion_prestamos` (V13), `outbox_ejemplares` |
| **Importación** | lógica de `scripts/importar_catalogo_100k.sql` pasada a Java | trabajos de importación, cliente a Catálogo | `importaciones` |
| **comun-seguridad** | `auth/LibraryUserDetails` (roles) | `JwtCookieFilter`, `InternalTokenFilter`, `ErrorComun` | — |

Cambios de código inevitables al mover:

- `Prestamo` y `SolicitudEspera` dejan de tener `@ManyToOne Usuario/Libro/Ejemplar` y pasan a guardar `Long usuarioId`, `Long libroId`, `Long ejemplarId`.
- `PrestamoService` usa `EjemplarCirculacionRepository` en lugar de `EjemplarRepository` y `LibroRepository`, y `UsuariosClient` en lugar de `UsuarioRepository`.
- `EjemplarGestionService` usa `PrestamosClient` en lugar de `PrestamoRepository`.
- `LibroSpecifications` pierde la subconsulta a `Prestamo`.
- Los controladores leen el usuario del JWT (`@AuthenticationPrincipal`) igual que ahora; solo cambia de dónde sale.

### 10.3 Flyway por servicio

- Cada servicio tiene su esquema dentro de la base `biblioteca` y **empieza su historial en V1** (`flyway_schema_history` dentro de su esquema). Las migraciones actuales se consolidan en pocos scripts por servicio y se quitan las FK que cruzan servicios.
- Hecho para Usuarios (#101): `usuarios-service` tiene `V1__crear_usuarios.sql` (consolida V1 y V2 del monolito) en el esquema `usuarios` y los usuarios de ejemplo en `db/seed/R__usuarios_desarrollo.sql`, que solo se cargan con el perfil `dev`. El monolito añade `V14__desacoplar_usuarios` (migración Java, válida en H2 y PostgreSQL) que quita las FK de `prestamos` y `solicitudes_espera` hacia `usuarios`, pero **no borra la tabla** hasta haber copiado los datos.
- Hecho para Catálogo (#102), Importación (#104) y Préstamos (#103, #106). `prestamos-service` tiene un historial nuevo y consolidado: `V1__crear_prestamos.sql` con solo sus tablas (`ejemplares_circulacion`, `prestamos`, `solicitudes_espera`, `coordinacion_prestamos`, `outbox_ejemplares`) y V2 con el índice parcial `uq_prestamos_ejemplar_activo`. No se conservó V1-V16 del monolito porque el esquema es otro (`prestamos`, sin historial previo) y aquel historial arrastraba tablas de Usuarios y Catálogo; los datos antiguos se copian con scripts.
- El esquema de transición `monolito` (rol `monolito_user`) ya no se crea en instalaciones nuevas. En un volumen antiguo se vacía con los scripts de migración y se borra con `scripts/limpiar-esquema-monolito.ps1`, que se niega si queda alguna fila sin migrar.
- Las migraciones solo de PostgreSQL (trigramas en Catálogo, índice parcial en Préstamos) siguen en `db/vendor/postgresql` para que los tests con H2 funcionen.
- Paso de los datos que ya existen: scripts de un solo uso que copian cada tabla de la base del monolito al esquema de su servicio conservando los ids. Para Usuarios ya existen `scripts/migrar-usuarios.ps1` (entre contenedores: `\copy` a CSV, `docker cp` e `INSERT ... ON CONFLICT DO NOTHING`, y recoloca la secuencia) y `scripts/migrar-usuarios.sql` (cuando las dos tablas están en la misma base). Después rellena `ejemplares_circulacion` desde `ejemplares` con la sincronización del punto 4.5.

## 11. Contenedores y cómo se conectan

### 11.1 Un contenedor por pieza

| Contenedor (nombre DNS en Compose) | Imagen | Puerto interno | Publicado en el host |
|---|---|---|---|
| `postgres` | `postgres:17` | 5432 | no (consultas con `docker exec … psql`; el bloque `ports` está comentado por si hace falta una herramienta externa) |
| `usuarios` | construida desde `backend/usuarios-service` | 8081 | no |
| `catalogo` | `backend/catalogo-service` | 8082 | no |
| `prestamos` | `backend/prestamos-service` | 8083 | no |
| `importacion` | `backend/importacion-service` | 8084 | no |
| `gateway` | `backend/gateway` | 8080 | **`8080`** |
| `frontend` | `frontend/` (Nginx sin root con el `dist` de Vite) | 8080 | **`5173`** |
| `catalogo-seed` | `postgres:17` (se ejecuta una vez y termina) | — | — |

Solo el Gateway y el frontend son accesibles desde fuera. Los servicios únicamente se ven entre sí dentro de la red `biblioteca-net`, que es la primera barrera para `/internal/**`.

### 11.2 Dockerfile de cada servicio

Todos los servicios usan el mismo Dockerfile de dos etapas (cambia solo el módulo):

```dockerfile
# backend/prestamos-service/Dockerfile  (se construye con contexto backend/)
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY . .
RUN mvn -q -pl prestamos-service -am package -DskipTests

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /src/prestamos-service/target/*.jar app.jar
EXPOSE 8083
HEALTHCHECK --interval=10s --timeout=3s --retries=12 \
  CMD curl -fs http://localhost:8083/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
```

`-pl prestamos-service -am` compila el servicio y `comun-seguridad`, nada más. Los tests no se ejecutan aquí porque ya los ejecuta CI.

### 11.3 `compose.yml` (esquema)

> **Implementado (#100-#106):** `compose.microservicios.yml` con `postgres` (base `biblioteca`), `esquemas` (script de esquemas y roles en cada arranque), `usuarios` (8081), `catalogo` (8082), `prestamos` (8083), `importacion` (8084) `gateway` (8080) y `frontend` (#111/#112, publicado en `127.0.0.1:5173`). Solo el gateway y el frontend publican puerto, ambos en `127.0.0.1`; PostgreSQL no (#112). `compose.yml` solo levanta la base clásica `biblioteca_db`, origen posible de los scripts de migración. Las imágenes se construyen con un único `backend/Dockerfile` parametrizado (`--build-arg MODULO=...`). El esquema de abajo es el destino final, con los cuatro servicios.

```yaml
services:
  postgres:
    image: postgres:17
    environment:
      POSTGRES_DB: biblioteca
      POSTGRES_PASSWORD: ${POSTGRES_ADMIN_PASSWORD:?}
      USUARIOS_DB_PASSWORD: ${USUARIOS_DB_PASSWORD:?}
      CATALOGO_DB_PASSWORD: ${CATALOGO_DB_PASSWORD:?}
      PRESTAMOS_DB_PASSWORD: ${PRESTAMOS_DB_PASSWORD:?}
      IMPORTACION_DB_PASSWORD: ${IMPORTACION_DB_PASSWORD:?}
    volumes:
      - pgdata:/var/lib/postgresql/data
      - ./docker/postgres/init:/docker-entrypoint-initdb.d:ro   # crea los esquemas y un rol por servicio
    # sin ports: solo accesible desde la red interna
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U postgres"]
      interval: 5s
      retries: 10
    networks: [biblioteca-net]

  usuarios:
    build: { context: ./backend, dockerfile: usuarios-service/Dockerfile }
    environment:
      SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/biblioteca   # esquema usuarios (hibernate.default_schema + flyway.schemas)
      SPRING_DATASOURCE_USERNAME: usuarios_user
      SPRING_DATASOURCE_PASSWORD: ${USUARIOS_DB_PASSWORD}
      JWT_SECRET: ${JWT_SECRET:?}
      INTERNAL_TOKEN: ${INTERNAL_TOKEN:?}
    depends_on: { postgres: { condition: service_healthy } }
    networks: [biblioteca-net]

  catalogo:
    build: { context: ./backend, dockerfile: catalogo-service/Dockerfile }
    environment:
      SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/biblioteca   # esquema catalogo (hibernate.default_schema + flyway.schemas)
      SPRING_DATASOURCE_USERNAME: catalogo_user
      SPRING_DATASOURCE_PASSWORD: ${CATALOGO_DB_PASSWORD}
      JWT_SECRET: ${JWT_SECRET}
      INTERNAL_TOKEN: ${INTERNAL_TOKEN}
      SERVICIOS_PRESTAMOS_URL: http://prestamos:8083
    depends_on: { postgres: { condition: service_healthy } }
    networks: [biblioteca-net]

  prestamos:
    build: { context: ./backend, dockerfile: prestamos-service/Dockerfile }
    environment:
      SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/biblioteca   # esquema prestamos (hibernate.default_schema + flyway.schemas)
      SPRING_DATASOURCE_USERNAME: prestamos_user
      SPRING_DATASOURCE_PASSWORD: ${PRESTAMOS_DB_PASSWORD}
      JWT_SECRET: ${JWT_SECRET}
      INTERNAL_TOKEN: ${INTERNAL_TOKEN}
      SERVICIOS_USUARIOS_URL: http://usuarios:8081
      SERVICIOS_CATALOGO_URL: http://catalogo:8082
    depends_on: { postgres: { condition: service_healthy } }
    networks: [biblioteca-net]

  importacion:
    build: { context: ./backend, dockerfile: importacion-service/Dockerfile }
    environment:
      SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/biblioteca   # esquema importacion (hibernate.default_schema + flyway.schemas)
      SPRING_DATASOURCE_USERNAME: importacion_user
      SPRING_DATASOURCE_PASSWORD: ${IMPORTACION_DB_PASSWORD}
      JWT_SECRET: ${JWT_SECRET}
      INTERNAL_TOKEN: ${INTERNAL_TOKEN}
      SERVICIOS_CATALOGO_URL: http://catalogo:8082
    depends_on: { catalogo: { condition: service_healthy } }
    networks: [biblioteca-net]

  gateway:
    build: { context: ./backend, dockerfile: gateway/Dockerfile }
    environment:
      JWT_SECRET: ${JWT_SECRET}
      SERVICIOS_USUARIOS_URL: http://usuarios:8081
      SERVICIOS_CATALOGO_URL: http://catalogo:8082
      SERVICIOS_PRESTAMOS_URL: http://prestamos:8083
      SERVICIOS_IMPORTACION_URL: http://importacion:8084
    ports: ["8080:8080"]
    depends_on:
      usuarios: { condition: service_healthy }
      catalogo: { condition: service_healthy }
      prestamos: { condition: service_healthy }
    networks: [biblioteca-net]

  frontend:
    build: ./frontend            # nginx: sirve dist/ y hace proxy de /api a http://gateway:8080
    ports: ["127.0.0.1:5173:8080"]
    depends_on: [gateway]
    networks: [biblioteca-net]

  catalogo-seed:                 # ver sección 12
    image: postgres:17
    profiles: ["seed"]
    # descomprime catalogo/catalogo_100k.zip y ejecuta la importación si faltan libros

networks:
  biblioteca-net:
volumes:
  pgdata:
```

Orden de arranque: `postgres` (sano) → `usuarios`, `catalogo`, `prestamos` en paralelo → `importacion` y `gateway` cuando están sanos → `frontend`. Catálogo y Préstamos se llaman entre sí, pero solo al atender peticiones, así que no necesitan esperarse para arrancar. Si uno no está listo, la llamada da 503 o el outbox reintenta.

Las variables (`JWT_SECRET`, `INTERNAL_TOKEN`, contraseñas) van en un `.env` que **no se sube** (ya está en `.gitignore`). Se sube un `.env.example` con todos los nombres.

`docker/postgres/init/01-esquemas-y-roles.sh` crea en la base `biblioteca` los esquemas `usuarios`, `catalogo`, `prestamos` e `importacion` y un rol dueño de cada uno, sin acceso a los demás. Todas las contraseñas son obligatorias. Postgres lo ejecuta al crear el volumen y el servicio `esquemas` en cada arranque (es idempotente).

### 11.4 Cómo se conectan

**Frontend → Gateway.** El navegador solo habla con `http://localhost:5173` (Nginx), que reenvía `/api/**` al Gateway. En desarrollo con `npm run dev`, el proxy de Vite sigue apuntando a `http://localhost:8080`, que ahora es el Gateway. El frontend no cambia de URL.

**Gateway → servicios.** Implementado ahora en `gateway/.../RutasGateway.java` (Spring Cloud Gateway Server Web MVC, rutas en Java): `/internal/**` → 404, `GET /api/health` propio, `/api/auth/**` y `/api/usuarios/**` → Usuarios, `/api/libros/**` y `/api/materias/**` → Catálogo, `/api/prestamos/**`, `/api/espera/**`, `/v3/api-docs` y Swagger → Préstamos (`SERVICIOS_PRESTAMOS_URL`), `/api/importaciones/**` → Importación y cualquier otra ruta de `/api/**` → 404 del gateway (no hay destino por defecto). Equivale a:

```yaml
spring.cloud.gateway.server.webmvc.routes:
  - id: usuarios
    uri: ${SERVICIOS_USUARIOS_URL}
    predicates: [ "Path=/api/auth/**,/api/usuarios/**" ]
  - id: catalogo
    uri: ${SERVICIOS_CATALOGO_URL}
    predicates: [ "Path=/api/libros/**" ]
  - id: prestamos
    uri: ${SERVICIOS_PRESTAMOS_URL}
    predicates: [ "Path=/api/prestamos/**,/api/espera/**,/api/admin/**,/api/avisos/**" ]
  - id: importacion
    uri: ${SERVICIOS_IMPORTACION_URL}
    predicates: [ "Path=/api/importaciones/**" ]
```

(US17 vivirá en Usuarios bajo `/api/usuarios/admin/**` para no chocar con `/api/admin/**` de Préstamos.) El Gateway pasa la cookie del JWT y la cabecera `X-CSRF-TOKEN` sin tocarlas y responde 404 a cualquier `/internal/**`.

**Servicio → servicio.** Cada servicio llama a los otros por su nombre DNS de Compose (`http://usuarios:8081`, `http://catalogo:8082`, `http://prestamos:8083`), leído de una variable de entorno, nunca escrito en el código:

```java
@HttpExchange("/internal/usuarios")
public interface UsuariosClient {
    @GetExchange("/{id}/estado")   EstadoUsuario estado(@PathVariable long id);
    @PostExchange("/estado")       List<EstadoUsuario> estados(@RequestBody IdsRequest ids);
}
```

Un `@Configuration` crea estos clientes con `RestClient` usando `SERVICIOS_USUARIOS_URL`, timeouts (1 s conexión, 2 s lectura, sección 8) y un interceptor que añade `X-Internal-Token: ${INTERNAL_TOKEN}`. En los tests, la URL apunta a WireMock.

**Ejecutar un servicio desde el IDE.** Un `compose.dev.yml` publica `127.0.0.1:8081-8084`. Así se puede levantar todo con Docker menos el servicio en el que se trabaja, que se arranca desde el IDE con el perfil `local` (URLs `http://localhost:808x`).

### 11.5 Cómo arrancar el estado actual (#100-#106)

Estado implementado: Gateway, Usuarios, Catálogo (#102), **Préstamos (#103)** e Importación (#104). El monolito ya
no existe: préstamos, lista de espera y circulación de copias (`ejemplares_circulacion` + outbox) están en
`prestamos-service`, con su esquema `prestamos` y su Flyway consolidado (#106).

| Pieza | Puerto | Esquema / rol | Rutas públicas (Gateway) |
|---|---|---|---|
| gateway | 8080 (único publicado) | — | `/internal/**` y `/api/**` sin destino → 404 |
| usuarios-service | 8081 | `usuarios` / `usuarios_user` | `/api/auth/**`, `/api/usuarios/**` |
| catalogo-service | 8082 | `catalogo` / `catalogo_user` | `/api/libros/**` (categorías y ejemplares incluidos), `/api/materias/**` |
| prestamos-service | 8083 | `prestamos` / `prestamos_user` | `/api/prestamos/**`, `/api/espera/**`, Swagger |
| importacion-service | 8084 | `importacion` / `importacion_user` | `/api/importaciones/**` (bibliotecario o administrador) |

Llamadas internas (`X-Internal-Token`, conexión 1 s, lectura 2 s, 503 `SERVICIO_NO_DISPONIBLE` si fallan):
Catálogo → Préstamos `PUT /internal/ejemplares/{id}` y `PUT /internal/libros/{id}/retirada`; Préstamos →
Catálogo `POST /internal/libros/resumen` (títulos; si Catálogo cae se devuelven con `datosIncompletos`) y
`PUT /internal/ejemplares/estado` (outbox); Importación → Catálogo `POST /internal/importacion/lotes`
(lectura de hasta 30 s por lote, `IMPORTACION_TIMEOUT_LOTE`), `GET /internal/importacion/recuento` y
`POST /internal/importacion/sincronizacion`.

Con Docker (todo en contenedores, gateway en `http://localhost:8080`):

```powershell
docker compose -f compose.microservicios.yml up --build
```

Necesita en `.env` `JWT_SECRET`, `INTERNAL_TOKEN`, `POSTGRES_ADMIN_PASSWORD`, `USUARIOS_DB_PASSWORD`,
`CATALOGO_DB_PASSWORD`, `PRESTAMOS_DB_PASSWORD` e `IMPORTACION_DB_PASSWORD` (ver `.env.example`). El
servicio de un solo uso `esquemas` vuelve a aplicar el script de esquemas y roles en cada arranque, así que
un volumen creado antes se corrige sin borrar datos. Usuarios, Catálogo y Préstamos arrancan con el perfil
`dev` (datos de ejemplo); se cambia con `USUARIOS_PERFIL`, `CATALOGO_PERFIL` y `PRESTAMOS_PERFIL`.

Catálogo de 100 000 libros: `IMPORTACION_AUTO=true` lo importa al arrancar si Catálogo tiene menos de
`IMPORTACION_LIBROS_ESPERADOS`, o un bibliotecario lanza `POST /api/importaciones` (202 + `Location`) y
consulta `GET /api/importaciones/{id}`. Lee `catalogo/catalogo_100k.zip` (montado en `/datos`), valida el CSV
como el antiguo script SQL y envía lotes de `IMPORTACION_TAMANO_LOTE` libros; es idempotente.

Datos de una instalación anterior, en este orden (todos idempotentes y conservando los ids):

1. `scripts/migrar-usuarios.ps1`, solo si los datos vienen de la base clásica `biblioteca_db`.
2. `scripts/migrar-prestamos.ps1`: circulación, préstamos, solicitudes de espera y avisos pendientes del
   outbox al esquema `prestamos`, y reajusta las secuencias. Origen por defecto: el esquema `monolito` de un
   volumen anterior a #103; con `-Origen`/`-OrigenBase`/`-OrigenEsquema`, la base clásica.
3. `scripts/migrar-catalogo.ps1`: libros, ejemplares y materias al esquema `catalogo`.
4. `scripts/limpiar-esquema-monolito.ps1` comprueba que no queda nada sin copiar; con `-Confirmar` borra el
   esquema `monolito` y el rol `monolito_user` (irreversible).

Sin Docker para los servicios (PostgreSQL con la base `biblioteca` ya inicializada por el script), desde
`backend`, cada uno en su terminal y con las mismas variables `JWT_SECRET` e `INTERNAL_TOKEN`:

```powershell
.\mvnw.cmd -pl usuarios-service -am spring-boot:run     # 8081 (USUARIOS_DB_PASSWORD; perfil dev opcional)
.\mvnw.cmd -pl catalogo-service -am spring-boot:run     # 8082 (CATALOGO_DB_PASSWORD; perfil dev opcional)
.\mvnw.cmd -pl prestamos-service -am spring-boot:run    # 8083 (PRESTAMOS_DB_PASSWORD; perfil dev opcional)
.\mvnw.cmd -pl importacion-service -am spring-boot:run  # 8084 (IMPORTACION_DB_PASSWORD)
.\mvnw.cmd -pl gateway spring-boot:run                  # 8080
```

El frontend (`npm run dev`) no cambia: su proxy sigue apuntando a `http://localhost:8080`.

## 12. Trabajar con datos comunes en el equipo

### 12.1 El problema

Cada miembro del equipo tiene su propio Postgres en Docker y ha importado los 100 000 libros a mano. Lo que cambia uno (un libro editado, ejemplares nuevos, usuarios de prueba, préstamos) solo existe en su portátil. Con microservicios esto empeora, porque hay cuatro bases de datos en lugar de una.

### 12.2 Qué puede hacer Flyway y qué no

Flyway **versiona cambios**: aplica scripts en orden y guarda en `flyway_schema_history` cuáles se han ejecutado. Sirve para que todos tengan **el mismo esquema** y **los mismos datos de referencia**, porque esos datos viven en el repositorio como scripts.

Flyway **no sincroniza datos vivos**. Si alguien crea un ejemplar desde la aplicación, Flyway no lo ve ni lo copia a nadie. Para eso hace falta, o bien que los datos se generen igual en todas partes desde el repositorio, o bien una base de datos compartida.

Tres tipos de datos y dónde va cada uno:

| Tipo | Ejemplos | Dónde vive |
|---|---|---|
| Esquema | tablas, índices, restricciones | Migraciones `V__` de cada servicio |
| Datos de referencia pequeños | usuarios de prueba (admin, bibliotecario, 3 estudiantes), libros y ejemplares de ejemplo, configuración de préstamos (US18) | Migraciones repetibles `R__datos_desarrollo.sql` con `INSERT ... ON CONFLICT DO UPDATE`, en `db/seed`, activadas solo con el perfil `dev` |
| Catálogo grande (100 000 libros) | `catalogo/catalogo_100k.zip` (ya versionado en git, 16 MB) | Paso de importación aparte (`catalogo-seed` o servicio de Importación), **no** dentro de Flyway |

El catálogo grande se queda fuera de Flyway porque tardaría en cada arranque, haría lentos los tests con H2 y Testcontainers, y CI no lo necesita.

### 12.3 Opciones

**A. Base de datos compartida en la nube** (Neon, Supabase, Render…). Todos apuntan a la misma instancia y ven los cambios de los demás al momento. En el plan gratuito de Neon hay 1 GB de almacenamiento por proyecto y los cálculos se suspenden tras 5 minutos sin uso, lo que añade unos segundos al primer acceso. Inconvenientes:
- Una rama con una migración nueva la aplica en la base de datos de todos y rompe a quien está en otra rama (Flyway falla al validar si encuentra una versión que no conoce).
- Las pruebas de uno (préstamos, devoluciones) ensucian los datos de los demás.
- Sin internet no se trabaja, y el profesor no podría ejecutarlo «desde cero» con eso.
- Las contraseñas tienen que repartirse fuera del repositorio.

**B. Datos reproducibles en local.** Cada uno tiene su Postgres, pero los datos se generan siempre igual desde el repositorio: Flyway (esquema + `R__` de desarrollo) y un paso de importación automático de los 100 000 libros. Cualquier cambio que el equipo quiera compartir se convierte en **código**: una migración, una línea en el `R__` o un CSV nuevo. Se sube en un PR y los demás lo reciben con `git pull` y al reiniciar. Inconveniente: los datos creados a mano desde la aplicación siguen siendo locales, lo cual es lo deseable para pruebas.

**C. Híbrido.** B para el trabajo diario y una base de datos compartida en la nube solo como **entorno de integración y demo**, que se migra únicamente desde `main` (por ejemplo, un job de GitHub Actions al hacer merge) y que nadie toca desde una rama.

### 12.4 Recomendación: B, y C solo si el equipo necesita una demo compartida

B resuelve el problema real («cada uno tiene datos distintos») sin crear otros, y además es lo que pide la entrega: el profesor hace `git clone`, `docker compose --profile seed up` y obtiene exactamente los mismos datos que el equipo. Funciona igual en CI y con Testcontainers.

Cómo queda:

1. `docker compose up` crea las cuatro bases de datos y cada servicio aplica sus migraciones `V__` y, con el perfil `dev`, sus `R__` (usuarios y ejemplares de prueba idénticos para todos).
2. `docker compose --profile seed up catalogo-seed` descomprime `catalogo/catalogo_100k.zip` y ejecuta la importación contra el esquema `catalogo` **solo si faltan libros**, así que se puede repetir sin miedo. Después llama a la sincronización de Préstamos (punto 4.5). Sustituye a `importar_catalogo_100k.ps1`, que obliga a hacer `docker cp` a mano y solo funciona en Windows.
3. Para volver a empezar: `docker compose down -v` y repetir. Todos vuelven al mismo punto.
4. Regla del equipo: **si un dato tiene que verlo otro compañero, va en el repositorio**, no se crea a mano.

Si más adelante queréis una URL común para enseñar el proyecto, se añade la opción C con Neon (cabe en 1 GB; comprobadlo con `SELECT pg_size_pretty(pg_database_size('biblioteca'))`).

### 12.5 Reglas de seguridad con Flyway

- **`spring.flyway.clean-disabled=true` siempre y explícito** en todos los servicios. `flyway clean` borra todas las tablas. Nunca debe poder ejecutarse contra una base de datos compartida ni contra datos que importen.
- No modificar nunca una migración `V__` ya subida a `main`: Flyway compara checksums y el servicio no arranca. Para cambiar algo, se crea una migración nueva.
- `spring.flyway.out-of-order=false` y números de versión coordinados: antes de crear `V7__...` en un servicio, mirar que nadie más la tenga en otra rama (o usar fecha y hora como versión, por ejemplo `V20261208_1030__...`).
- Los `R__` de desarrollo solo se cargan con el perfil `dev` (`spring.flyway.locations=classpath:db/migration,classpath:db/seed` en `application-dev.properties`). En la base de datos compartida de la opción C no se activan.
- En la base de datos compartida, solo migra el job de CI desde `main`. Nadie apunta su IDE a ella con una rama.

## 13. Orden de trabajo propuesto

| Fase | Tareas | Bloquea a |
|---|---|---|
| 1 | Revisar este documento (#97, #98) | todo |
| 2 | Esqueleto multi-módulo + `comun-seguridad` (#99) y esquemas Flyway (#106) | 3 |
| 3 (en paralelo) | Usuarios + JWT (#101) · Catálogo (#102) · Préstamos (#103) · Gateway (#100) | 4 |
| 4 | Llamadas internas, outbox y fallos (#105) · Importación (#104) | US13–US18, Docker, CI |
| Revisión de mitad de sprint | ¿Funciona la sincronización? Si no, plan B | — |

Reparto orientativo según roles: I1 Préstamos y contratos, I4 Usuarios/JWT y adaptación de CI, I3 Catálogo e Importación con sus tests, I2 Gateway y el cambio mínimo del frontend (CSRF por cookie).

## 14. Decisiones abiertas para el equipo

1. ¿Préstamo de un libro inexistente: 404 (llamando a Catálogo) o el mismo error que «sin ejemplares»?
2. Nombre único del rol estudiante (`STUDENT` en seguridad, `ESTUDIANTE` en la tabla).
3. ~~¿Una base de datos por servicio o un contenedor por servicio?~~ Decidido: un solo contenedor con una base `biblioteca` y un esquema y un rol por servicio (sección 3).
4. ¿Hace falta una base de datos compartida en la nube para la demo (opción C de la sección 12) o basta con datos reproducibles en local?
