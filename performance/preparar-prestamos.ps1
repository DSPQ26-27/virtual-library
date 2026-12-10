param([string]$Salida = (Join-Path $PSScriptRoot 'target'), [ValidateRange(500,5000)][int]$CantidadUsuarios=500, [ValidateSet(10000,100000)][int]$LibrosEsperados=100000)
$ErrorActionPreference = 'Stop'
$OutputEncoding = [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
Set-Location $PSScriptRoot

& powershell -NoProfile -NonInteractive -File .\verificar-entorno.ps1
if ($LASTEXITCODE -ne 0) { throw 'No se prepararan prestamos sin verificar el entorno temporal.' }
$project = $env:BIBLIOTECA_PERF_PROJECT

# Preparar los datos en una transaccion sobre nuestra base temporal, antes de Gatling.
$sql = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'datos-prestamos.sql') -Raw
$resultado = $sql | & docker exec -i "$project-db-1" psql -X -qAt -U perf_user -d biblioteca_performance -v ON_ERROR_STOP=1 -v "estudiantes=$CantidadUsuarios" -v "catalogo=$LibrosEsperados"
if ($LASTEXITCODE -ne 0) { throw 'Fallo la preparacion SQL de ejemplares y prestamos.' }
$datos = $resultado | ConvertFrom-Json
$ejemplaresEsperados=[Math]::Max(1000,$CantidadUsuarios+200)
$cuentasEsperadas=$CantidadUsuarios-100
if ($datos.ejemplares -ne $ejemplaresEsperados -or $datos.disponibles -ne ($ejemplaresEsperados-300) -or $datos.prestados -ne 200 -or $datos.inactivos -ne 100 -or $datos.activos -ne 200 -or $datos.vencidos -ne 50 -or $datos.devueltos -ne 100 -or $datos.espera -ne 50 -or $datos.libroDisponibleId -le 0 -or $datos.libroEsperaId -le 0) {
    throw 'Los ejemplares, prestamos e historial no coinciden con el estado inicial esperado.'
}

New-Item -ItemType Directory -Path $Salida -Force | Out-Null
# Cuentas elegibles y libros exclusivos para que la carga no agote los datos por accidente.
$sqlCasos = @'
COPY (
  WITH alumnos AS (
    SELECT u.id, u.email, row_number() OVER (ORDER BY u.email) AS numero
    FROM usuarios.usuarios u WHERE u.rol='ESTUDIANTE' AND u.activo
      AND NOT EXISTS (SELECT 1 FROM prestamos.prestamos p WHERE p.usuario_id=u.id AND p.estado='ACTIVO' AND p.fecha_vencimiento<CURRENT_TIMESTAMP)
      AND NOT EXISTS (SELECT 1 FROM prestamos.solicitudes_espera s WHERE s.usuario_id=u.id AND s.estado='PENDIENTE')
  ), copias AS (
    SELECT libro_id, row_number() OVER (ORDER BY id) AS numero
    FROM catalogo.ejemplares WHERE activo AND estado='DISPONIBLE'
  )
  SELECT a.id AS "usuarioId", a.email, 'Rendimiento123!' AS password,
         c.libro_id AS "libroId", l.titulo, lower(l.titulo) AS "textoBusqueda",
         (SELECT libro_id FROM catalogo.ejemplares WHERE codigo='PERF-COPIA-701') AS "libroEsperaId"
  FROM alumnos a JOIN copias c ON c.numero=a.numero JOIN catalogo.libros l ON l.id=c.libro_id
  ORDER BY a.email
) TO STDOUT WITH CSV HEADER;
'@
$csv = $sqlCasos | & docker exec -i "$project-db-1" psql -X -qAt -U perf_user -d biblioteca_performance -v ON_ERROR_STOP=1
if ($LASTEXITCODE -ne 0) { throw 'No se pudieron obtener las cuentas de los recorridos.' }
$casos = @(($csv -join "`n") | ConvertFrom-Csv)
if ($casos.Count -ne $cuentasEsperadas -or @($casos.email | Sort-Object -Unique).Count -ne $cuentasEsperadas -or @($casos.libroId | Sort-Object -Unique).Count -ne $cuentasEsperadas) { throw "Se esperan $cuentasEsperadas cuentas elegibles con libros distintos." }
$casos | Select-Object *, @{Name='proyectoDocker';Expression={$project}} |
    ConvertTo-Json -Depth 3 | Set-Content -LiteralPath (Join-Path $Salida 'casos.json') -Encoding UTF8
@{ fecha=(Get-Date -Format o); proyectoDocker=$project; datos=$datos } |
    ConvertTo-Json -Depth 3 | Set-Content -LiteralPath (Join-Path $Salida 'prestamos.json') -Encoding UTF8
Write-Host "Datos verificados: $ejemplaresEsperados ejemplares, $cuentasEsperadas cuentas elegibles, 200 prestamos activos (50 vencidos), 100 devueltos y 50 solicitudes de espera."
