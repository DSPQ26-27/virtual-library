<#
.SYNOPSIS
    Copia el catálogo antiguo (libros, ejemplares, materias y libro_materias) al esquema "catalogo"
    de catalogo-service y completa la circulación (ejemplares_circulacion) de prestamos-service.

.DESCRIPTION
    Origen por defecto: las tablas que la V16 del antiguo monolito dejó sin uso en el esquema "monolito"
    de la base única "biblioteca" (volúmenes creados antes de #103). También sirve para la base clásica
    (compose.yml): -Origen biblioteca-postgres -OrigenBase biblioteca_db -OrigenUsuario biblioteca_user
    -OrigenEsquema public.

    1. Exporta las cuatro tablas a CSV (UTF-8) dentro del contenedor de origen con \copy.
    2. Las copia al contenedor de destino con docker cp.
    3. En una sola transacción, con el superusuario del destino:
       - inserta libros, ejemplares y materias CONSERVANDO LOS IDS (préstamos y solicitudes guardan
         libro_id y ejemplar_id) con ON CONFLICT DO NOTHING;
       - un ejemplar solo se copia si su libro está en el destino con el mismo id y título (si el id ya
         lo usa otro libro, se informa como no copiado);
       - las relaciones libro-materia se resuelven por el NOMBRE de la materia;
       - crea en ejemplares_circulacion las copias que falten (PRESTADO si hay un préstamo ACTIVO en el
         destino; los préstamos del origen no se migran aquí), rellena el código si faltaba y marca
         libro_retirado;
       - alinea la réplica de estado de Catálogo con la circulación (fuente de verdad) y recoloca las
         secuencias.

    Es idempotente: se puede repetir sin duplicar filas. Requisitos: catalogo-service y prestamos-service
    ya han arrancado una vez contra el destino (Flyway crea catalogo.* y prestamos.*). Con datos antiguos,
    ejecutar antes migrar-prestamos.ps1, para que el estado de cada copia salga de sus préstamos.
    Los roles de servicio necesitan contraseña: el servicio "esquemas" de compose.microservicios.yml los
    activa en cada arranque con las variables *_DB_PASSWORD del .env.

.EXAMPLE
    .\scripts\migrar-catalogo.ps1
    .\scripts\migrar-catalogo.ps1 -Origen biblioteca-postgres -OrigenBase biblioteca_db -OrigenUsuario biblioteca_user -OrigenEsquema public
#>
param(
    [string]$Origen = "biblioteca-ms-postgres",
    [string]$OrigenBase = "biblioteca",
    [string]$OrigenUsuario = "biblioteca_admin",
    [string]$OrigenEsquema = "monolito",
    [string]$Destino = "biblioteca-ms-postgres",
    [string]$DestinoBase = "biblioteca",
    [string]$DestinoUsuario = "biblioteca_admin",
    [string]$EsquemaCatalogo = "catalogo",
    [string]$EsquemaCirculacion = "prestamos"
)

$ErrorActionPreference = "Stop"

foreach ($nombre in @($OrigenEsquema, $EsquemaCatalogo, $EsquemaCirculacion)) {
    if ($nombre -notmatch '^[a-z_][a-z0-9_]*$') { throw "Nombre de esquema no válido: $nombre" }
}

# Función simple (sin param): así "-v", "-U" o "-d" llegan a docker y no se toman por
# parámetros comunes de PowerShell (-Verbose, -Debug...).
function Invoke-Docker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Falló: docker $($args -join ' ')" }
}

$tablas = [ordered]@{
    libros         = "SELECT id, isbn, titulo, autor, editorial, categoria, anio_publicacion, descripcion, portada_url, " +
                     "openlibrary_key, openlibrary_work_key, origen, retirado, fecha_retirada FROM $OrigenEsquema.libros ORDER BY id"
    ejemplares     = "SELECT id, libro_id, codigo, activo FROM $OrigenEsquema.ejemplares ORDER BY id"
    materias       = "SELECT id, nombre FROM $OrigenEsquema.materias ORDER BY id"
    libro_materias = "SELECT libro_id, materia_id FROM $OrigenEsquema.libro_materias ORDER BY libro_id, materia_id"
}
$temporal = Join-Path ([System.IO.Path]::GetTempPath()) "catalogo-migracion-$PID"

