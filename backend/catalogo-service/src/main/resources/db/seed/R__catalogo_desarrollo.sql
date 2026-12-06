-- Catálogo de ejemplo para desarrollo (solo perfil dev). Mismos ids que la V4 del monolito, para que
-- coincidan con las filas de ejemplares_circulacion que el monolito crea a partir de ella (V15).
-- Idempotente: se puede volver a ejecutar sin duplicar filas.
INSERT INTO libros (id, isbn, titulo, autor, editorial, categoria, anio_publicacion) VALUES
(1, '978-84-376-0494-7', 'Don Quijote de la Mancha', 'Miguel de Cervantes', 'Cátedra', 'Clásicos', 1605),
(2, '978-84-9759-381-9', 'Cien años de soledad', 'Gabriel García Márquez', 'Debolsillo', 'Novela', 1967),
(3, '978-84-206-5121-6', 'La casa de Bernarda Alba', 'Federico García Lorca', 'Alianza', 'Teatro', 1945),
(4, '978-01-3235-088-4', 'Clean Code', 'Robert C. Martin', 'Prentice Hall', 'Informática', 2008)
ON CONFLICT DO NOTHING;

INSERT INTO ejemplares (id, libro_id, codigo, estado) VALUES
(1, 1, 'EJ-0001', 'DISPONIBLE'),
(2, 1, 'EJ-0002', 'DISPONIBLE'),
(3, 2, 'EJ-0003', 'DISPONIBLE'),
(4, 4, 'EJ-0004', 'DISPONIBLE')
ON CONFLICT DO NOTHING;

SELECT setval(pg_get_serial_sequence('libros', 'id'), GREATEST((SELECT MAX(id) FROM libros), 1));
SELECT setval(pg_get_serial_sequence('ejemplares', 'id'), GREATEST((SELECT MAX(id) FROM ejemplares), 1));
