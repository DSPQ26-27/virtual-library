-- Usuarios (esquema "usuarios"). Consolida las migraciones V1 y V2 del monolito:
-- tabla original con el correo ampliado a 254 caracteres (límite del estándar).
CREATE TABLE usuarios (
    id BIGSERIAL PRIMARY KEY,
    nombre VARCHAR(100) NOT NULL,
    email VARCHAR(254) UNIQUE NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    rol VARCHAR(30) NOT NULL DEFAULT 'ESTUDIANTE',
    activo BOOLEAN NOT NULL DEFAULT TRUE
);
