param(
    [Parameter(Mandatory=$true)][ValidatePattern('^(smoke|carga-[0-9]+|estres|resistencia|escala-10000|escala-100000|fallo-catalogo)$')][string]$Caso,
    [Parameter(Mandatory=$true)][ValidateSet('Smoke','Carga','Estres','Resistencia','Escalabilidad','Fallo')][string]$Modo,
    [int]$CodigoMaven, [int]$Usuarios, [int]$Duracion
)
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$informe = Get-ChildItem (Join-Path $PSScriptRoot 'target/gatling') -Filter index.html -Recurse |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (!$informe) { throw 'No hay informe Gatling: revisar target/gatling.log. No se considera degradacion.' }
$texto = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'target/gatling.log') -Raw
$texto = [regex]::Replace($texto, '\x1b\[[0-9;]*m', '')

function Ultima-Cifra([string]$patron) {
    $coincidencias = [regex]::Matches($texto,$patron,[Text.RegularExpressions.RegexOptions]::Multiline)
    if (!$coincidencias.Count) { throw "No se puede extraer una metrica: $patron" }
    $valor=$coincidencias[$coincidencias.Count-1].Groups[1].Value
    # Solo el contador de errores admite '-': significa que no hubo eventos KO.
    if ($valor -eq '-') { return 0 }
    return [double]::Parse($valor.Replace(',',''),[Globalization.CultureInfo]::InvariantCulture)
}
$total=Ultima-Cifra '^> request count\s+\|\s*([0-9,]+)'
$fallidas=Ultima-Cifra '^> request count\s+\|\s*[0-9,]+\s*\|\s*(?:[0-9,]+|-)\s*\|\s*([0-9,]+|-)'
$p95=Ultima-Cifra '^> response time 95th percentile \(ms\)\s+\|\s*([0-9,.]+)'
$p99=Ultima-Cifra '^> response time 99th percentile \(ms\)\s+\|\s*([0-9,.]+)'
$rps=Ultima-Cifra '^> mean throughput \(rps\)\s+\|\s*([0-9,.]+)'
if ($total -le 0) { throw 'El informe no contiene peticiones.' }
$estado = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'target/estado-ejecucion.json') -Raw | ConvertFrom-Json
$integridad = if (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'target/integridad.json')) {
    Get-Content -LiteralPath (Join-Path $PSScriptRoot 'target/integridad.json') -Raw | ConvertFrom-Json
} else { @{correcta=$false; motivo='No se pudo comprobar la base despues de Gatling.'} }
$valida = $estado.datosAgotados -eq 0 -and $estado.enUso -eq 0
if ($Modo -ne 'Smoke') { $valida = $valida -and $estado.visitasMedidas -gt 0 -and $estado.visitasMedidas -eq $estado.visitasTerminadas }
$estres=$null
if ($Modo -eq 'Estres') {
    $estres=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'target/estres.json') -Raw | ConvertFrom-Json
    if ($estres.modelo -ne 'usuarios-continuos' -or $estres.estado -notin @('degradacion-detectada','limite-no-encontrado','invalida')) { throw 'El resultado no pertenece al estres progresivo.' }
    if ($estres.estado -eq 'invalida') { $valida=$false }
}
$resultado = if (!$valida) { 'invalida' } elseif ($CodigoMaven -ne 0 -or !$integridad.correcta) { 'objetivos-incumplidos' }
    elseif ($Modo -eq 'Estres') { $estres.estado } else { 'correcta' }


# Sustituir solo el informe de este caso; conservar los otros niveles y sus evidencias.
$raiz = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../docs/performance'))
New-Item -ItemType Directory -Path $raiz -Force | Out-Null
$destino = [IO.Path]::GetFullPath((Join-Path $raiz $Caso))
if ((Split-Path $destino -Parent) -ne $raiz) { throw 'Destino de informes no permitido.' }
if (Test-Path -LiteralPath $destino) {
    $archivos = @((Get-Item -LiteralPath $destino)) + @(Get-ChildItem -LiteralPath $destino -Recurse -Force)
    if (@($archivos | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint }).Count) { throw 'El informe contiene enlaces inesperados.' }
    Remove-Item -LiteralPath $destino -Recurse -Force
}
New-Item -ItemType Directory -Path $destino | Out-Null
Get-ChildItem -LiteralPath $informe.DirectoryName -Force | Where-Object Name -ne 'simulation.log' |
    Copy-Item -Destination $destino -Recurse -Force
