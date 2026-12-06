<#
.SYNOPSIS
    Borra el esquema de transición "monolito" y su rol monolito_user, SOLO si todos sus datos ya están en
    los esquemas de los servicios (usuarios, catalogo y prestamos).

.DESCRIPTION
    Paso final tras migrar-prestamos.ps1 y migrar-catalogo.ps1 (y migrar-usuarios.ps1 si hacía falta) en
    un volumen creado antes de #103. Sin -Confirmar solo comprueba e informa (no cambia nada).

    Comprobaciones (cada fila del esquema antiguo debe existir en el destino; si falta alguna, se aborta):
      - prestamos, solicitudes_espera y ejemplares_circulacion -> prestamos.* (mismo id y referencias);
      - avisos pendientes de outbox_ejemplares -> prestamos.outbox_ejemplares (versión igual o mayor);
      - libros (id y título), ejemplares (id y código) y materias (nombre) -> catalogo.*;
      - usuarios (id y email), si la tabla sigue en el esquema antiguo -> usuarios.usuarios.
    Las tablas que no existan en el esquema antiguo se omiten.

    Con -Confirmar, en una transacción: DROP SCHEMA monolito CASCADE, DROP OWNED BY monolito_user y
    DROP ROLE monolito_user. Es irreversible: haz antes una copia (pg_dump -n monolito) si la quieres.

.EXAMPLE
    .\scripts\limpiar-esquema-monolito.ps1              # solo comprueba
    .\scripts\limpiar-esquema-monolito.ps1 -Confirmar   # comprueba y borra
#>
param(
    [string]$Contenedor = "biblioteca-ms-postgres",
    [string]$Base = "biblioteca",
    [string]$Usuario = "biblioteca_admin",
    [string]$Esquema = "monolito",
    [string]$Rol = "monolito_user",
    [switch]$Confirmar
)

$ErrorActionPreference = "Stop"
if ($Esquema -notmatch '^[a-z_][a-z0-9_]*$' -or $Rol -notmatch '^[a-z_][a-z0-9_]*$') { throw "Nombre de esquema o rol no válido" }
if ($Esquema -in @('public', 'usuarios', 'catalogo', 'prestamos', 'importacion')) { throw "El esquema $Esquema es de un servicio: no se borra" }

$m = $Esquema
# Solo ASCII en este bloque: PowerShell 5.1 lo envía a psql con la codificación de la consola.
# Cada comprobacion cuenta las filas del esquema antiguo que NO estan en el destino (0 = migrada).
$comprobar = @"
\set ON_ERROR_STOP 1
SELECT to_regnamespace('$m') IS NOT NULL AS hay_esquema \gset
\if :hay_esquema
\else
\echo 'NO_HAY_ESQUEMA'
\quit
\endif
CREATE TEMP TABLE pendientes (tabla TEXT, sin_migrar BIGINT);
DO `$`$
DECLARE
  comprobaciones TEXT[][] := ARRAY[
    ['prestamos', 'SELECT count(*) FROM $m.prestamos o WHERE NOT EXISTS (SELECT 1 FROM prestamos.prestamos d WHERE d.id = o.id AND d.ejemplar_id = o.ejemplar_id AND d.usuario_id = o.usuario_id)'],
    ['solicitudes_espera', 'SELECT count(*) FROM $m.solicitudes_espera o WHERE NOT EXISTS (SELECT 1 FROM prestamos.solicitudes_espera d WHERE d.id = o.id AND d.libro_id = o.libro_id AND d.usuario_id = o.usuario_id)'],
    ['ejemplares_circulacion', 'SELECT count(*) FROM $m.ejemplares_circulacion o WHERE NOT EXISTS (SELECT 1 FROM prestamos.ejemplares_circulacion d WHERE d.ejemplar_id = o.ejemplar_id)'],
    ['outbox_ejemplares', 'SELECT count(*) FROM $m.outbox_ejemplares o WHERE NOT EXISTS (SELECT 1 FROM prestamos.outbox_ejemplares d WHERE d.ejemplar_id = o.ejemplar_id AND d.version >= o.version) AND NOT EXISTS (SELECT 1 FROM catalogo.ejemplares c WHERE c.id = o.ejemplar_id AND c.version_circulacion >= o.version)'],
    ['libros', 'SELECT count(*) FROM $m.libros o WHERE NOT EXISTS (SELECT 1 FROM catalogo.libros d WHERE d.id = o.id AND d.titulo = o.titulo)'],
    ['ejemplares', 'SELECT count(*) FROM $m.ejemplares o WHERE NOT EXISTS (SELECT 1 FROM catalogo.ejemplares d WHERE d.id = o.id AND d.codigo = o.codigo)'],
    ['materias', 'SELECT count(*) FROM $m.materias o WHERE NOT EXISTS (SELECT 1 FROM catalogo.materias d WHERE d.nombre = o.nombre)'],
    ['usuarios', 'SELECT count(*) FROM $m.usuarios o WHERE NOT EXISTS (SELECT 1 FROM usuarios.usuarios d WHERE d.id = o.id AND d.email = o.email)']
  ];
  fila TEXT[];
  n BIGINT;
BEGIN
  FOREACH fila SLICE 1 IN ARRAY comprobaciones LOOP
    IF to_regclass('$m.' || fila[1]) IS NOT NULL THEN
      EXECUTE fila[2] INTO n;
      INSERT INTO pendientes VALUES (fila[1], n);
    END IF;
  END LOOP;
END
`$`$;
SELECT tabla, sin_migrar FROM pendientes ORDER BY tabla;
SELECT 'TOTAL_SIN_MIGRAR=' || COALESCE(SUM(sin_migrar), 0) AS total FROM pendientes;
"@

$salida = $comprobar | & docker exec -i $Contenedor psql -X -U $Usuario -d $Base
if ($LASTEXITCODE -ne 0) { throw "Falló la comprobación en $Contenedor/$Base (¿existen ya los esquemas prestamos, catalogo y usuarios?)" }
$salida | ForEach-Object { Write-Host $_ }
if ($salida -match 'NO_HAY_ESQUEMA') { Write-Host "El esquema $m no existe: no hay nada que limpiar."; exit 0 }
$total = ($salida | Select-String -Pattern 'TOTAL_SIN_MIGRAR=(\d+)').Matches[0].Groups[1].Value
if ([long]$total -ne 0) {
    throw "Hay $total filas del esquema $m sin migrar (ver tabla). Ejecuta migrar-prestamos.ps1 / migrar-catalogo.ps1 / migrar-usuarios.ps1 y revisa los conflictos; no se ha borrado nada."
}
if (-not $Confirmar) {
    Write-Host "Todo migrado. Para borrar el esquema $m y el rol $Rol, repite con -Confirmar (irreversible)."
    exit 0
}

$borrar = @"
\set ON_ERROR_STOP 1
BEGIN;
-- Sin NOTICE ("drop cascades to..."): con 2>&1 PowerShell 5.1 lo tomaria por un error.
SET LOCAL client_min_messages TO warning;
DROP SCHEMA $m CASCADE;
SELECT format('DROP OWNED BY %I', '$Rol') WHERE EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '$Rol') \gexec
SELECT format('DROP ROLE %I', '$Rol') WHERE EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '$Rol') \gexec
COMMIT;
"@
$borrar | & docker exec -i $Contenedor psql -X -U $Usuario -d $Base
if ($LASTEXITCODE -ne 0) { throw "Falló el borrado en $Contenedor/$Base" }
Write-Host "Esquema $m y rol $Rol eliminados."
