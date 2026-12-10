# Pruebas del guardado de evidencias, sin Docker, Maven ni peticiones HTTP.
$ErrorActionPreference='Stop'
$origen=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
$temporal=Join-Path ([IO.Path]::GetTempPath()) ('biblioteca-informes-test-'+[guid]::NewGuid().ToString('N'))
$anterior=Get-Location
function Comprobar([bool]$condicion, [string]$mensaje) { if (!$condicion) { throw $mensaje } }
function git {
    # El informe recibe una version conocida; no se necesita un repositorio temporal.
    $global:LASTEXITCODE=0
    if ($args -contains 'rev-parse') { '0000000000000000000000000000000000000000' }
}
try {
    foreach ($fichero in (Get-ChildItem -LiteralPath $origen -Filter *.ps1)) {
        $tokens=$null; $erroresParseo=$null
        [void][Management.Automation.Language.Parser]::ParseFile($fichero.FullName,[ref]$tokens,[ref]$erroresParseo)
        Comprobar ($erroresParseo.Count -eq 0) "Sintaxis incorrecta en $($fichero.Name): $erroresParseo"
    }
    $perf=Join-Path $temporal 'performance'
    $web=Join-Path $temporal 'docs/performance'
    $crudo=Join-Path $perf 'target/gatling/ejecucion'
    New-Item -ItemType Directory -Path $crudo,$web -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $origen 'guardar-informe.ps1') -Destination $perf
    '<html>Informe de prueba</html>' | Set-Content (Join-Path $crudo 'index.html')
    'asset' | Set-Content (Join-Path $crudo 'estilos.css')
    'binario privado' | Set-Content (Join-Path $crudo 'simulation.log')
    @'
> request count                         | 1,000 | 990 | 10
> response time 95th percentile (ms)     |   450 | 400 | 600
> response time 99th percentile (ms)     |   900 | 700 | 950
> mean throughput (rps)                 |  12.5 | 12 | 0.5
'@ | Set-Content (Join-Path $perf 'target/gatling.log')
    $estado=@{datosAgotados=0;enUso=0;cuarentena=0;visitasMedidas=100;visitasTerminadas=100;smokeTerminado=$false}
    $estado | ConvertTo-Json | Set-Content (Join-Path $perf 'target/estado-ejecucion.json')
    @{correcta=$true} | ConvertTo-Json | Set-Content (Join-Path $perf 'target/integridad.json')
    $script=Join-Path $perf 'guardar-informe.ps1'

    & $script -Caso carga-10 -Modo Carga -CodigoMaven 0 -Usuarios 10 -Duracion 300
    $resumen=Get-Content (Join-Path $web 'carga-10/resumen.json') -Raw | ConvertFrom-Json
    Comprobar ($resumen.peticiones -eq 1000 -and $resumen.errores -eq 10 -and $resumen.erroresPorcentaje -eq 1) 'Contadores incorrectos.'
    Comprobar ($resumen.p95GlobalMs -eq 450 -and $resumen.p99GlobalMs -eq 900 -and $resumen.peticionesPorSegundoGlobal -eq 12.5) 'Percentiles o RPS incorrectos.'
    Comprobar ($resumen.estado -eq 'correcta') 'No conserva una ejecucion correcta.'
    Comprobar (Test-Path (Join-Path $web 'carga-10/estilos.css')) 'Faltan los recursos del HTML.'
    Comprobar (!(Test-Path (Join-Path $web 'carga-10/simulation.log'))) 'Se publico la salida binaria.'
    Comprobar ((Get-Content (Join-Path $web 'index.html') -Raw) -notmatch 'informe-128.html') 'Se enlaza un informe que no existe.'
    '<html>Informe de limites</html>' | Set-Content (Join-Path $web 'informe-128.html')

    & $script -Caso carga-25 -Modo Carga -CodigoMaven 1 -Usuarios 25 -Duracion 300
    $resumen=Get-Content (Join-Path $web 'carga-25/resumen.json') -Raw | ConvertFrom-Json
    Comprobar ($resumen.estado -eq 'objetivos-incumplidos') 'Un fallo de Gatling debe conservar su informe.'
    'anterior' | Set-Content (Join-Path $web 'carga-10/antiguo.txt')
    & $script -Caso carga-10 -Modo Carga -CodigoMaven 0 -Usuarios 10 -Duracion 300
    Comprobar (!(Test-Path (Join-Path $web 'carga-10/antiguo.txt'))) 'El caso anterior no se sustituyo.'
    Comprobar (Test-Path (Join-Path $web 'carga-25/index.html')) 'Se borro otro nivel de carga.'
    Comprobar ((Get-Content (Join-Path $web 'index.html') -Raw) -match 'carga-25/index.html') 'El indice no enlaza los casos conservados.'
    Comprobar ((Get-Content (Join-Path $web 'index.html') -Raw) -match 'informe-128.html') 'Se pierde el enlace al informe de limites al guardar otro caso.'

    $estado.datosAgotados=1
    $estado | ConvertTo-Json | Set-Content (Join-Path $perf 'target/estado-ejecucion.json')
    & $script -Caso carga-50 -Modo Carga -CodigoMaven 0 -Usuarios 50 -Duracion 300
    $resumen=Get-Content (Join-Path $web 'carga-50/resumen.json') -Raw | ConvertFrom-Json
    Comprobar ($resumen.estado -eq 'invalida') 'Agotar cuentas no debe interpretarse como capacidad.'

    # Formato real de Gatling cuando no hay eventos KO: aparece '-' en vez de 0.
    @'
