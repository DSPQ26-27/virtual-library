param(
    [ValidatePattern('^[A-Za-z_$][A-Za-z0-9_$]*(\.[A-Za-z_$][A-Za-z0-9_$]*)*$')]
    [string]$Simulacion,
    [ValidateSet("Resistencia","Escalabilidad","Fallo")][string]$Prueba127,
    [ValidateSet(10000,100000)][int]$Libros127=100000,
    [switch]$ImportarCatalogo,
    [switch]$PrepararUsuarios,
    [switch]$PrepararDatos,
    [ValidateSet('Manual','Smoke','Carga','Estres')][string]$Modo='Manual',
    [ValidateRange(1,50)][int]$Usuarios=10,
    [ValidateRange(30,1800)][int]$Duracion=300,
    [ValidatePattern('^(smoke|carga-[0-9]+|estres)$')][string]$Caso
)
$ErrorActionPreference = 'Stop'
if ($Prueba127 -and $Modo -ne 'Manual') { throw 'No se combinan Prueba127 y los modos de #126.' }
$Modo = switch ($Modo) { 'Smoke' {'Smoke'}; 'Carga' {'Carga'}; 'Estres' {'Estres'}; default {'Manual'} }
if ($Modo -ne 'Manual') {
    $PrepararDatos=$true
    $Simulacion=if ($Modo -eq 'Estres') {'EstresSimulation'} else {'BibliotecaSimulation'}
    $casoEsperado=switch ($Modo) { 'Smoke' {'smoke'}; 'Carga' {"carga-$Usuarios"}; 'Estres' {'estres'} }
    if ($Caso -and $Caso -ne $casoEsperado) { throw 'El nombre del caso no coincide con la prueba seleccionada.' }
    $Caso=$casoEsperado
    if ($Modo -eq 'Estres') {
        if (!$PSBoundParameters.ContainsKey('Duracion')) { $Duracion=1800 }
        if ($Duracion -lt 180) { throw 'El estres requiere al menos 180 segundos para calentar y observar la subida continua.' }
    }
}
if (!$Prueba127 -and $Modo -ne 'Estres' -and $Duracion -gt 600) { throw 'Carga y smoke admiten como maximo 600 segundos.' }
if ($Prueba127) { $PrepararDatos=$true }
$cantidadEstudiantes=if ($Modo -eq 'Estres') {2100} else {500}
Set-Location $PSScriptRoot
$env:BIBLIOTECA_PERF_MODO=$Modo
$env:BIBLIOTECA_PERF_USUARIOS=[string]$Usuarios
$env:BIBLIOTECA_PERF_DURACION=[string]$Duracion
$env:BIBLIOTECA_PERF_PROJECT = 'biblioteca-perf-' + [guid]::NewGuid().ToString('N')
$env:PERF_DB_PASSWORD = [guid]::NewGuid().ToString('N')
foreach ($servicio in @('USUARIOS', 'CATALOGO', 'PRESTAMOS', 'IMPORTACION')) {
    Set-Item "Env:PERF_${servicio}_PASSWORD" ([guid]::NewGuid().ToString('N'))
}
$env:PERF_JWT_SECRET = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
$env:PERF_INTERNAL_TOKEN = [guid]::NewGuid().ToString('N')
$listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
try {
    $listener.Start()
    $env:PERF_HTTP_PORT = [string]$listener.LocalEndpoint.Port
} finally { $listener.Stop() }
$env:BIBLIOTECA_PERF_URL = "http://127.0.0.1:$env:PERF_HTTP_PORT"
$project = $env:BIBLIOTECA_PERF_PROJECT
$gatlingArgs = @()
try {
    # Gatling no puede propagar rutas de propiedades con espacios en Windows.
    # Conservamos la carpeta real de JLine y usamos su ruta corta solo si existe.
    $mavenCmd = (Get-Command mvn -CommandType Application | Select-Object -First 1).Source
    $jline = Join-Path (Split-Path (Split-Path $mavenCmd)) 'lib\jline-native'
    if (Test-Path -LiteralPath $jline -PathType Container) {
        $shortPath = (New-Object -ComObject Scripting.FileSystemObject).GetFolder($jline).ShortPath
        if ($shortPath -and $shortPath -notmatch '\s' -and (Test-Path -LiteralPath $shortPath -PathType Container)) {
            $gatlingArgs += "-Dlibrary.jline.path=$shortPath"
        }
    }
} catch {
    Write-Warning 'No se pudo obtener la ruta corta de JLine; Maven usará su configuración habitual.'
}
try {
    Push-Location ../backend
    try { & mvn '-DskipTests' package; if ($LASTEXITCODE -ne 0) { throw 'No se pudo construir el backend.' } }
    finally { Pop-Location }
    & docker compose -p $project -f compose.yml up -d --build --wait --wait-timeout 240
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo arrancar el entorno aislado con todos los servicios saludables.' }
    & powershell -NoProfile -NonInteractive -File .\verificar-entorno.ps1
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo verificar el entorno de rendimiento.' }
    foreach ($archivo in @('datos-smoke.json','catalogo.json','usuarios.csv','prestamos.json','casos.json','estado-ejecucion.json','integridad.json','estres.json')) {
        $ruta = Join-Path $PSScriptRoot "target/$archivo"
        if (Test-Path -LiteralPath $ruta) { Remove-Item -LiteralPath $ruta }
    }
    if ($ImportarCatalogo -or $PrepararUsuarios -or $PrepararDatos) {
        & powershell -NoProfile -NonInteractive -File .\importar-catalogo.ps1
        if ($LASTEXITCODE -ne 0) { throw 'No se pudo importar y verificar el catalogo.' }
    }
    if ($Prueba127 -and $Libros127 -eq 10000) {
        & powershell -NoProfile -NonInteractive -File .\reducir-catalogo127.ps1
        if ($LASTEXITCODE -ne 0) { throw 'No se pudo preparar el catalogo de 10000 libros.' }
    }
    if ($PrepararUsuarios -or $PrepararDatos) {
        & powershell -NoProfile -NonInteractive -File .\preparar-usuarios.ps1 -Cantidad $cantidadEstudiantes -LibrosEsperados $(if ($Prueba127) {$Libros127} else {100000})
        if ($LASTEXITCODE -ne 0) { throw 'No se pudieron crear y verificar los estudiantes.' }
    }
    if ($PrepararDatos) {
        & powershell -NoProfile -NonInteractive -File .\preparar-prestamos.ps1 -CantidadUsuarios $cantidadEstudiantes -LibrosEsperados $(if ($Prueba127) {$Libros127} else {100000})
        if ($LASTEXITCODE -ne 0) { throw 'No se pudieron preparar y verificar los prestamos e historial.' }
    }
    if ($Prueba127) {
        & .\caso127.ps1 -Prueba $Prueba127 -Libros $Libros127 -ArgumentosMaven $gatlingArgs
        if ($LASTEXITCODE -ne 0) { throw 'La prueba #127 no cumple sus comprobaciones; consultar su informe.' }
        return
    }
    Write-Host "Entorno preparado: $env:BIBLIOTECA_PERF_URL"
    if ($Simulacion) {
        # Los modos #126 seleccionan la misma clase con distinta inyeccion.
        if ($Simulacion -notmatch '\.') { $Simulacion = "com.biblioteca.performance.$Simulacion" }
        if ($Modo -ne 'Manual') {
            $crudos = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot 'target/gatling'))
            if ((Split-Path $crudos -Parent) -ne (Join-Path $PSScriptRoot 'target')) { throw 'Ruta de limpieza no permitida.' }
            if (Test-Path -LiteralPath $crudos) {
                $contenido=@((Get-Item -LiteralPath $crudos)) + @(Get-ChildItem -LiteralPath $crudos -Recurse -Force)
                if (@($contenido | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint }).Count) { throw 'La salida contiene enlaces inesperados.' }
                Remove-Item -LiteralPath $crudos -Recurse -Force
            }
        }
        $preferencia=$ErrorActionPreference
        try {
            $ErrorActionPreference='Continue'
            & mvn gatling:test "-Dgatling.simulationClass=$Simulacion" "-Dgatling.runDescription=$Caso" @gatlingArgs 2>&1 |
                Tee-Object -FilePath (Join-Path $PSScriptRoot 'target/gatling.log')
            $codigoPrueba=$LASTEXITCODE
        } finally { $ErrorActionPreference=$preferencia }
        if ($Modo -ne 'Manual') {
            & powershell -NoProfile -NonInteractive -File .\comprobar-integridad.ps1
            $integridadComprobada=$LASTEXITCODE -eq 0
            & powershell -NoProfile -NonInteractive -File .\guardar-informe.ps1 -Caso $Caso -Modo $Modo -CodigoMaven $codigoPrueba -Usuarios $Usuarios -Duracion $Duracion
            if ($LASTEXITCODE -ne 0) { throw 'No se pudo conservar y verificar el informe Gatling.' }
            $resumen=Get-Content -LiteralPath (Join-Path $PSScriptRoot "../docs/performance/$Caso/resumen.json") -Raw | ConvertFrom-Json
            if ($resumen.estado -eq 'invalida') { throw 'La ejecucion no es valida: revisar datos, usuarios operativos y visitas sin terminar en el resumen.' }
            if (!$integridadComprobada -or !$resumen.integridad.correcta) { throw 'No se pudo confirmar la integridad final. Consultar el informe conservado.' }
        }
        if ($Modo -eq 'Estres' -and $codigoPrueba -eq 0) {
            if ($resumen.estado -eq 'degradacion-detectada') { Write-Host "Estres completado: $($resumen.estres.degradacionConfirmada | ConvertTo-Json -Compress)" }
            else { Write-Warning 'Se ha alcanzado el maximo previsto sin confirmar degradacion. Consultar el informe; no se ha determinado la capacidad limite.' }
        }
        if ($codigoPrueba -ne 0) { throw "La simulacion $Simulacion incumple sus comprobaciones. Consultar el informe conservado." }
    } else {
        Write-Host 'No se ha ejecutado ninguna simulacion Gatling.'
        Read-Host 'Pulsa Enter cuando quieras cerrar el entorno temporal' | Out-Null
    }
} finally {
    & docker compose -p $project -f compose.yml down --rmi local --volumes
    if ($LASTEXITCODE -ne 0) { Write-Warning "No se pudo limpiar el proyecto exclusivo $project." }
    Remove-Item Env:BIBLIOTECA_PERF_MODO, Env:BIBLIOTECA_PERF_USUARIOS, Env:BIBLIOTECA_PERF_DURACION, Env:BIBLIOTECA_PERF_PROJECT, Env:BIBLIOTECA_PERF_URL, Env:PERF_DB_PASSWORD, Env:PERF_USUARIOS_PASSWORD, Env:PERF_CATALOGO_PASSWORD, Env:PERF_PRESTAMOS_PASSWORD, Env:PERF_IMPORTACION_PASSWORD, Env:PERF_JWT_SECRET, Env:PERF_INTERNAL_TOKEN, Env:PERF_HTTP_PORT -ErrorAction SilentlyContinue
}
