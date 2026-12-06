<#
.SYNOPSIS
    Copia la circulación, los préstamos, la lista de espera y los avisos pendientes del outbox del
    antiguo monolito al esquema "prestamos" de prestamos-service.

.DESCRIPTION
    Origen por defecto: el esquema de transición "monolito" de la base única "biblioteca"
    (compose.microservicios.yml antes de #103). También sirve para la base clásica (compose.yml):
    -Origen biblioteca-postgres -OrigenBase biblioteca_db -OrigenUsuario biblioteca_user -OrigenEsquema public.
    El origen necesita al menos la V13 del monolito (prestamos con renovaciones, solicitudes_espera).

    1. Exporta a CSV (UTF-8) dentro del contenedor de origen con \copy:
       - ejemplares_circulacion; si el origen no la tiene (anterior a la V15), se reconstruye como hacía
         la V15: una fila por ejemplar, PRESTADO si tiene un préstamo ACTIVO, con su código;
       - prestamos, solicitudes_espera y, si existe, outbox_ejemplares.
    2. Copia los CSV al contenedor de destino con docker cp.
    3. En una sola transacción, con el superusuario del destino:
       - circulación: inserta las copias que falten; una copia que ya existe solo se actualiza si el
         origen trae una versión igual o más nueva y en el destino no tiene préstamo activo;
       - préstamos y solicitudes CONSERVANDO LOS IDS, con ON CONFLICT DO NOTHING (un préstamo cuyo
         ejemplar no está en la circulación del destino no se copia y se informa);
       - avisos del outbox: se conserva el más nuevo por ejemplar;
       - recoloca las secuencias de prestamos y solicitudes_espera.

    Es idempotente: se puede repetir sin duplicar filas. Requisito: prestamos-service ya ha arrancado una
    vez contra el destino (Flyway crea prestamos.*). Orden recomendado con datos antiguos:
    migrar-usuarios.ps1 (solo desde la base clásica), migrar-prestamos.ps1, migrar-catalogo.ps1 y, al
    final, limpiar-esquema-monolito.ps1.

.EXAMPLE
    .\scripts\migrar-prestamos.ps1
    .\scripts\migrar-prestamos.ps1 -Origen biblioteca-postgres -OrigenBase biblioteca_db -OrigenUsuario biblioteca_user -OrigenEsquema public
#>
param(
    [string]$Origen = "biblioteca-ms-postgres",
    [string]$OrigenBase = "biblioteca",
    [string]$OrigenUsuario = "biblioteca_admin",
    [string]$OrigenEsquema = "monolito",
    [string]$Destino = "biblioteca-ms-postgres",
    [string]$DestinoBase = "biblioteca",
    [string]$DestinoUsuario = "biblioteca_admin",
    [string]$EsquemaPrestamos = "prestamos"
)

$ErrorActionPreference = "Stop"

foreach ($nombre in @($OrigenEsquema, $EsquemaPrestamos)) {
    if ($nombre -notmatch '^[a-z_][a-z0-9_]*$') { throw "Nombre de esquema no válido: $nombre" }
}

# Función simple (sin param): así "-v", "-U" o "-d" llegan a docker y no se toman por
# parámetros comunes de PowerShell (-Verbose, -Debug...).
function Invoke-Docker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Falló: docker $($args -join ' ')" }
}

function Test-TablaOrigen([string]$tabla) {
    $existe = & docker exec $Origen psql -X -U $OrigenUsuario -d $OrigenBase -tAc "SELECT to_regclass('$OrigenEsquema.$tabla') IS NOT NULL"
    if ($LASTEXITCODE -ne 0) { throw "No se pudo consultar $Origen/$OrigenBase" }
    return ($existe | Out-String).Trim() -eq 't'
}

$o = $OrigenEsquema
$conCirculacion = Test-TablaOrigen "ejemplares_circulacion"
$conOutbox = Test-TablaOrigen "outbox_ejemplares"

$circulacion = if ($conCirculacion) {
    # Sin la columna codigo (anterior a la V16) ni tabla ejemplares: el código queda vacío.
    "SELECT ejemplar_id, libro_id, activo, libro_retirado, estado, version, NULL AS codigo " +
    "FROM $o.ejemplares_circulacion ORDER BY ejemplar_id"
} else {
    Write-Host "El origen no tiene ejemplares_circulacion (anterior a la V15): se reconstruye desde ejemplares y prestamos."
    "SELECT e.id, e.libro_id, e.activo, l.retirado, " +
    "CASE WHEN EXISTS (SELECT 1 FROM $o.prestamos p WHERE p.ejemplar_id = e.id AND p.estado = 'ACTIVO') THEN 'PRESTADO' ELSE 'DISPONIBLE' END, " +
    "0, e.codigo FROM $o.ejemplares e JOIN $o.libros l ON l.id = e.libro_id ORDER BY e.id"
}
# La columna codigo de la circulación es de la V16; si existe se exporta tal cual.
if ($conCirculacion) {
    $tieneCodigo = & docker exec $Origen psql -X -U $OrigenUsuario -d $OrigenBase -tAc "SELECT count(*) FROM information_schema.columns WHERE table_schema = '$o' AND table_name = 'ejemplares_circulacion' AND column_name = 'codigo'"
    if (($tieneCodigo | Out-String).Trim() -eq '1') {
        $circulacion = "SELECT ejemplar_id, libro_id, activo, libro_retirado, estado, version, codigo FROM $o.ejemplares_circulacion ORDER BY ejemplar_id"
    } elseif (Test-TablaOrigen "ejemplares") {
        $circulacion = "SELECT c.ejemplar_id, c.libro_id, c.activo, c.libro_retirado, c.estado, c.version, e.codigo " +
            "FROM $o.ejemplares_circulacion c LEFT JOIN $o.ejemplares e ON e.id = c.ejemplar_id ORDER BY c.ejemplar_id"
    }
}