> request count                         |    24 | 24 | -
> response time 95th percentile (ms)     |   221 | 221 | -
> response time 99th percentile (ms)     |   360 | 360 | -
> mean throughput (rps)                 |     8 | 8 | -
'@ | Set-Content (Join-Path $perf 'target/gatling.log')
    $estado.datosAgotados=0; $estado.smokeTerminado=$true
    $estado | ConvertTo-Json | Set-Content (Join-Path $perf 'target/estado-ejecucion.json')
    & $script -Caso smoke -Modo Smoke -CodigoMaven 0 -Usuarios 1 -Duracion 30
    $resumen=Get-Content (Join-Path $web 'smoke/resumen.json') -Raw | ConvertFrom-Json
    Comprobar ($resumen.peticiones -eq 24 -and $resumen.errores -eq 0 -and $resumen.erroresPorcentaje -eq 0) 'El guion KO debe equivaler a cero errores.'
    Comprobar ($resumen.estado -eq 'correcta' -and $resumen.p95GlobalMs -eq 221 -and $resumen.p99GlobalMs -eq 360) 'No conserva las metricas del smoke real.'

    # Cuando todas fallan, la columna OK tambien puede contener '-'.
    (Get-Content (Join-Path $perf 'target/gatling.log') -Raw).Replace('|    24 | 24 | -','|    24 | - | 24') |
        Set-Content (Join-Path $perf 'target/gatling.log')
    # El nuevo estres usa una sola ejecucion y su resumen de etapas.
    $estres=@{modelo='usuarios-continuos'; estado='degradacion-detectada';
        degradacionConfirmada=@{etapa='Intervalo-001';operacion='Buscar';metrica='p95Ms';valor=650;limite=500};
        etapas=@(@{etapa='Intervalo-001';usuariosObjetivo=100;usuariosMaximosReales=100;peticiones=24;p95Ms=650;p99Ms=900;peticionesPorSegundo=2;erroresPorcentaje=0;segundos=12;
            operaciones=@{Buscar=@{peticiones=24;p95Ms=650;p99Ms=900;erroresPorcentaje=0;tiposError=@{}}}})}
    $estres | ConvertTo-Json -Depth 8 | Set-Content (Join-Path $perf 'target/estres.json')
    & $script -Caso estres -Modo Estres -CodigoMaven 1 -Duracion 1800
    $resumen=Get-Content (Join-Path $web 'estres/resumen.json') -Raw | ConvertFrom-Json
    Comprobar ($resumen.errores -eq 24 -and $resumen.erroresPorcentaje -eq 100) 'No reconoce errores cuando la columna OK contiene un guion.'
    Comprobar ($resumen.estado -eq 'objetivos-incumplidos') 'Un fallo de ejecucion no debe ocultarse como degradacion detectada.'
    & $script -Caso estres -Modo Estres -CodigoMaven 0 -Duracion 1800
    $resumen=Get-Content (Join-Path $web 'estres/resumen.json') -Raw | ConvertFrom-Json
    Comprobar ($resumen.estado -eq 'degradacion-detectada') 'Encontrar degradacion es un resultado esperado del estres.'
    Comprobar ((Get-Content (Join-Path $web 'estres/etapas.html') -Raw) -match 'Buscar') 'El HTML no muestra la operacion y las etapas.'
    $estres.estado='limite-no-encontrado'; $estres.degradacionConfirmada=$null
    $estres | ConvertTo-Json -Depth 8 | Set-Content (Join-Path $perf 'target/estres.json')
    & $script -Caso estres -Modo Estres -CodigoMaven 0 -Duracion 1800
    $resumen=Get-Content (Join-Path $web 'estres/resumen.json') -Raw | ConvertFrom-Json
    Comprobar ($resumen.estado -eq 'limite-no-encontrado') 'Alcanzar el maximo no demuestra el limite de la app.'
    Comprobar (Test-Path (Join-Path $web 'carga-25/index.html')) 'El estres borro un informe de carga.'

    $rechazada=$false
    try { & $script -Caso '../salir' -Modo Carga } catch { $rechazada=$true }
    Comprobar $rechazada 'Se admitio un destino fuera de informes.'
    'sin metricas' | Set-Content (Join-Path $perf 'target/gatling.log')
    $rechazada=$false
    try { & $script -Caso carga-10 -Modo Carga } catch { $rechazada=$true }
    Comprobar $rechazada 'Se acepto un log sin metricas.'
    # Comprobar la bateria sin lanzar procesos: sustituir solo su llamada al lanzador.
    Copy-Item -LiteralPath (Join-Path $origen 'bateria.ps1') -Destination $perf
    $llamadasBateria=[Collections.Generic.List[object]]::new()
    function powershell {
        $argumentos=@($args)
        $modo=$argumentos[[array]::IndexOf($argumentos,'-Modo')+1]
        $caso=$argumentos[[array]::IndexOf($argumentos,'-Caso')+1]
        $usuarios=$argumentos[[array]::IndexOf($argumentos,'-Usuarios')+1]
        $duracion=$argumentos[[array]::IndexOf($argumentos,'-Duracion')+1]
        Comprobar ($argumentos -notcontains '-Llegadas') 'La bateria conserva el estres anterior por visitas/s.'
        $llamadasBateria.Add([pscustomobject]@{modo=$modo;caso=$caso;usuarios=$usuarios;duracion=$duracion})
        $destino=Join-Path $web $caso
        New-Item -ItemType Directory -Path $destino -Force | Out-Null
        @{estado=$(if ($modo -eq 'Estres') {'degradacion-detectada'} else {'correcta'})} |
            ConvertTo-Json | Set-Content (Join-Path $destino 'resumen.json')
        $global:LASTEXITCODE=0
    }
    & (Join-Path $perf 'bateria.ps1') -Prueba Estres
    Comprobar ($llamadasBateria.Count -eq 1 -and $llamadasBateria[0].caso -eq 'estres') 'Estres debe lanzar una sola ejecucion.'
    Comprobar ($llamadasBateria[0].duracion -eq 1800) 'El limite temporal del estres no coincide con la subida continua.'
    $llamadasBateria.Clear()
    & (Join-Path $perf 'bateria.ps1') -Prueba Carga
    Comprobar (($llamadasBateria.usuarios -join ',') -eq '10,25,50') 'Se ha modificado la carga de 10, 25 y 50.'
    $rechazada=$false
    try { & (Join-Path $origen 'ejecutar.ps1') -Modo Estres -Duracion 30 } catch { $rechazada=$true }
    Comprobar $rechazada 'Se admiten etapas demasiado cortas para detectar degradacion.'
    $rechazada=$false
    try { & (Join-Path $origen 'ejecutar.ps1') -Modo Estres -Duracion 2100 } catch { $rechazada=$true }
    Comprobar $rechazada 'Se admite una prueba que supera la sesion JWT sin renovarla.'
    Copy-Item -LiteralPath (Join-Path $origen 'bateria127.ps1') -Destination $perf
    $llamadas127=[Collections.Generic.List[object]]::new()
    function powershell {
        $a=@($args)
        $tipo=$a[[array]::IndexOf($a,'-Prueba127')+1]
        $libros=$a[[array]::IndexOf($a,'-Libros127')+1]
        $llamadas127.Add([pscustomobject]@{tipo=$tipo;libros=$libros})
        $global:LASTEXITCODE=0
    }
    & (Join-Path $perf 'bateria127.ps1') -Prueba Todo
    Comprobar ($llamadas127.Count -eq 4) 'Se requieren cuatro ejecuciones independientes de #127.'
    Comprobar (($llamadas127.libros -join ',') -eq '100000,10000,100000,100000') 'Los dos tamanos de catalogo no coinciden.'
    Comprobar (($llamadas127.tipo -join ',') -eq 'Resistencia,Escalabilidad,Escalabilidad,Fallo') 'Orden de #127 incorrecto.'
    # Regresion del 401: la comprobacion del catalogo debe mantener la sesion del login.
    Copy-Item -LiteralPath (Join-Path $origen 'reducir-catalogo127.ps1') -Destination $perf
    $peticiones=[Collections.Generic.List[string]]::new()
    $sesionPrueba=$null
    function powershell { $global:LASTEXITCODE=0 }
    function docker { $global:LASTEXITCODE=0 }
    function Invoke-RestMethod {
        param($Uri,$Method,$WebSession,$Headers,$ContentType,$Body,$TimeoutSec)
        Comprobar ($null -ne $WebSession) 'Peticion anonima al comprobar catalogo.'
        if ($null -eq $script:sesionPrueba) { $script:sesionPrueba=$WebSession }
        Comprobar ([object]::ReferenceEquals($script:sesionPrueba,$WebSession)) 'Se pierde la cookie entre peticiones.'
        $ruta=([uri]$Uri).AbsolutePath
        $peticiones.Add($ruta)
        switch ($ruta) {
            '/api/auth/csrf' { return @{token='csrf-prueba'} }
            '/api/auth/login' {
                Comprobar ($Method -eq 'Post' -and $Headers['X-CSRF-TOKEN'] -eq 'csrf-prueba') 'Login sin CSRF.'
                return @{email='importacion-perf@example.test';roles=@('LIBRARIAN')}
            }
            '/api/libros' {
                Comprobar ($peticiones.Contains('/api/auth/login')) 'Catalogo consultado antes del login.'
                return @{totalElements=10000}
            }
            '/api/auth/logout' { Comprobar ($Headers['X-CSRF-TOKEN'] -eq 'csrf-prueba') 'Logout sin CSRF.' }
            default { throw "Peticion inesperada: $ruta" }
        }
    }
    $urlAnterior=$env:BIBLIOTECA_PERF_URL
    try {
        $env:BIBLIOTECA_PERF_URL='http://localhost:53025'
        & (Join-Path $perf 'reducir-catalogo127.ps1')
        Comprobar (($peticiones -join ',') -eq '/api/auth/csrf,/api/auth/login,/api/libros,/api/auth/csrf,/api/auth/logout') 'Secuencia de autenticacion incorrecta.'
    } finally { $env:BIBLIOTECA_PERF_URL=$urlAnterior }
    Write-Host 'Correcto: metricas, recursos HTML, sustitucion, fallos, datos agotados y rutas.'
} finally {
    Set-Location $anterior
    $ruta=[IO.Path]::GetFullPath($temporal)
    $raiz=[IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')+'\'
    if (!$ruta.StartsWith($raiz,[StringComparison]::OrdinalIgnoreCase) -or
        (Split-Path $ruta -Leaf) -notmatch '^biblioteca-informes-test-[a-f0-9]{32}$') { throw 'Limpieza temporal no permitida.' }
    if (Test-Path -LiteralPath $ruta) { Remove-Item -LiteralPath $ruta -Recurse -Force }
}
