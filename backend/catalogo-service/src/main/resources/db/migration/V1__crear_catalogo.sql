-- Catálogo (#102): consolida las migraciones V3, V5 y V7 del monolito en el esquema "catalogo".
-- Libros, ejemplares (ficha + réplica del estado de circulación), materias y su relación.
CREATE TABLE libros (
    id                   BIGSERIAL PRIMARY KEY,
    isbn                 VARCHAR(17) UNIQUE,
    titulo               VARCHAR(255) NOT NULL,
    autor                VARCHAR(255) NOT NULL,
    editorial            VARCHAR(150),
    categoria            VARCHAR(100),
    anio_publicacion     INTEGER,
    descripcion          TEXT,
    portada_url          VARCHAR(1000),
    openlibrary_key      VARCHAR(50) UNIQUE,     -- edición (/books/OL...M)
    openlibrary_work_key VARCHAR(50),            -- obra (/works/OL...W), varias ediciones por obra
    origen               VARCHAR(20) NOT NULL DEFAULT 'MANUAL',
    retirado             BOOLEAN NOT NULL DEFAULT FALSE,   -- retirada lógica (#51)
    fecha_retirada       TIMESTAMP,
    CONSTRAINT ck_libros_origen CHECK (origen IN ('MANUAL', 'OPEN_LIBRARY'))
);

-- estado es una réplica de lectura: la fuente de verdad es ejemplares_circulacion en Préstamos, que la
-- envía por el outbox. version_circulacion ordena esos avisos (solo se aplica uno más nuevo).
CREATE TABLE ejemplares (
    id                  BIGSERIAL PRIMARY KEY,
    libro_id            BIGINT NOT NULL REFERENCES libros(id),
    codigo              VARCHAR(50) NOT NULL UNIQUE,
    estado              VARCHAR(20) NOT NULL DEFAULT 'DISPONIBLE',
    activo              BOOLEAN NOT NULL DEFAULT TRUE,
    version_circulacion BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_ejemplares_estado CHECK (estado IN ('DISPONIBLE', 'PRESTADO'))
);

CREATE TABLE materias (
    id     BIGSERIAL PRIMARY KEY,
    nombre VARCHAR(300) NOT NULL UNIQUE
);

CREATE TABLE libro_materias (
    libro_id   BIGINT NOT NULL REFERENCES libros(id),
    materia_id BIGINT NOT NULL REFERENCES materias(id),
    PRIMARY KEY (libro_id, materia_id)
);

CREATE INDEX idx_ejemplares_libro ON ejemplares (libro_id);
CREATE INDEX idx_ejemplares_libro_activo_estado ON ejemplares (libro_id, activo, estado);
CREATE INDEX idx_libros_openlibrary_work ON libros (openlibrary_work_key);
CREATE INDEX idx_libros_categoria ON libros (categoria);
CREATE INDEX idx_libros_titulo_id ON libros (titulo, id);
CREATE INDEX idx_libro_materias_materia ON libro_materias (materia_id);
