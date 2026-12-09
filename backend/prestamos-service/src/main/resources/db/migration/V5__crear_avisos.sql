-- US15: avisos internos del servicio de Préstamos; el destinatario es un id remoto de Usuarios.
CREATE TABLE avisos (
    id              BIGSERIAL PRIMARY KEY,
    destinatario_id  BIGINT NOT NULL CHECK (destinatario_id > 0),
    prestamo_id     BIGINT NOT NULL,
    tipo            VARCHAR(30) NOT NULL,
    mensaje         VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(mensaje)) > 0),
    fecha           TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    leido           BOOLEAN NOT NULL DEFAULT FALSE,
    clave_evento    VARCHAR(100) NOT NULL,
    CONSTRAINT fk_avisos_prestamo FOREIGN KEY (prestamo_id) REFERENCES prestamos (id) ON DELETE CASCADE,
    CONSTRAINT uq_avisos_evento UNIQUE (clave_evento),
    CONSTRAINT ck_avisos_tipo CHECK (tipo IN
        ('PRESTAMO_REALIZADO', 'VENCIMIENTO_PROXIMO', 'DEVOLUCION_REALIZADA', 'RESERVA_DISPONIBLE'))
);
CREATE INDEX idx_avisos_destinatario_lectura_fecha ON avisos (destinatario_id, leido, fecha, id);
CREATE INDEX idx_prestamos_estado_vencimiento ON prestamos (estado, fecha_vencimiento);