$commit = & git -C .. rev-parse HEAD
@{
    caso=$Caso; modo=$Modo; fecha=(Get-Date -Format o); estado=$resultado; codigoMaven=$CodigoMaven
    usuariosSimultaneos=$(if ($Modo -in @('Carga','Resistencia','Escalabilidad','Fallo')) {$Usuarios} elseif ($Modo -eq 'Smoke') {1} else {$null})
    estres=$estres
    segundosMedidosConfigurados=$(if ($Modo -eq 'Smoke') {0} elseif ($Modo -eq 'Estres') {$Duracion-60} else {$Duracion})
    calentamientoSegundos=$(if ($Modo -in @('Smoke','Fallo')) {0} else {60})
    peticiones=$total; errores=$fallidas; erroresPorcentaje=[math]::Round(100*$fallidas/$total,4)
    p95GlobalMs=$p95; p99GlobalMs=$p99; peticionesPorSegundoGlobal=$rps
    ejecucion=$estado; integridad=$integridad; commit=$commit; cambiosPendientes=@(& git -c core.fsmonitor=false -C .. status --short)
    condiciones=$(if ($Modo -in @('Resistencia','Escalabilidad','Fallo')) {'Entorno #127: consultar entorno127.json y recursos.csv. Resultados locales, no capacidad de produccion.'} elseif ($Modo -eq 'Estres') {'Local, 100000 libros, 2100 estudiantes, 2000 cuentas elegibles y un bibliotecario; sin limites individuales de CPU/RAM. No es capacidad de produccion.'} else {'Local, 100000 libros, 500 estudiantes y un bibliotecario; sin limites individuales de CPU/RAM. No es capacidad de produccion.'})
    metricas=$(if ($Modo -eq 'Estres') {'Globales incluyen calentamiento y finalizacion. Consultar etapas.html: muestra los intervalos y las operaciones del estres continuo.'} else {'Globales: incluyen calentamiento y mantenimiento. Los SLO se comprueban por operacion en Medicion; consultar el HTML.'})
} | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath (Join-Path $destino 'resumen.json') -Encoding UTF8
if ($Modo -eq 'Estres') {
    function Html($valor) { return [Net.WebUtility]::HtmlEncode([string]$valor) }
    $filas=@($estres.etapas | ForEach-Object {
        "<tr><td>$(Html $_.etapa)</td><td>$($_.usuariosObjetivo)</td><td>$($_.usuariosMaximosReales)</td><td>$($_.peticiones)</td><td>$($_.p95Ms)</td><td>$($_.p99Ms)</td><td>$($_.peticionesPorSegundo)</td><td>$($_.erroresPorcentaje)</td></tr>"
    })
    $detalle=@($estres.etapas | ForEach-Object {
        $etapa=$_
        foreach ($op in $etapa.operaciones.PSObject.Properties) {
            $m=$op.Value
            "<tr><td>$(Html $etapa.etapa)</td><td>$(Html $op.Name)</td><td>$($m.peticiones)</td><td>$($m.p95Ms)</td><td>$($m.p99Ms)</td><td>$($m.peticiones/[double]$etapa.segundos)</td><td>$($m.erroresPorcentaje)</td><td>$(Html ($m.tiposError | ConvertTo-Json -Compress))</td></tr>"
        }
    })
    $hallazgo=if ($estres.estado -eq 'invalida') { 'Ejecucion invalida: '+$estres.motivoInvalidez } elseif ($estres.degradacionConfirmada) { $estres.degradacionConfirmada | ConvertTo-Json } else { 'No se ha confirmado degradacion dentro del maximo previsto. No se ha encontrado el limite.' }
    @"
<!doctype html><html lang="es"><meta charset="utf-8"><title>Estres continuo</title>
<style>body{font-family:system-ui;margin:2rem}table{border-collapse:collapse}td,th{border:1px solid #ccc;padding:.4rem}pre{white-space:pre-wrap}</style>
<h1>Estres continuo</h1><p>Una sola base; entra un usuario nuevo cada segundo, sin mesetas, y los anteriores siguen activos. Resultados locales, no capacidad de produccion.</p>
<p><a href="index.html">Informe Gatling completo</a> | <a href="resumen.json">Datos y primer incumplimiento</a></p>
<h2>Resultado</h2><pre>$(Html $hallazgo)</pre>
<h2>Primer incumplimiento con muestras suficientes</h2><pre>$(Html ($estres.primerIncumplimiento | ConvertTo-Json))</pre>
<h2>Primera respuesta fallida</h2><pre>$(Html ($estres.primeraRespuestaFallida | ConvertTo-Json))</pre>
<p>Se requieren dos revisiones con muestras nuevas, separadas por al menos 30 s, de la misma operacion y metrica. Minimos: 50 muestras para p95, 100 para p99 y errores. Los percentiles de esta tabla usan rango mas cercano; pueden diferir ligeramente del redondeo de Gatling.</p>
<table><tr><th>Intervalo</th><th>Usuarios previstos al cierre</th><th>Maximo real</th><th>Peticiones</th><th>p95 ms</th><th>p99 ms</th><th>RPS</th><th>Errores %</th></tr>$($filas -join "`n")</table>
<h2>Por operacion</h2><table><tr><th>Intervalo</th><th>Operacion</th><th>Muestras</th><th>p95 ms</th><th>p99 ms</th><th>RPS</th><th>Errores %</th><th>Tipos de error</th></tr>$($detalle -join "`n")</table>
<p>Los intervalos de 120 segundos solo agrupan metricas: la entrada de usuarios sigue creciendo cada segundo. Los tiempos se agrupan por inicio de peticion; calentamiento y finalizacion quedan fuera de estas tablas. Con pocas muestras, los percentiles se muestran pero no confirman por si solos un limite. La operacion que incumple primero no identifica por si sola la causa interna.</p></html>
"@ | Set-Content -LiteralPath (Join-Path $destino 'etapas.html') -Encoding UTF8
}
$enlaces = @(Get-ChildItem -LiteralPath $raiz -Directory | Where-Object { $_.Name -match '^(smoke|carga-[0-9]+|estres|resistencia|escala-10000|escala-100000|fallo-catalogo)$' -and (Test-Path -LiteralPath (Join-Path $_.FullName 'index.html')) } |
    Sort-Object Name | ForEach-Object { $extra=if ($_.Name -eq 'estres') { " - <a href='estres/etapas.html'>evolucion y primera degradacion</a>" } elseif ($_.Name -match '^(resistencia|escala-|fallo-)') { " - <a href='$($_.Name)/recursos.csv'>CPU, memoria y conexiones</a> - <a href='$($_.Name)/entorno127.json'>entorno</a>" } else { '' }
    "<li><a href='$($_.Name)/index.html'>$($_.Name)</a> - <a href='$($_.Name)/resumen.json'>resumen</a>$extra</li>" })
@"
<!doctype html><html lang="es"><meta charset="utf-8"><title>Rendimiento #126 y #127</title>
<h1>Informes Gatling - #126 y #127</h1><p>Ultima ejecucion de cada caso. Resultados locales; no representan capacidad de produccion.</p>
$(if (Test-Path -LiteralPath (Join-Path $raiz 'informe-128.html')) { '<p><a href="informe-128.html">#128: informe de limites, cuellos de botella y mejoras</a></p>' })
<p>Consulta <a href="LEEME.md">las condiciones y la maquina</a>. Cada informe incluye errores, percentiles y peticiones por segundo.</p>
<ul>$($enlaces -join "`n")</ul></html>
"@ | Set-Content -LiteralPath (Join-Path $raiz 'index.html') -Encoding UTF8
Write-Host "Informe conservado: $destino/index.html ($resultado)."