try {
    New-Item -ItemType Directory -Force $temporal | Out-Null
    foreach ($tabla in $tablas.Keys) {
        Write-Host "Exportando $OrigenEsquema.$tabla desde $Origen/$OrigenBase..."
        $exportar = "\copy ($($tablas[$tabla])) TO '/tmp/catalogo-$tabla.csv' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')"
        Invoke-Docker exec $Origen psql -v ON_ERROR_STOP=1 -U $OrigenUsuario -d $OrigenBase -c $exportar
        $local = Join-Path $temporal "$tabla.csv"
        Invoke-Docker cp "${Origen}:/tmp/catalogo-$tabla.csv" $local
        Invoke-Docker cp $local "${Destino}:/tmp/catalogo-$tabla.csv"
    }

    Write-Host "Importando en $Destino/$DestinoBase ($EsquemaCatalogo y $EsquemaCirculacion.ejemplares_circulacion)..."
    $c = $EsquemaCatalogo
    $m = $EsquemaCirculacion
    # Solo ASCII en este bloque: PowerShell 5.1 lo envía a psql con la codificación de la consola.
    $importar = @"
\set ON_ERROR_STOP 1
SELECT CASE WHEN to_regclass('$c.libros') IS NULL OR to_regclass('$m.ejemplares_circulacion') IS NULL
            THEN 'FALTAN TABLAS: arranca catalogo-service y prestamos-service una vez antes de migrar' END AS aviso
\gset
\if :{?aviso}
\echo :aviso
DO `$`$ BEGIN RAISE EXCEPTION 'Faltan las tablas de destino'; END `$`$;
\endif
BEGIN;
CREATE TEMP TABLE origen_libros (
    id BIGINT, isbn VARCHAR(17), titulo VARCHAR(255), autor VARCHAR(255), editorial VARCHAR(150),
    categoria VARCHAR(100), anio_publicacion INTEGER, descripcion TEXT, portada_url VARCHAR(1000),
    openlibrary_key VARCHAR(50), openlibrary_work_key VARCHAR(50), origen VARCHAR(20),
    retirado BOOLEAN, fecha_retirada TIMESTAMP) ON COMMIT DROP;
CREATE TEMP TABLE origen_ejemplares (id BIGINT, libro_id BIGINT, codigo VARCHAR(50), activo BOOLEAN) ON COMMIT DROP;
CREATE TEMP TABLE origen_materias (id BIGINT, nombre VARCHAR(300)) ON COMMIT DROP;
CREATE TEMP TABLE origen_libro_materias (libro_id BIGINT, materia_id BIGINT) ON COMMIT DROP;
\copy origen_libros FROM '/tmp/catalogo-libros.csv' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')
\copy origen_ejemplares FROM '/tmp/catalogo-ejemplares.csv' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')
\copy origen_materias FROM '/tmp/catalogo-materias.csv' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')
\copy origen_libro_materias FROM '/tmp/catalogo-libro_materias.csv' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')

INSERT INTO $c.libros (id, isbn, titulo, autor, editorial, categoria, anio_publicacion, descripcion, portada_url,
                       openlibrary_key, openlibrary_work_key, origen, retirado, fecha_retirada)
SELECT id, isbn, titulo, autor, editorial, categoria, anio_publicacion, descripcion, portada_url,
       openlibrary_key, openlibrary_work_key, COALESCE(origen, 'MANUAL'), COALESCE(retirado, FALSE), fecha_retirada
FROM origen_libros ORDER BY id
ON CONFLICT DO NOTHING;

-- Libros del origen presentes en el destino con el mismo id y titulo (los demas no se tocan).
CREATE TEMP TABLE libros_comunes ON COMMIT DROP AS
SELECT o.id FROM origen_libros o JOIN $c.libros l ON l.id = o.id AND l.titulo = o.titulo;

INSERT INTO $c.ejemplares (id, libro_id, codigo, estado, activo, version_circulacion)
SELECT o.id, o.libro_id, o.codigo, 'DISPONIBLE', COALESCE(o.activo, TRUE), 0
FROM origen_ejemplares o JOIN libros_comunes lc ON lc.id = o.libro_id
ORDER BY o.id
ON CONFLICT DO NOTHING;

INSERT INTO $c.materias (id, nombre)
SELECT id, nombre FROM origen_materias ORDER BY id
ON CONFLICT DO NOTHING;

INSERT INTO $c.libro_materias (libro_id, materia_id)
SELECT DISTINCT olm.libro_id, cm.id
FROM origen_libro_materias olm
JOIN libros_comunes lc ON lc.id = olm.libro_id
JOIN origen_materias om ON om.id = olm.materia_id
JOIN $c.materias cm ON cm.nombre = om.nombre
ON CONFLICT DO NOTHING;

-- Circulacion: una fila por ejemplar del catalogo (fuente de verdad del estado de cada copia).
INSERT INTO $m.ejemplares_circulacion AS ec (ejemplar_id, libro_id, activo, libro_retirado, estado, version, codigo)
SELECT e.id, e.libro_id, e.activo, l.retirado,
       CASE WHEN EXISTS (SELECT 1 FROM $m.prestamos p WHERE p.ejemplar_id = e.id AND p.estado = 'ACTIVO')
            THEN 'PRESTADO' ELSE 'DISPONIBLE' END,
       0, e.codigo
FROM $c.ejemplares e JOIN $c.libros l ON l.id = e.libro_id
ON CONFLICT (ejemplar_id) DO UPDATE
SET codigo = COALESCE(ec.codigo, EXCLUDED.codigo),
    libro_retirado = ec.libro_retirado OR EXCLUDED.libro_retirado;

-- Replica de estado en Catalogo: solo se aplica una version igual o mas nueva.
UPDATE $c.ejemplares e
SET estado = c.estado, version_circulacion = c.version
FROM $m.ejemplares_circulacion c
WHERE c.ejemplar_id = e.id AND e.version_circulacion <= c.version
  AND (e.estado <> c.estado OR e.version_circulacion <> c.version);

SELECT setval(pg_get_serial_sequence('$c.libros', 'id'), GREATEST((SELECT COALESCE(MAX(id), 0) FROM $c.libros), 1),
              (SELECT COUNT(*) > 0 FROM $c.libros));
SELECT setval(pg_get_serial_sequence('$c.ejemplares', 'id'), GREATEST((SELECT COALESCE(MAX(id), 0) FROM $c.ejemplares), 1),
              (SELECT COUNT(*) > 0 FROM $c.ejemplares));
SELECT setval(pg_get_serial_sequence('$c.materias', 'id'), GREATEST((SELECT COALESCE(MAX(id), 0) FROM $c.materias), 1),
              (SELECT COUNT(*) > 0 FROM $c.materias));

SELECT (SELECT COUNT(*) FROM origen_libros) AS libros_origen,
       (SELECT COUNT(*) FROM origen_libros) - (SELECT COUNT(*) FROM libros_comunes) AS libros_no_copiados,
       (SELECT COUNT(*) FROM origen_ejemplares) AS ejemplares_origen,
       (SELECT COUNT(*) FROM origen_ejemplares o WHERE NOT EXISTS (
            SELECT 1 FROM $c.ejemplares e WHERE e.id = o.id AND e.codigo = o.codigo)) AS ejemplares_no_copiados,
       (SELECT COUNT(*) FROM origen_materias) AS materias_origen,
       (SELECT COUNT(*) FROM $c.libros) AS libros_destino,
       (SELECT COUNT(*) FROM $c.ejemplares) AS ejemplares_destino,
       (SELECT COUNT(*) FROM $m.ejemplares_circulacion) AS circulacion_destino;
COMMIT;
"@
    $importar | & docker exec -i $Destino psql -X -U $DestinoUsuario -d $DestinoBase
    if ($LASTEXITCODE -ne 0) { throw "Falló la importación en $Destino (código $LASTEXITCODE)" }
    Write-Host "Listo. Si 'libros_no_copiados' o 'ejemplares_no_copiados' es mayor que 0, hay ids, ISBN, claves de Open Library o códigos que ya usaba otra fila en el destino: revísalos a mano."
}
finally {
    Remove-Item -Recurse -ErrorAction SilentlyContinue $temporal
    foreach ($tabla in $tablas.Keys) {
        & docker exec $Origen rm -f "/tmp/catalogo-$tabla.csv" 2>$null | Out-Null
        & docker exec $Destino rm -f "/tmp/catalogo-$tabla.csv" 2>$null | Out-Null
    }
}
