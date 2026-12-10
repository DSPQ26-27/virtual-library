param([string]$Salida = (Join-Path $PSScriptRoot 'target'), [ValidateRange(500,5000)][int]$Cantidad=500, [ValidateSet(10000,100000)][int]$LibrosEsperados=100000)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

& powershell -NoProfile -NonInteractive -File .\verificar-entorno.ps1
if ($LASTEXITCODE -ne 0) { throw 'No se crearan estudiantes sin verificar el entorno temporal.' }
$project = $env:BIBLIOTECA_PERF_PROJECT
$url = $env:BIBLIOTECA_PERF_URL

function Ejecutar-Sql([string]$sql) {
    $resultado = $sql | & docker exec -i "$project-db-1" psql -X -qAt -U perf_user -d biblioteca_performance -v ON_ERROR_STOP=1
    if ($LASTEXITCODE -ne 0) { throw 'Fallo la comprobacion de los estudiantes.' }
    return $resultado
}

# Estado esperado justo despues de importar: catalogo completo y solo el bibliotecario.
$inicial = (Ejecutar-Sql @'
SELECT json_build_object(
  'libros', (SELECT count(*) FROM catalogo.libros),
  'usuarios', (SELECT count(*) FROM usuarios.usuarios),
  'bibliotecarios', (SELECT count(*) FROM usuarios.usuarios
    WHERE email='importacion-perf@example.test' AND rol='BIBLIOTECARIO' AND activo),
  'prestamos', (SELECT count(*) FROM prestamos.prestamos),
  'espera', (SELECT count(*) FROM prestamos.solicitudes_espera)
);
'@) | ConvertFrom-Json
if ($inicial.libros -ne $LibrosEsperados -or $inicial.usuarios -ne 1 -or $inicial.bibliotecarios -ne 1 -or $inicial.prestamos -ne 0 -or $inicial.espera -ne 0) {
    throw 'Prepare primero un entorno nuevo con el catalogo importado y sin estudiantes.'
}

# Registrar antes de medir: la API calcula el hash BCrypt de cada contrasena.
$usuarios = @(foreach ($numero in 1..$Cantidad) {
    $datos = @{
        nombre = 'Estudiante rendimiento {0:D4}' -f $numero
        email = 'estudiante{0:D4}@performance.test' -f $numero
        password = 'Rendimiento123!'
    }
    $respuesta = Invoke-WebRequest -Method Post -Uri "$url/api/auth/register" -UseBasicParsing -ContentType 'application/json' -Body ($datos | ConvertTo-Json -Compress) -TimeoutSec 30
    $usuario = $respuesta.Content | ConvertFrom-Json
    if ($respuesta.StatusCode -ne 201 -or $usuario.id -le 0 -or $usuario.email -cne $datos.email) {
        throw "No se pudo registrar correctamente al estudiante $numero."
    }
    [pscustomobject]@{ id=$usuario.id; email=$usuario.email; password=$datos.password }
    if ($numero % 50 -eq 0) { Write-Host "Estudiantes registrados: $numero / $Cantidad." }
})

$final = (Ejecutar-Sql @'
SELECT json_build_object(
  'usuarios', (SELECT count(*) FROM usuarios.usuarios),
  'estudiantes', (SELECT count(*) FROM usuarios.usuarios WHERE rol='ESTUDIANTE'),
  'validos', (SELECT count(*) FROM usuarios.usuarios WHERE rol='ESTUDIANTE' AND activo
    AND email ~ '^estudiante[0-9]{4}@performance[.]test$' AND password_hash LIKE '$2%')
);
'@) | ConvertFrom-Json
if ($usuarios.Count -ne $Cantidad -or @($usuarios.id | Sort-Object -Unique).Count -ne $Cantidad -or @($usuarios.email | Sort-Object -Unique).Count -ne $Cantidad -or $final.usuarios -ne ($Cantidad+1) -or $final.estudiantes -ne $Cantidad -or $final.validos -ne $Cantidad) {
    throw "Los estudiantes registrados no coinciden con los $Cantidad esperados."
}

New-Item -ItemType Directory -Path $Salida -Force | Out-Null
$usuarios | Export-Csv -LiteralPath (Join-Path $Salida 'usuarios.csv') -NoTypeInformation -Encoding UTF8
Write-Host "Usuarios verificados: $Cantidad estudiantes activos con contrasenas BCrypt y un bibliotecario de importacion."
