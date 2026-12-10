param([string]$Salida,[bool]$Fallo=$false)
$ErrorActionPreference='Stop'
$project=$env:BIBLIOTECA_PERF_PROJECT
if ($project -notmatch '^biblioteca-perf-[a-f0-9]{32}$') { throw 'Proyecto no permitido.' }
$contenedores=@(& docker ps -q --filter "label=com.docker.compose.project=$project")
if ($LASTEXITCODE -ne 0 -or $contenedores.Count -ne 6) { throw 'Se requieren los seis contenedores propios.' }
$catalogo="$project-catalogo-1"
$inspeccion=& docker inspect $catalogo
$c=($inspeccion -join "`n") | ConvertFrom-Json
if ($LASTEXITCODE -ne 0 -or $c.Config.Labels.'com.docker.compose.project' -ne $project -or $c.Config.Labels.'com.docker.compose.service' -ne 'catalogo') { throw 'Catalogo no permitido.' }
$parado=$false; $arrancado=$false; $recuperado=$false
try {
    $limite=(Get-Date).AddMinutes(5)
    while (!(Test-Path (Join-Path $Salida 'inicio.json'))) {
        if (Test-Path (Join-Path $Salida 'terminar')) { return }
        if ((Get-Date) -ge $limite) { throw 'Gatling no ha indicado el inicio.' }
        Start-Sleep 1
    }
    $inicio=[DateTimeOffset]::Parse((Get-Content (Join-Path $Salida 'inicio.json') -Raw | ConvertFrom-Json).inicio)
    'Antes' | Set-Content (Join-Path $Salida 'fase.txt')
    while (!(Test-Path (Join-Path $Salida 'terminar'))) {
        $segundos=([DateTimeOffset]::UtcNow-$inicio).TotalSeconds
        if ($Fallo -and !$parado -and !$arrancado -and $segundos -ge 120) {
            'Durante' | Set-Content (Join-Path $Salida 'fase.txt')
            & docker stop -t 10 $catalogo | Out-Null
            if ($LASTEXITCODE -ne 0) { throw 'No se pudo parar Catalogo.' }
            $parado=$true; $momentoParada=[DateTimeOffset]::UtcNow
            [pscustomobject]@{evento='parado';fecha=$momentoParada.ToString('o')} | Export-Csv (Join-Path $Salida 'eventos.csv') -NoTypeInformation -Append
        }
        if ($parado -and ([DateTimeOffset]::UtcNow-$momentoParada).TotalSeconds -ge 60) {
            & docker start $catalogo | Out-Null
            if ($LASTEXITCODE -ne 0) { throw 'No se pudo arrancar Catalogo.' }
            $parado=$false; $arrancado=$true
            [pscustomobject]@{evento='arrancado';fecha=[DateTimeOffset]::UtcNow.ToString('o')} | Export-Csv (Join-Path $Salida 'eventos.csv') -NoTypeInformation -Append
        }
        if ($arrancado -and !$recuperado) {
            try {
                $salud=Invoke-RestMethod "$env:BIBLIOTECA_PERF_URL/api/health" -TimeoutSec 3
                if ($salud.estado -eq 'UP') {
                    'Recuperacion' | Set-Content (Join-Path $Salida 'fase.txt')
                    $recuperado=$true
                    [pscustomobject]@{evento='recuperado';fecha=[DateTimeOffset]::UtcNow.ToString('o')} | Export-Csv (Join-Path $Salida 'eventos.csv') -NoTypeInformation -Append
                }
            } catch {}
        }
        $conexiones=& docker exec "$project-db-1" psql -X -qAt -U perf_user -d biblioteca_performance -c "SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND pid<>pg_backend_pid();"
        if ($LASTEXITCODE -ne 0) { throw 'No se pudieron medir conexiones.' }
        $vivos=@(& docker ps -q --filter "label=com.docker.compose.project=$project")
        if (!$vivos.Count) { throw 'No hay contenedores propios activos.' }
        $stats=& docker stats --no-stream --format '{{json .}}' @vivos
        if ($LASTEXITCODE -ne 0) { throw 'No se pudo medir Docker.' }
        foreach ($linea in $stats) {
            $r=$linea | ConvertFrom-Json
            [pscustomobject]@{fecha=[DateTimeOffset]::UtcNow.ToString('o');segundos=[math]::Round($segundos,1);contenedor=$r.Name;cpuPorcentaje=[double]::Parse($r.CPUPerc.TrimEnd('%'),[Globalization.CultureInfo]::InvariantCulture);memoria=$r.MemUsage;conexionesPostgreSQL=[int]($conexiones -join '')} |
                Export-Csv (Join-Path $Salida 'recursos.csv') -Append -NoTypeInformation
        }
        Start-Sleep 5
    }
} finally {
    if ($parado) { & docker start $catalogo | Out-Null }
}
