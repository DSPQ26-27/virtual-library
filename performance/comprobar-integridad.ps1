$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$project=$env:BIBLIOTECA_PERF_PROJECT
if ($project -notmatch '^biblioteca-perf-[a-f0-9]{32}$') { throw 'Proyecto temporal no valido.' }
$inspeccion=& docker inspect "$project-db-1"
if ($LASTEXITCODE -ne 0) { throw 'No se encuentra la base temporal.' }
$db=($inspeccion -join "`n") | ConvertFrom-Json
if ($db.Config.Labels.'com.docker.compose.project' -ne $project -or
    $db.Config.Env -notcontains 'POSTGRES_DB=biblioteca_performance' -or
    $db.Config.Env -notcontains 'POSTGRES_USER=perf_user') { throw 'Base de datos no permitida.' }

$sql=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'comprobar-integridad.sql') -Raw
$limite=(Get-Date).AddSeconds(30)
do {
    $json=$sql | & docker exec -i "$project-db-1" psql -X -qAt -U perf_user -d biblioteca_performance -v ON_ERROR_STOP=1
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo comprobar la integridad.' }
    $datos=($json -join "`n") | ConvertFrom-Json
    # El outbox replica de forma asincrona: esperar fuera del intervalo medido.
    if (($datos.outboxPendiente -eq 0 -and $datos.replicasPendientes -eq 0) -or (Get-Date) -ge $limite) { break }
    Start-Sleep -Seconds 2
} while ($true)
$correcta=@($datos.PSObject.Properties | Where-Object { $_.Value -ne 0 }).Count -eq 0
@{ correcta=$correcta; comprobaciones=$datos } | ConvertTo-Json -Depth 3 |
    Set-Content -LiteralPath (Join-Path $PSScriptRoot 'target/integridad.json') -Encoding UTF8
if (!$correcta) { Write-Warning 'La comprobacion final detecta incoherencias o replicas sin actualizar. Revisar integridad.json.' }
