-- Reglas de préstamo configurables (US18, #154). Una sola fila (id = 1) con la configuración vigente.
-- Los CHECK repiten en la base de datos los límites que valida la API, para que ningún valor
-- incoherente (cero, negativo o desproporcionado) pueda guardarse aunque se escriba directamente en la tabla.
CREATE TABLE configuracion_prestamos (
    id                     SMALLINT     PRIMARY KEY CHECK (id = 1),
    dias_prestamo          INTEGER      NOT NULL CHECK (dias_prestamo BETWEEN 1 AND 365),
    max_prestamos_activos  INTEGER      NOT NULL CHECK (max_prestamos_activos BETWEEN 1 AND 20),
    max_renovaciones       INTEGER      NOT NULL CHECK (max_renovaciones BETWEEN 0 AND 10),
    actualizado_por_id     BIGINT,
    actualizado_por_nombre VARCHAR(150),
    actualizado_en         TIMESTAMP    NOT NULL
);

-- Valores iniciales: los que estaban fijos en el código (30 días, 5 préstamos activos y 2 renovaciones).
-- Sin autor: actualizado_por_id vacío indica que son los valores de instalación.
INSERT INTO configuracion_prestamos (id, dias_prestamo, max_prestamos_activos, max_renovaciones, actualizado_en)
VALUES (1, 30, 5, 2, CURRENT_TIMESTAMP);
