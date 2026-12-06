-- Copia public.usuarios (monolito) -> usuarios.usuarios (usuarios-service) DENTRO DE LA MISMA BASE.
-- Conserva los ids (los préstamos y solicitudes guardan usuario_id) y recoloca la secuencia.
-- Ejecutar como superusuario o un rol con acceso a ambos esquemas, después de que
-- usuarios-service haya creado su esquema con Flyway (V1). Es idempotente: ON CONFLICT ignora
-- filas ya copiadas (por id o por email).
--   psql -v ON_ERROR_STOP=1 -d biblioteca -f scripts/migrar-usuarios.sql
-- Para copiar entre bases o contenedores distintos usar scripts/migrar-usuarios.ps1.
BEGIN;

INSERT INTO usuarios.usuarios (id, nombre, email, password_hash, rol, activo)
SELECT id, nombre, email, password_hash, rol, activo
FROM public.usuarios
ORDER BY id
ON CONFLICT DO NOTHING;

SELECT setval(pg_get_serial_sequence('usuarios.usuarios', 'id'),
              GREATEST((SELECT COALESCE(MAX(id), 0) FROM usuarios.usuarios), 1),
              (SELECT COUNT(*) > 0 FROM usuarios.usuarios));

SELECT (SELECT COUNT(*) FROM public.usuarios) AS origen,
       (SELECT COUNT(*) FROM usuarios.usuarios) AS destino,
       (SELECT COUNT(*) FROM public.usuarios o
         WHERE NOT EXISTS (SELECT 1 FROM usuarios.usuarios d WHERE d.id = o.id AND d.email = o.email)) AS no_copiados;

COMMIT;
