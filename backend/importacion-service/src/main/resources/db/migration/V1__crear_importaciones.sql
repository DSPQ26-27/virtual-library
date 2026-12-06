-- Importación (#104): un registro por importación del catálogo, con su estado y sus contadores.
CREATE TABLE importaciones (
    id                       BIGSERIAL PRIMARY KEY,
    estado                   VARCHAR(20)  NOT NULL,
    modo                     VARCHAR(20)  NOT NULL,
    archivo                  VARCHAR(500) NOT NULL,
    solicitada_por           BIGINT,                   -- usuario (bibliotecario o admin); NULL en modo automático
    filas_totales            INTEGER      NOT NULL DEFAULT 0,
    filas_procesadas         INTEGER      NOT NULL DEFAULT 0,
    libros_insertados        INTEGER      NOT NULL DEFAULT 0,
    libros_existentes        INTEGER      NOT NULL DEFAULT 0,
    ejemplares_sincronizados INTEGER      NOT NULL DEFAULT 0,
    errores                  TEXT,
    creada_en                TIMESTAMP    NOT NULL,
    iniciada_en              TIMESTAMP,
    finalizada_en            TIMESTAMP,
    CONSTRAINT ck_importaciones_estado CHECK (estado IN ('PENDIENTE', 'EN_CURSO', 'COMPLETADA', 'FALLIDA')),
    CONSTRAINT ck_importaciones_modo CHECK (modo IN ('MANUAL', 'AUTOMATICA'))
);

CREATE INDEX idx_importaciones_estado ON importaciones (estado);
