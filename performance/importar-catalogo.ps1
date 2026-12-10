param(
    [ValidateRange(1,60)][int]$EsperaMinutos = 10,
    [string]$Salida = (Join-Path $PSScriptRoot 'target')
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

& powershell -NoProfile -NonInteractive -File .\verificar-entorno.ps1
if ($LASTEXITCODE -ne 0) { throw 'No se importaran datos sin verificar el entorno temporal.' }
$project = $env:BIBLIOTECA_PERF_PROJECT
$url = $env:BIBLIOTECA_PERF_URL

function Ejecutar-Sql([string]$sql) {
    $resultado = $sql | & docker exec -i "$project-db-1" psql -X -qAt -U perf_user -d biblioteca_performance -v ON_ERROR_STOP=1
    if ($LASTEXITCODE -ne 0) { throw 'Fallo la comprobacion de la base temporal.' }
    return $resultado
}

# Exigir una base nueva antes de crear la cuenta y lanzar la importacion.
$total = Ejecutar-Sql 'SELECT (SELECT count(*) FROM usuarios.usuarios) + (SELECT count(*) FROM catalogo.libros) + (SELECT count(*) FROM catalogo.ejemplares) + (SELECT count(*) FROM prestamos.ejemplares_circulacion) + (SELECT count(*) FROM prestamos.prestamos) + (SELECT count(*) FROM prestamos.solicitudes_espera);'
if ($total -ne '0') { throw 'La importacion de rendimiento necesita un entorno nuevo sin datos.' }
$archivo = Join-Path $PSScriptRoot '../catalogo/catalogo_100k.zip'
$huella = (Get-FileHash -LiteralPath $archivo -Algorithm SHA256).Hash
$datos = @{ nombre='Bibliotecario rendimiento'; email='importacion-perf@example.test'; password='Importacion123!' }
$alta = Invoke-WebRequest -Method Post -Uri "$url/api/auth/register" -UseBasicParsing -ContentType 'application/json' -Body ($datos | ConvertTo-Json -Compress) -TimeoutSec 30
$registrado = $alta.Content | ConvertFrom-Json
if ($alta.StatusCode -ne 201 -or $registrado.id -le 0 -or $registrado.email -cne $datos.email) { throw 'No se pudo crear la cuenta temporal de importacion.' }
# Solo en esta base aislada: dar a la cuenta el permiso requerido por la API.
$id = Ejecutar-Sql "UPDATE usuarios.usuarios SET rol='BIBLIOTECARIO' WHERE email='importacion-perf@example.test' RETURNING id;"
if ([string]$id -ne [string]$registrado.id) { throw 'No se pudo preparar el bibliotecario temporal.' }

$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$autenticado = $false
try {
    $csrf = Invoke-RestMethod -Uri "$url/api/auth/csrf" -WebSession $session -TimeoutSec 30
    $login = @{ email=$datos.email; password=$datos.password } | ConvertTo-Json -Compress
    $usuario = Invoke-RestMethod -Method Post -Uri "$url/api/auth/login" -WebSession $session -Headers @{'X-CSRF-TOKEN'=$csrf.token} -ContentType 'application/json' -Body $login -TimeoutSec 30
    $autenticado = $true
    if ($usuario.email -cne $datos.email -or 'LIBRARIAN' -notin @($usuario.roles)) { throw 'La cuenta no tiene el rol de bibliotecario.' }
    $csrf = Invoke-RestMethod -Uri "$url/api/auth/csrf" -WebSession $session -TimeoutSec 30
    $respuesta = Invoke-WebRequest -Method Post -Uri "$url/api/importaciones" -WebSession $session -Headers @{'X-CSRF-TOKEN'=$csrf.token} -UseBasicParsing -TimeoutSec 30
    $importacion = $respuesta.Content | ConvertFrom-Json
    if ($respuesta.StatusCode -ne 202 -or $importacion.id -le 0) { throw 'No se pudo lanzar la importacion.' }

    # La API trabaja en segundo plano: esperar un resultado, no solo el HTTP 202.
    $limite = (Get-Date).AddMinutes($EsperaMinutos)
    $ultimoProgreso = -1
    do {
        $estado = Invoke-RestMethod -Uri "$url/api/importaciones/$($importacion.id)" -WebSession $session -TimeoutSec 30
        if ($estado.estado -eq 'FALLIDA') { throw "Importacion fallida: $($estado.errores -join '; ')" }
        if ($estado.estado -notin @('PENDIENTE','EN_CURSO','COMPLETADA')) { throw 'Estado de importacion desconocido.' }
        if ($estado.filasProcesadas -ne $ultimoProgreso) {
            Write-Host "Importacion: $($estado.filasProcesadas) / 100000 libros procesados."
            $ultimoProgreso = $estado.filasProcesadas
        }
        if ($estado.estado -eq 'COMPLETADA') { break }
        if ((Get-Date) -ge $limite) { throw "La importacion supera los $EsperaMinutos minutos de espera." }
        Start-Sleep -Seconds 2
    } while ($true)
    if ($estado.filasTotales -ne 100000 -or $estado.filasProcesadas -ne 100000 -or $estado.librosInsertados -ne 100000 -or $estado.librosExistentes -ne 0 -or @($estado.errores).Count -ne 0) {
        throw 'El resumen de importacion no coincide con los 100000 libros esperados.'
    }

    $comprobacion = (Ejecutar-Sql @'
SELECT json_build_object(
  'libros', (SELECT count(*) FROM catalogo.libros),
  'librosValidos', (SELECT count(*) FROM catalogo.libros WHERE origen='OPEN_LIBRARY'
    AND isbn IS NOT NULL AND openlibrary_key IS NOT NULL AND titulo<>'' AND autor<>''),
  'ejemplares', (SELECT count(*) FROM catalogo.ejemplares),
  'circulacion', (SELECT count(*) FROM prestamos.ejemplares_circulacion)
);
'@) | ConvertFrom-Json
    if ($comprobacion.libros -ne 100000 -or $comprobacion.librosValidos -ne 100000 -or $comprobacion.ejemplares -ne 0 -or $comprobacion.circulacion -ne 0 -or $estado.ejemplaresSincronizados -ne 0) {
        throw 'Las tablas no coinciden con la importacion de fichas de libros esperada.'
    }
    $catalogo = Invoke-RestMethod -Uri "$url/api/libros?page=0&size=1" -WebSession $session -TimeoutSec 30
    if ($catalogo.totalElements -ne 100000 -or @($catalogo.content).Count -ne 1) { throw 'La API de catalogo no devuelve los 100000 libros.' }

    New-Item -ItemType Directory -Path $Salida -Force | Out-Null
    @{ fecha=(Get-Date -Format o); proyectoDocker=$project; zipSha256=$huella; importacion=$estado; comprobacion=$comprobacion } |
        ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $Salida 'catalogo.json') -Encoding UTF8
    Write-Host 'Catalogo verificado: 100000 libros importados y visibles por la API. Los ejemplares se prepararan despues.'
} finally {
    if ($autenticado) {
        try {
            $csrf = Invoke-RestMethod -Uri "$url/api/auth/csrf" -WebSession $session -TimeoutSec 30
            Invoke-RestMethod -Method Post -Uri "$url/api/auth/logout" -WebSession $session -Headers @{'X-CSRF-TOKEN'=$csrf.token} -TimeoutSec 30 | Out-Null
        } catch { Write-Warning 'No se pudo cerrar la sesion temporal de importacion.' }
    }
}
