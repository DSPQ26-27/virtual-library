-- Circulación de ejemplo para desarrollo (solo perfil dev): las copias 1-4 del catálogo de ejemplo de
-- Catálogo (db/seed/R__catalogo_desarrollo.sql), con los mismos ids y códigos, para poder prestarlas.
-- Idempotente: se puede volver a ejecutar sin duplicar filas.
INSERT INTO ejemplares_circulacion (ejemplar_id, libro_id, activo, libro_retirado, estado, version, codigo)
SELECT v.ejemplar_id, v.libro_id, TRUE, FALSE, 'DISPONIBLE', 0, v.codigo
FROM (VALUES (1, 1, 'EJ-0001'), (2, 1, 'EJ-0002'), (3, 2, 'EJ-0003'), (4, 4, 'EJ-0004'))
     AS v (ejemplar_id, libro_id, codigo)
WHERE NOT EXISTS (SELECT 1 FROM ejemplares_circulacion e WHERE e.ejemplar_id = v.ejemplar_id);
