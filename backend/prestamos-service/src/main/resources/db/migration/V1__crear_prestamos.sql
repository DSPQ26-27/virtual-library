-- Préstamos (#103, #106): historial propio del esquema "prestamos". Consolida en una sola versión las
-- tablas que el servicio usa de verdad (antes V8, V9, V11, V12, V13 y V15/V16 del monolito), sin las
-- copias de libros, ejemplares, materias y usuarios, que pertenecen a Catálogo y a Usuarios.
-- libro_id, ejemplar_id y usuario_id son ids de otros servicios: no llevan clave foránea salvo hacia
-- la circulación local. Los datos antiguos se copian con scripts/migrar-prestamos.ps1.

-- Circulación: una fila por copia, fuente de verdad de su disponibilidad (DISPONIBLE/PRESTADO).
-- Catálogo la mantiene con PUT /internal/ejemplares/{id} y /internal/libros/{id}/retirada; version
-- ordena los avisos del outbox. codigo se guarda para mostrarlo sin preguntar a Catálogo.
CREATE TABLE ejemplares_circulacion (
    ejemplar_id    BIGINT PRIMARY KEY,
    libro_id       BIGINT NOT NULL,
    activo         BOOLEAN NOT NULL DEFAULT TRUE,
    libro_retirado BOOLEAN NOT NULL DEFAULT FALSE,
    estado         VARCHAR(20) NOT NULL DEFAULT 'DISPONIBLE',
    version        BIGINT NOT NULL DEFAULT 0,
    codigo         VARCHAR(50),
    CONSTRAINT ck_circulacion_estado CHECK (estado IN ('DISPONIBLE', 'PRESTADO'))
);
CREATE INDEX idx_ejcirc_libro ON ejemplares_circulacion (libro_id, activo, estado);

CREATE TABLE prestamos (
    id                  BIGSERIAL PRIMARY KEY,
    ejemplar_id         BIGINT NOT NULL,
    usuario_id          BIGINT NOT NULL,
    fecha_prestamo      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    fecha_devolucion    TIMESTAMP,
    fecha_vencimiento   TIMESTAMP NOT NULL,
    estado              VARCHAR(20) NOT NULL DEFAULT 'ACTIVO',
    numero_renovaciones INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT fk_prestamos_circulacion FOREIGN KEY (ejemplar_id) REFERENCES ejemplares_circulacion (ejemplar_id),
    CONSTRAINT ck_prestamos_estado CHECK (estado IN ('ACTIVO', 'DEVUELTO', 'CANCELADO')),
    CONSTRAINT ck_prestamos_estado_devolucion
        CHECK ((estado IN ('ACTIVO', 'CANCELADO') AND fecha_devolucion IS NULL)
            OR (estado = 'DEVUELTO' AND fecha_devolucion IS NOT NULL)),
    CONSTRAINT ck_prestamos_vencimiento CHECK (fecha_vencimiento > fecha_prestamo),
    CONSTRAINT ck_prestamos_renovaciones CHECK (numero_renovaciones BETWEEN 0 AND 2)
);
CREATE INDEX idx_prestamos_ejemplar_devolucion ON prestamos (ejemplar_id, fecha_devolucion);
-- Límite de 5 préstamos activos por estudiante.
CREATE INDEX idx_prestamos_usuario_estado ON prestamos (usuario_id, estado);

CREATE TABLE solicitudes_espera (
    id              BIGSERIAL PRIMARY KEY,
    libro_id        BIGINT NOT NULL,
    usuario_id      BIGINT NOT NULL,
    fecha_solicitud TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    estado          VARCHAR(20) NOT NULL DEFAULT 'PENDIENTE',
    CONSTRAINT ck_solicitudes_espera_estado CHECK (estado IN ('PENDIENTE', 'ASIGNADA', 'CANCELADA'))
);
CREATE INDEX idx_solicitudes_espera_libro_estado_fecha
    ON solicitudes_espera (libro_id, estado, fecha_solicitud, id);

-- Bloqueo global (SELECT ... FOR UPDATE de la fila 1): préstamo, devolución con FIFO, renovación,
-- lista de espera, cambios internos de circulación y borrado del outbox se serializan con él.
CREATE TABLE coordinacion_prestamos (id INTEGER PRIMARY KEY);
INSERT INTO coordinacion_prestamos (id) VALUES (1);

-- Outbox hacia la réplica de Catálogo: un aviso pendiente por ejemplar (el último estado y su versión).
CREATE TABLE outbox_ejemplares (
    ejemplar_id BIGINT PRIMARY KEY,
    libro_id    BIGINT NOT NULL,
    estado      VARCHAR(20) NOT NULL,
    version     BIGINT NOT NULL,
    creado_en   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_outbox_ejemplares_estado CHECK (estado IN ('DISPONIBLE', 'PRESTADO'))
);
