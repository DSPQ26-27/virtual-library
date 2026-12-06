-- Usuarios de prueba (solo perfil dev, PostgreSQL). Iguales para todo el equipo.
-- Contraseñas (solo desarrollo, documentadas en .env.example):
--   admin@biblioteca.local          Admin123!        ADMINISTRADOR
--   bibliotecario@biblioteca.local  Biblio123!       BIBLIOTECARIO
--   estudiante1..3@biblioteca.local Estudiante123!   ESTUDIANTE
-- Se vuelve a aplicar cuando cambia este archivo y deja estos usuarios como aquí se indica.
INSERT INTO usuarios (nombre, email, password_hash, rol, activo) VALUES
    ('Administración', 'admin@biblioteca.local',
     '$2a$10$XXhX1WqLNy2oHKYJBBU7.uINWEA2d2b8tQZh71ZXHb5dGZ12yI6oG', 'ADMINISTRADOR', TRUE),
    ('Bibliotecario de prueba', 'bibliotecario@biblioteca.local',
     '$2a$10$CXl5YGz/Yts1Fr5SL3FWVepk03R4icd1vYHFey2.M47xl7Xszc5Qm', 'BIBLIOTECARIO', TRUE),
    ('Estudiante Uno', 'estudiante1@biblioteca.local',
     '$2a$10$SE3GryD0RVWmfW/Z7UN8EOBiud/Jkh/Tm/sM78ugfEM4JUqLjXGpS', 'ESTUDIANTE', TRUE),
    ('Estudiante Dos', 'estudiante2@biblioteca.local',
     '$2a$10$SE3GryD0RVWmfW/Z7UN8EOBiud/Jkh/Tm/sM78ugfEM4JUqLjXGpS', 'ESTUDIANTE', TRUE),
    ('Estudiante Tres', 'estudiante3@biblioteca.local',
     '$2a$10$SE3GryD0RVWmfW/Z7UN8EOBiud/Jkh/Tm/sM78ugfEM4JUqLjXGpS', 'ESTUDIANTE', TRUE)
ON CONFLICT (email) DO UPDATE SET
    nombre = EXCLUDED.nombre,
    password_hash = EXCLUDED.password_hash,
    rol = EXCLUDED.rol,
    activo = EXCLUDED.activo;
