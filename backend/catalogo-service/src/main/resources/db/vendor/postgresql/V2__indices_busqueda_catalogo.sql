-- Índices de búsqueda con ~100.000 libros (V6 del monolito). Solo PostgreSQL: pg_trgm no existe en H2.
-- En Docker la extensión ya la instala el superusuario en public (docker/postgres/init); en las pruebas
-- con Testcontainers el usuario es superusuario y la crea aquí, también en public.
CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public;

-- Búsqueda "contiene" (LIKE '%texto%'): las mismas expresiones que usa LibroSpecifications
CREATE INDEX idx_libros_titulo_trgm ON libros USING gin (lower(titulo) public.gin_trgm_ops);
CREATE INDEX idx_libros_autor_trgm  ON libros USING gin (lower(autor) public.gin_trgm_ops);
CREATE INDEX idx_libros_isbn_trgm   ON libros USING gin (isbn public.gin_trgm_ops);

-- Filtro por categoría sin distinguir mayúsculas
CREATE INDEX idx_libros_categoria_lower ON libros (lower(categoria));
