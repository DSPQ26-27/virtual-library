-- Datos locales de circulación para la futura separación de Catálogo y Préstamos.
-- La disponibilidad se reconstruye desde los préstamos activos, que son la autoridad.
CREATE TABLE ejemplares_circulacion (
    ejemplar_id BIGINT PRIMARY KEY,
    libro_id BIGINT NOT NULL,
    activo BOOLEAN NOT NULL DEFAULT TRUE,
    libro_retirado BOOLEAN NOT NULL DEFAULT FALSE,
    estado VARCHAR(20) NOT NULL DEFAULT 'DISPONIBLE',
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_circulacion_estado CHECK (estado IN ('DISPONIBLE', 'PRESTADO'))
);

CREATE INDEX idx_ejcirc_libro ON ejemplares_circulacion (libro_id, activo, estado);

INSERT INTO ejemplares_circulacion (ejemplar_id, libro_id, activo, libro_retirado, estado)
SELECT e.id, e.libro_id, e.activo, l.retirado,
       CASE WHEN EXISTS (SELECT 1 FROM prestamos p
                         WHERE p.ejemplar_id = e.id AND p.estado = 'ACTIVO')
            THEN 'PRESTADO' ELSE 'DISPONIBLE' END
FROM ejemplares e JOIN libros l ON l.id = e.libro_id;

CREATE TABLE outbox_ejemplares (
    ejemplar_id BIGINT PRIMARY KEY,
    libro_id BIGINT NOT NULL,
    estado VARCHAR(20) NOT NULL,
    version BIGINT NOT NULL,
    creado_en TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_outbox_ejemplares_estado CHECK (estado IN ('DISPONIBLE', 'PRESTADO'))
);
