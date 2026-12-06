<#
.SYNOPSIS
    Copia la tabla de usuarios del monolito (base biblioteca_db, compose.yml) al esquema
    "usuarios" de la base única "biblioteca" (compose.microservicios.yml).

.DESCRIPTION
    1. Exporta id, nombre, email, password_hash, rol y activo a CSV (UTF-8) dentro del
       contenedor de origen con \copy.
    2. Copia el CSV al contenedor de destino con docker cp.
    3. Inserta en usuarios.usuarios conservando los ids (préstamos y solicitudes guardan
       usuario_id) con ON CONFLICT DO NOTHING, y recoloca la secuencia del id.

    Es idempotente: se puede repetir sin duplicar filas. Requisito: usuarios-service ya ha
    arrancado una vez contra el destino (Flyway V1 crea usuarios.usuarios).
    Tras comprobar la copia, la tabla antigua del monolito se puede borrar en una migración
    posterior (la V14 del monolito solo eliminó las claves foráneas hacia ella).

.EXAMPLE
    .\scripts\migrar-usuarios.ps1
    .\scripts\migrar-usuarios.ps1 -Origen biblioteca-postgres -Destino biblioteca-ms-postgres
#>
param(
    [string]$Origen = "biblioteca-postgres",
    [string]$OrigenBase = "biblioteca_db",
    [string]$OrigenUsuario = "biblioteca_user",
    [string]$OrigenEsquema = "public",
    [string]$Destino = "biblioteca-ms-postgres",
    [string]$DestinoBase = "biblioteca",
    [string]$DestinoUsuario = "biblioteca_admin"
)

$ErrorActionPreference = "Stop"

# Función simple (sin param): así "-v", "-U" o "-d" llegan a docker y no se toman por
# parámetros comunes de PowerShell (-Verbose, -Debug...).
function Invoke-Docker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Falló: docker $($args -join ' ')" }
}

$csvLocal = Join-Path ([System.IO.Path]::GetTempPath()) "usuarios-migracion-$PID.csv"
$csvContenedor = "/tmp/usuarios-migracion.csv"

try {
    Write-Host "Exportando $OrigenEsquema.usuarios desde $Origen/$OrigenBase..."
    $exportar = "\copy (SELECT id, nombre, email, password_hash, rol, activo FROM $OrigenEsquema.usuarios ORDER BY id) " +
        "TO '$csvContenedor' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')"
    Invoke-Docker exec $Origen psql -v ON_ERROR_STOP=1 -U $OrigenUsuario -d $OrigenBase -c $exportar

    Invoke-Docker cp "${Origen}:$csvContenedor" $csvLocal
    Invoke-Docker cp $csvLocal "${Destino}:$csvContenedor"

    Write-Host "Importando en $Destino/$DestinoBase (usuarios.usuarios)..."
    # Solo ASCII en este bloque: PowerShell 5.1 lo envía a psql con la codificación de la consola.
    $importar = @"
BEGIN;
CREATE TEMP TABLE usuarios_origen (
    id BIGINT, nombre VARCHAR(100), email VARCHAR(254), password_hash VARCHAR(255),
    rol VARCHAR(30), activo BOOLEAN) ON COMMIT DROP;
\copy usuarios_origen FROM '$csvContenedor' WITH (FORMAT csv, HEADER, ENCODING 'UTF8')
INSERT INTO usuarios.usuarios (id, nombre, email, password_hash, rol, activo)
SELECT id, nombre, email, password_hash, rol, activo FROM usuarios_origen ORDER BY id
ON CONFLICT DO NOTHING;
SELECT setval(pg_get_serial_sequence('usuarios.usuarios', 'id'),
              GREATEST((SELECT COALESCE(MAX(id), 0) FROM usuarios.usuarios), 1),
              (SELECT COUNT(*) > 0 FROM usuarios.usuarios));
SELECT (SELECT COUNT(*) FROM usuarios_origen) AS origen,
       (SELECT COUNT(*) FROM usuarios.usuarios) AS destino,
       (SELECT COUNT(*) FROM usuarios_origen o WHERE NOT EXISTS (
            SELECT 1 FROM usuarios.usuarios d WHERE d.id = o.id AND d.email = o.email)) AS no_copiados;
COMMIT;
"@
    $importar | & docker exec -i $Destino psql -v ON_ERROR_STOP=1 -U $DestinoUsuario -d $DestinoBase
    if ($LASTEXITCODE -ne 0) { throw "Falló la importación en $Destino" }
    Write-Host "Listo. Si 'no_copiados' es mayor que 0, hay ids o emails que ya existían en el destino (por ejemplo, los usuarios de ejemplo del perfil dev): revísalos a mano."
}
finally {
    Remove-Item -ErrorAction SilentlyContinue $csvLocal
    & docker exec $Origen rm -f $csvContenedor 2>$null | Out-Null
    & docker exec $Destino rm -f $csvContenedor 2>$null | Out-Null
}
