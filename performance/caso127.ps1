param([ValidateSet('Resistencia','Escalabilidad','Fallo')][string]$Prueba,[ValidateSet(10000,100000)][int]$Libros=100000,[string[]]$ArgumentosMaven=@())
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
& powershell -NoProfile -NonInteractive -File .\verificar-entorno.ps1
if ($LASTEXITCODE -ne 0) { throw 'Entorno no verificado.' }
$caso=switch ($Prueba) {'Resistencia' {'resistencia'}; 'Escalabilidad' {"escala-$Libros"}; 'Fallo' {'fallo-catalogo'}}
$salida=Join-Path $PSScriptRoot "target/$caso"
New-Item -ItemType Directory -Path $salida -Force | Out-Null
foreach ($f in @('inicio.json','fase.txt','terminar','recursos.csv','eventos.csv','entorno127.json')) {
    $p=Join-Path $salida $f
    if (Test-Path -LiteralPath $p) { Remove-Item -LiteralPath $p }
}
$env:PERF127_SALIDA=$salida
$env:BIBLIOTECA_PERF_MODO='Carga'
$env:BIBLIOTECA_PERF_USUARIOS='50'
$duracion=if ($Prueba -eq 'Resistencia') {1800} else {300}
$env:BIBLIOTECA_PERF_DURACION=[string]$duracion
$clase=if ($Prueba -eq 'Fallo') {'DisponibilidadSimulation'} else {'BibliotecaSimulation'}
# Se conserva el HTML publicado de cada caso; los informes crudos no se acumulan.
$crudos=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot 'target/gatling'))
if ((Split-Path $crudos -Parent) -ne (Join-Path $PSScriptRoot 'target')) { throw 'Limpieza no permitida.' }
if (Test-Path -LiteralPath $crudos) {
    $contenido=@((Get-Item -LiteralPath $crudos)) + @(Get-ChildItem -LiteralPath $crudos -Recurse -Force)
    if (@($contenido | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint }).Count) { throw 'Salida con enlaces inesperados.' }
    Remove-Item -LiteralPath $crudos -Recurse -Force
}
$cpu=Get-CimInstance Win32_Processor | Select-Object Name,NumberOfCores,NumberOfLogicalProcessors
$maquina=Get-CimInstance Win32_ComputerSystem | Select-Object Model,TotalPhysicalMemory
$motor=& docker info --format '{{json .}}' | ConvertFrom-Json
@{fecha=(Get-Date -Format o);caso=$caso;libros=$Libros;usuarios=$(if ($Prueba -eq 'Fallo') {10} else {50});segundos=$duracion;cpu=$cpu;maquina=$maquina;dockerVersion=$motor.ServerVersion;dockerCPU=$motor.NCPU;dockerMemoria=$motor.MemTotal;commit=(& git -c core.fsmonitor=false rev-parse HEAD);limites='Sin limites por contenedor; recursos compartidos. No es capacidad de produccion.'} |
 ConvertTo-Json -Depth 5 | Set-Content (Join-Path $salida 'entorno127.json') -Encoding UTF8
$monitor=Start-Job -FilePath (Join-Path $PSScriptRoot 'monitor127.ps1') -ArgumentList $salida,($Prueba -eq 'Fallo')
try {
    $inicio=Get-Date
    $preferencia=$ErrorActionPreference
    try {
        $ErrorActionPreference='Continue'
        & mvn gatling:test "-Dgatling.simulationClass=com.biblioteca.performance.$clase" "-Dgatling.runDescription=$caso" @ArgumentosMaven 2>&1 | Tee-Object (Join-Path $PSScriptRoot 'target/gatling.log')
        $codigo=$LASTEXITCODE
    } finally { $ErrorActionPreference=$preferencia }
} finally {
    'fin' | Set-Content (Join-Path $salida 'terminar')
    $monitor | Wait-Job -Timeout 45 | Out-Null
    if ($monitor.State -eq 'Running') { Stop-Job $monitor; throw 'El monitor no termino correctamente.' }
    $estadoMonitor=$monitor.State
    Receive-Job $monitor -ErrorAction Continue
    Remove-Job $monitor
    Remove-Item Env:PERF127_SALIDA -ErrorAction SilentlyContinue
}
$ultimo=Get-ChildItem target/gatling -Filter index.html -Recurse | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (!$ultimo -or $ultimo.LastWriteTime -lt $inicio) { throw 'No existe un HTML nuevo de esta ejecucion.' }
& powershell -NoProfile -NonInteractive -File .\comprobar-integridad.ps1
if ($LASTEXITCODE -ne 0) { throw 'No se pudo verificar la integridad.' }
& powershell -NoProfile -NonInteractive -File .\guardar-informe.ps1 -Caso $caso -Modo $Prueba -CodigoMaven $codigo -Usuarios $(if ($Prueba -eq 'Fallo') {10} else {50}) -Duracion $duracion
if ($LASTEXITCODE -ne 0) { throw 'No se pudo guardar el HTML.' }
$destino=Join-Path $PSScriptRoot "../docs/performance/$caso"
foreach ($f in @('recursos.csv','eventos.csv','entorno127.json')) {
    $p=Join-Path $salida $f
    if (Test-Path $p) { Copy-Item -LiteralPath $p -Destination $destino -Force }
}
$resumen=Get-Content (Join-Path $destino 'resumen.json') -Raw | ConvertFrom-Json
$resumen | Add-Member -NotePropertyName monitorEstado -NotePropertyValue $estadoMonitor -Force
if (Test-Path (Join-Path $salida 'recursos.csv')) {
    $muestras=@(Import-Csv (Join-Path $salida 'recursos.csv'))
    $resumen | Add-Member -NotePropertyName muestrasRecursos -NotePropertyValue $muestras.Count -Force
    $resumen | Add-Member -NotePropertyName conexionesPostgreSQLMaximas -NotePropertyValue (($muestras | ForEach-Object {[int]$_.conexionesPostgreSQL} | Measure-Object -Maximum).Maximum) -Force
}
if ($estadoMonitor -ne 'Completed' -or !(Test-Path (Join-Path $salida 'recursos.csv'))) { $resumen.estado='invalida' }
$resumen | ConvertTo-Json -Depth 10 | Set-Content (Join-Path $destino 'resumen.json') -Encoding UTF8
if ($codigo -ne 0 -or $resumen.estado -ne 'correcta') { throw 'La prueba no cumple sus criterios; informes conservados.' }
$global:LASTEXITCODE=0