$tablas = [ordered]@{
    circulacion = $circulacion
    prestamos   = "SELECT id, ejemplar_id, usuario_id, fecha_prestamo, fecha_devolucion, fecha_vencimiento, estado, numero_renovaciones FROM $o.prestamos ORDER BY id"
    solicitudes = "SELECT id, libro_id, usuario_id, fecha_solicitud, estado FROM $o.solicitudes_espera ORDER BY id"
    outbox      = if ($conOutbox) { "SELECT ejemplar_id, libro_id, estado, version, creado_en FROM $o.outbox_ejemplares ORDER BY ejemplar_id" }
                  else { "SELECT NULL::bigint AS ejemplar_id, NULL::bigint AS libro_id, NULL::varchar AS estado, NULL::bigint AS version, NULL::timestamp AS creado_en WHERE FALSE" }
}
$temporal = Join-Path ([System.IO.Path]::GetTempPath()) "prestamos-migracion-$PID"

try {
    New-Item -ItemType Directory -Force $temporal | Out-Null
    foreach ($tabla in $tablas.Keys) {
        Write-Host "Exportando $tabla desde $Origen/$OrigenBase ($o)..."
        $exportar = "\copy ($($tablas[$tabla])) TO '/tmp/prestamos-$tabla.csv' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')"
        Invoke-Docker exec $Origen psql -v ON_ERROR_STOP=1 -U $OrigenUsuario -d $OrigenBase -c $exportar
        $local = Join-Path $temporal "$tabla.csv"
        Invoke-Docker cp "${Origen}:/tmp/prestamos-$tabla.csv" $local
        Invoke-Docker cp $local "${Destino}:/tmp/prestamos-$tabla.csv"
    }

    Write-Host "Importando en $Destino/$DestinoBase (esquema $EsquemaPrestamos)..."
    $p = $EsquemaPrestamos
    # Solo ASCII en este bloque: PowerShell 5.1 lo envía a psql con la codificación de la consola.
    $importar = @"
\set ON_ERROR_STOP 1
SELECT CASE WHEN to_regclass('$p.prestamos') IS NULL OR to_regclass('$p.ejemplares_circulacion') IS NULL
            THEN 'FALTAN TABLAS: arranca prestamos-service una vez antes de migrar' END AS aviso
\gset
\if :{?aviso}
\echo :aviso
DO `$`$ BEGIN RAISE EXCEPTION 'Faltan las tablas de destino'; END `$`$;
\endif
BEGIN;
CREATE TEMP TABLE origen_circulacion (
    ejemplar_id BIGINT, libro_id BIGINT, activo BOOLEAN, libro_retirado BOOLEAN, estado VARCHAR(20),
    version BIGINT, codigo VARCHAR(50)) ON COMMIT DROP;
CREATE TEMP TABLE origen_prestamos (
    id BIGINT, ejemplar_id BIGINT, usuario_id BIGINT, fecha_prestamo TIMESTAMP, fecha_devolucion TIMESTAMP,
    fecha_vencimiento TIMESTAMP, estado VARCHAR(20), numero_renovaciones INTEGER) ON COMMIT DROP;
CREATE TEMP TABLE origen_solicitudes (
    id BIGINT, libro_id BIGINT, usuario_id BIGINT, fecha_solicitud TIMESTAMP, estado VARCHAR(20)) ON COMMIT DROP;
CREATE TEMP TABLE origen_outbox (
    ejemplar_id BIGINT, libro_id BIGINT, estado VARCHAR(20), version BIGINT, creado_en TIMESTAMP) ON COMMIT DROP;
\copy origen_circulacion FROM '/tmp/prestamos-circulacion.csv' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')
\copy origen_prestamos FROM '/tmp/prestamos-prestamos.csv' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')
\copy origen_solicitudes FROM '/tmp/prestamos-solicitudes.csv' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')
\copy origen_outbox FROM '/tmp/prestamos-outbox.csv' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')

-- Circulacion: inserta las copias que faltan; una copia existente solo se actualiza con una version igual
-- o mas nueva y si en el destino no tiene prestamo activo.
INSERT INTO $p.ejemplares_circulacion AS ec (ejemplar_id, libro_id, activo, libro_retirado, estado, version, codigo)
SELECT ejemplar_id, libro_id, COALESCE(activo, TRUE), COALESCE(libro_retirado, FALSE), COALESCE(estado, 'DISPONIBLE'),
       COALESCE(version, 0), codigo
FROM origen_circulacion ORDER BY ejemplar_id
ON CONFLICT (ejemplar_id) DO UPDATE
SET libro_id = EXCLUDED.libro_id, activo = EXCLUDED.activo, libro_retirado = EXCLUDED.libro_retirado,
    estado = EXCLUDED.estado, version = EXCLUDED.version, codigo = COALESCE(EXCLUDED.codigo, ec.codigo)
WHERE ec.version <= EXCLUDED.version
  AND NOT EXISTS (SELECT 1 FROM $p.prestamos d WHERE d.ejemplar_id = ec.ejemplar_id AND d.estado = 'ACTIVO');

INSERT INTO $p.prestamos (id, ejemplar_id, usuario_id, fecha_prestamo, fecha_devolucion, fecha_vencimiento, estado,
                          numero_renovaciones)
SELECT o.id, o.ejemplar_id, o.usuario_id, o.fecha_prestamo, o.fecha_devolucion, o.fecha_vencimiento, o.estado,
       COALESCE(o.numero_renovaciones, 0)
FROM origen_prestamos o
WHERE EXISTS (SELECT 1 FROM $p.ejemplares_circulacion c WHERE c.ejemplar_id = o.ejemplar_id)
ORDER BY o.id
ON CONFLICT DO NOTHING;

INSERT INTO $p.solicitudes_espera (id, libro_id, usuario_id, fecha_solicitud, estado)
SELECT id, libro_id, usuario_id, fecha_solicitud, estado FROM origen_solicitudes ORDER BY id
ON CONFLICT DO NOTHING;

INSERT INTO $p.outbox_ejemplares AS ob (ejemplar_id, libro_id, estado, version, creado_en)
SELECT o.ejemplar_id, o.libro_id, o.estado, o.version, COALESCE(o.creado_en, CURRENT_TIMESTAMP)
FROM origen_outbox o
ON CONFLICT (ejemplar_id) DO UPDATE
SET libro_id = EXCLUDED.libro_id, estado = EXCLUDED.estado, version = EXCLUDED.version
WHERE ob.version < EXCLUDED.version;

SELECT setval(pg_get_serial_sequence('$p.prestamos', 'id'), GREATEST((SELECT COALESCE(MAX(id), 0) FROM $p.prestamos), 1),
              (SELECT COUNT(*) > 0 FROM $p.prestamos));
SELECT setval(pg_get_serial_sequence('$p.solicitudes_espera', 'id'), GREATEST((SELECT COALESCE(MAX(id), 0) FROM $p.solicitudes_espera), 1),
              (SELECT COUNT(*) > 0 FROM $p.solicitudes_espera));

SELECT (SELECT COUNT(*) FROM origen_circulacion) AS circulacion_origen,
       (SELECT COUNT(*) FROM origen_circulacion o WHERE NOT EXISTS (
            SELECT 1 FROM $p.ejemplares_circulacion c WHERE c.ejemplar_id = o.ejemplar_id)) AS circulacion_no_copiada,
       (SELECT COUNT(*) FROM origen_prestamos) AS prestamos_origen,
       (SELECT COUNT(*) FROM origen_prestamos o WHERE NOT EXISTS (
            SELECT 1 FROM $p.prestamos d WHERE d.id = o.id AND d.ejemplar_id = o.ejemplar_id
              AND d.usuario_id = o.usuario_id)) AS prestamos_no_copiados,
       (SELECT COUNT(*) FROM origen_solicitudes) AS solicitudes_origen,
       (SELECT COUNT(*) FROM origen_solicitudes o WHERE NOT EXISTS (
            SELECT 1 FROM $p.solicitudes_espera d WHERE d.id = o.id AND d.libro_id = o.libro_id
              AND d.usuario_id = o.usuario_id)) AS solicitudes_no_copiadas,
       (SELECT COUNT(*) FROM origen_outbox) AS avisos_outbox_origen;
COMMIT;
"@
    $importar | & docker exec -i $Destino psql -X -U $DestinoUsuario -d $DestinoBase
    if ($LASTEXITCODE -ne 0) { throw "Falló la importación en $Destino (código $LASTEXITCODE)" }
    Write-Host "Listo. Si alguna columna '*_no_copiad*' es mayor que 0, hay ids que ya usaba otra fila en el destino o préstamos de copias que no están en su circulación: revísalos a mano antes de limpiar el esquema antiguo."
}
finally {
    Remove-Item -Recurse -ErrorAction SilentlyContinue $temporal
    foreach ($tabla in $tablas.Keys) {
        & docker exec $Origen rm -f "/tmp/prestamos-$tabla.csv" 2>$null | Out-Null
        & docker exec $Destino rm -f "/tmp/prestamos-$tabla.csv" 2>$null | Out-Null
    }
}
