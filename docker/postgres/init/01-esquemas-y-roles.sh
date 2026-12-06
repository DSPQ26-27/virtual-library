#!/bin/sh
# Inicialización de la base de datos única "biblioteca". Lo ejecuta PostgreSQL con el volumen vacío
# (docker-entrypoint-initdb.d) y, además, el servicio "esquemas" de compose.microservicios.yml en CADA
# arranque (con PGHOST=postgres): es idempotente y así un volumen creado antes con un rol NOLOGIN, o
# una contraseña cambiada en el .env, se corrige sin borrar datos.
#
# Un esquema por servicio y un rol por servicio con privilegios SOLO sobre su esquema:
#   usuarios    -> usuarios_user     (usuarios-service)
#   catalogo    -> catalogo_user     (catalogo-service)
#   prestamos   -> prestamos_user    (prestamos-service: préstamos, lista de espera y circulación)
#   importacion -> importacion_user  (importacion-service)
# El esquema de transición "monolito" (rol monolito_user) ya no se crea en instalaciones nuevas. En un
# volumen antiguo sigue existiendo con sus datos: copiarlos con scripts/migrar-prestamos.ps1 y después
# borrarlo con scripts/limpiar-esquema-monolito.ps1.
# Cada rol es dueño de su esquema (Flyway crea allí sus tablas y su flyway_schema_history) y no
# tiene USAGE sobre los demás: un servicio no puede leer ni escribir las tablas de otro.
# Todas las contraseñas son obligatorias; si se cambian en el .env, la siguiente ejecución las aplica.
set -eu

psql_admin() {
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" "$@"
}

# Base común: nadie salvo los roles de servicio se conecta; public sin permisos de creación.
# pg_trgm lo instala aquí el superusuario (la V2 de Catálogo usa IF NOT EXISTS).
psql_admin -v db="$POSTGRES_DB" <<'SQL'
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public;
SQL

crear_esquema() {
  esquema="$1"; rol="$2"; clave="${3:-}"
  psql_admin -v db="$POSTGRES_DB" -v esquema="$esquema" -v rol="$rol" -v clave="$clave" <<'SQL'
SELECT format('CREATE ROLE %I %s', :'rol',
              CASE WHEN :'clave' = '' THEN 'NOLOGIN' ELSE format('LOGIN PASSWORD %L', :'clave') END)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'rol') \gexec
SELECT format('ALTER ROLE %I LOGIN PASSWORD %L', :'rol', :'clave') WHERE :'clave' <> '' \gexec
CREATE SCHEMA IF NOT EXISTS :"esquema" AUTHORIZATION :"rol";
REVOKE ALL ON SCHEMA :"esquema" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"db" TO :"rol";
-- public queda en el search_path solo para las funciones de pg_trgm (sin permiso de creación).
ALTER ROLE :"rol" SET search_path = :"esquema", public;
SQL
  echo "Esquema $esquema con rol $rol listo"
}

crear_esquema usuarios    usuarios_user    "${USUARIOS_DB_PASSWORD:?Define USUARIOS_DB_PASSWORD}"
crear_esquema catalogo    catalogo_user    "${CATALOGO_DB_PASSWORD:?Define CATALOGO_DB_PASSWORD}"
crear_esquema prestamos   prestamos_user   "${PRESTAMOS_DB_PASSWORD:?Define PRESTAMOS_DB_PASSWORD}"
crear_esquema importacion importacion_user "${IMPORTACION_DB_PASSWORD:?Define IMPORTACION_DB_PASSWORD}"
