#!/bin/sh
# Inicialización de la base de datos única "biblioteca" (solo se ejecuta con el volumen vacío).
#
# Un esquema por servicio y un rol por servicio con privilegios SOLO sobre su esquema:
#   usuarios    -> usuarios_user     (usuarios-service)
#   monolito    -> monolito_user     (monolito: catálogo + préstamos mientras no se extraigan)
#   catalogo    -> catalogo_user     (catalogo-service, futuro)
#   prestamos   -> prestamos_user    (prestamos-service, futuro)
#   importacion -> importacion_user  (importacion-service, futuro)
# Cada rol es dueño de su esquema (Flyway crea allí sus tablas y su flyway_schema_history) y no
# tiene USAGE sobre los demás: un servicio no puede leer ni escribir las tablas de otro.
# Un rol sin contraseña definida se crea con NOLOGIN (servicio aún no desplegado).
set -eu

psql_admin() {
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" "$@"
}

# Base común: nadie salvo los roles de servicio se conecta; public sin permisos de creación.
# pg_trgm lo instala aquí el superusuario (la migración V6 del monolito usa IF NOT EXISTS).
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
CREATE SCHEMA IF NOT EXISTS :"esquema" AUTHORIZATION :"rol";
REVOKE ALL ON SCHEMA :"esquema" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"db" TO :"rol";
-- public queda en el search_path solo para las funciones de pg_trgm (sin permiso de creación).
ALTER ROLE :"rol" SET search_path = :"esquema", public;
SQL
  echo "Esquema $esquema con rol $rol listo"
}

crear_esquema usuarios    usuarios_user    "${USUARIOS_DB_PASSWORD:?Define USUARIOS_DB_PASSWORD}"
crear_esquema monolito    monolito_user    "${MONOLITO_DB_PASSWORD:?Define MONOLITO_DB_PASSWORD}"
crear_esquema catalogo    catalogo_user    "${CATALOGO_DB_PASSWORD:-}"
crear_esquema prestamos   prestamos_user   "${PRESTAMOS_DB_PASSWORD:-}"
crear_esquema importacion importacion_user "${IMPORTACION_DB_PASSWORD:-}"
