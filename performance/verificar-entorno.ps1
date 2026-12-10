$ErrorActionPreference = 'Stop'
try {
    $project = $env:BIBLIOTECA_PERF_PROJECT
    $url = $env:BIBLIOTECA_PERF_URL
    if ($project -notmatch '^biblioteca-perf-[a-f0-9]{32}$' ) { throw 'Falta el identificador exclusivo del proyecto de pruebas.' }
    $uri = [uri]$url
    if ($uri.Scheme -ne 'http' -or $uri.Host -cne '127.0.0.1' -or $uri.Port -eq 8080 -or $uri.Port -lt 1 -or $uri.AbsolutePath -ne '/' -or $uri.Query -or $uri.Fragment -or $uri.UserInfo) { throw 'URL no permitida.' }

    function Docker-Json([string[]]$arguments) {
        $result = & docker @arguments 2>$null
        if ($LASTEXITCODE -ne 0) { throw 'Falló la consulta a Docker.' }
        return ($result | ConvertFrom-Json)
    }
    # Docker Desktop puede representar la misma ruta de Windows con un prefijo Linux.
    function Rutas-Montaje([string]$relativa) {
        $ruta = (Resolve-Path (Join-Path $PSScriptRoot $relativa)).Path.Replace('\', '/')
        $rutas = @($ruta)
        if ($ruta -match '^([A-Za-z]):/(.*)$') {
            $rutaLinux = $Matches[1].ToLower() + '/' + $Matches[2]
            $rutas += "/run/desktop/mnt/host/$rutaLinux", "/host_mnt/$rutaLinux"
        }
        return $rutas
    }

    function Comprobar-Montajes($item, [string]$servicio) {
        $montajes = @($item.Mounts)
        if ($servicio -eq 'importacion') {
            if ($montajes.Count -ne 1 -or $montajes[0].Type -cne 'bind' -or $montajes[0].Destination -cne '/datos' -or $montajes[0].RW -or $montajes[0].Source.Replace('\', '/') -inotin @(Rutas-Montaje '../catalogo')) {
                throw 'Importacion debe montar solo el catalogo del proyecto en modo lectura.'
            }
            if (!(Test-Path -LiteralPath (Join-Path $PSScriptRoot '../catalogo/catalogo_100k.zip') -PathType Leaf)) {
                throw 'No se encuentra el ZIP del catalogo.'
            }
        } elseif ($montajes.Count -ne 0) {
            throw "Montajes inesperados en $servicio."
        }
    }

    $db = @(Docker-Json @('inspect', "$project-db-1"))[0]
    $app = @(Docker-Json @('inspect', "$project-prestamos-1"))[0]
    $usuarios = @(Docker-Json @('inspect', "$project-usuarios-1"))[0]
    $catalogo = @(Docker-Json @('inspect', "$project-catalogo-1"))[0]
    $gateway = @(Docker-Json @('inspect', "$project-gateway-1"))[0]
    $importacion = @(Docker-Json @('inspect', "$project-importacion-1"))[0]
    $servicios = @($app, $usuarios, $catalogo, $importacion, $gateway)
    foreach ($item in @($db) + $servicios) {
        if (!$item.State.Running -or $item.State.Health.Status -cne 'healthy' -or $item.Config.Labels.'com.docker.compose.project' -cne $project) { throw 'Contenedor ajeno al proyecto o detenido.' }
    }
    if ($db.Config.Labels.'com.docker.compose.service' -cne 'db' -or $app.Config.Labels.'com.docker.compose.service' -cne 'prestamos' -or $db.Config.Image -cne 'postgres:17.11') { throw 'Servicios o imagen inesperados.' }
    if ($usuarios.Config.Labels.'com.docker.compose.service' -cne 'usuarios' -or $catalogo.Config.Labels.'com.docker.compose.service' -cne 'catalogo' -or $gateway.Config.Labels.'com.docker.compose.service' -cne 'gateway' -or $importacion.Config.Labels.'com.docker.compose.service' -cne 'importacion') { throw 'Servicios o imagen inesperados.' }
    foreach ($par in @(@($app, 'prestamos'), @($usuarios, 'usuarios'), @($catalogo, 'catalogo'), @($gateway, 'gateway'), @($importacion, 'importacion'))) {
        $item = $par[0]
        if ($item.Config.Image -cne "$project-$($par[1])" -or (($item.Config.Entrypoint -join '|') -cne 'java|-XX:MaxRAMPercentage=75|-jar|/app/app.jar') -or ($null -ne $item.Config.Cmd -and @($item.Config.Cmd).Count -ne 0)) { throw "Imagen o comando de $($par[1]) inesperados." }
        Comprobar-Montajes $item $par[1]
        if ($item.HostConfig.NetworkMode -eq 'host' -or $item.HostConfig.Privileged) { throw "Montajes, red o privilegios inesperados en $($par[1])." }
    }
    # Volumen de datos exclusivo de esta ejecucion y el mismo inicializador que el despliegue.
    $datos = @($db.Mounts | Where-Object Destination -eq '/var/lib/postgresql/data')
    $init = @($db.Mounts | Where-Object Destination -eq '/docker-entrypoint-initdb.d')
    $initPaths = @(Rutas-Montaje '../docker/postgres/init')
    if (@($db.Mounts).Count -ne 2 -or $datos.Count -ne 1 -or $datos[0].Type -cne 'volume' -or $datos[0].Name -cne "${project}_perf_pgdata" -or $init.Count -ne 1 -or $init[0].Type -cne 'bind' -or $init[0].RW -or $init[0].Source.Replace('\', '/') -inotin $initPaths) { throw 'Almacenamiento o inicializador inesperados.' }
    $volumen = @(Docker-Json @('volume', 'inspect', $datos[0].Name))[0]
    if ($volumen.Labels.'com.docker.compose.project' -cne $project) { throw 'Volumen ajeno al proyecto de pruebas.' }
    if ($db.HostConfig.NetworkMode -eq 'host' -or $app.HostConfig.NetworkMode -eq 'host' -or $db.HostConfig.Privileged -or $app.HostConfig.Privileged) { throw 'Modo de red o privilegios inseguros.' }
    if ($db.NetworkSettings.Ports.'5432/tcp' -or $db.HostConfig.PortBindings.PSObject.Properties.Count -gt 0) { throw 'PostgreSQL tiene puertos publicados.' }
    # Solo el gateway publica puerto; los cuatro microservicios son internos.
    foreach ($item in @($app, $usuarios, $catalogo, $importacion)) { if (@($item.HostConfig.PortBindings.PSObject.Properties).Count -gt 0) { throw 'Un servicio interno tiene puertos publicados.' } }
    $binding = @($gateway.NetworkSettings.Ports.'8080/tcp')
    if ($binding.Count -ne 1 -or $binding[0].HostIp -cne '127.0.0.1' -or [int]$binding[0].HostPort -ne $uri.Port -or @($gateway.HostConfig.PortBindings.PSObject.Properties).Count -ne 1) { throw 'El puerto HTTP no coincide con el contenedor esperado.' }
    $networkName = "$project`_perf"
    foreach ($item in @($db) + $servicios) {
        if (@($item.NetworkSettings.Networks.PSObject.Properties).Count -ne 1 -or !$item.NetworkSettings.Networks.$networkName) { throw 'Redes inesperadas.' }
    }
    if ('db' -cnotin @($db.NetworkSettings.Networks.$networkName.Aliases)) { throw 'Alias de base de datos inesperado.' }
    foreach ($item in $servicios) { if ('db' -cin @($item.NetworkSettings.Networks.$networkName.Aliases)) { throw 'Alias de base de datos inesperado.' } }
    $network = @(Docker-Json @('network', 'inspect', $networkName))[0]
    if ($network.Labels.'com.docker.compose.project' -cne $project -or @($network.Containers.PSObject.Properties).Count -ne 6 -or @(@($db) + $servicios | Where-Object { !$network.Containers.($_.Id) }).Count -ne 0) { throw 'La red no es exclusiva del proyecto.' }
    $dbEnv = @($db.Config.Env)
    foreach ($required in @('POSTGRES_DB=biblioteca_performance', 'POSTGRES_USER=perf_user')) { if ($required -cnotin $dbEnv) { throw 'Configuración PostgreSQL inesperada.' } }
    foreach ($required in @('SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/biblioteca_performance', 'SPRING_DATASOURCE_USERNAME=usuarios_user')) { if ($required -cnotin @($usuarios.Config.Env)) { throw 'Conexion configurada de Usuarios inesperada.' } }
    foreach ($required in @('SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/biblioteca_performance?currentSchema=prestamos', 'SPRING_DATASOURCE_USERNAME=prestamos_user')) { if ($required -cnotin @($app.Config.Env)) { throw 'Conexion configurada de Prestamos inesperada.' } }
    foreach ($required in @('SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/biblioteca_performance?currentSchema=catalogo,public', 'SPRING_DATASOURCE_USERNAME=catalogo_user', 'SERVICIOS_PRESTAMOS_URL=http://prestamos:8083')) { if ($required -cnotin @($catalogo.Config.Env)) { throw 'Conexion configurada de Catalogo inesperada.' } }
    foreach ($required in @('SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/biblioteca_performance?currentSchema=importacion', 'SPRING_DATASOURCE_USERNAME=importacion_user', 'SERVICIOS_CATALOGO_URL=http://catalogo:8082', 'IMPORTACION_AUTO=false', 'IMPORTACION_ARCHIVO=/datos/catalogo_100k.zip')) { if ($required -cnotin @($importacion.Config.Env)) { throw 'Configuracion de Importacion inesperada.' } }
    if ('SERVICIOS_CATALOGO_URL=http://catalogo:8082' -cnotin @($app.Config.Env)) { throw 'Destino de Catalogo inesperado en el backend.' }
    if ('SERVICIOS_USUARIOS_URL=http://usuarios:8081' -cnotin @($app.Config.Env)) { throw 'Destino de Usuarios inesperado en el backend.' }
    foreach ($required in @('SERVICIOS_USUARIOS_URL=http://usuarios:8081', 'SERVICIOS_PRESTAMOS_URL=http://prestamos:8083', 'SERVICIOS_CATALOGO_URL=http://catalogo:8082', 'SERVICIOS_IMPORTACION_URL=http://importacion:8084')) { if ($required -cnotin @($gateway.Config.Env)) { throw 'Rutas del gateway inesperadas.' } }
    foreach ($item in $servicios) {
        if (@(@($item.Config.Env) | Where-Object { $_ -match '^(SPRING_|JAVA_TOOL_OPTIONS=|JDK_JAVA_OPTIONS=|_JAVA_OPTIONS=)' -and $_ -notmatch '^SPRING_DATASOURCE_(URL|USERNAME|PASSWORD)=' }).Count -gt 0) { throw 'Configuración adicional de Spring o Java no permitida.' }
    }

    # Comprobacion de infraestructura: no registra usuarios ni modifica la base.
    $salud = Invoke-RestMethod -Uri "$url/api/health" -TimeoutSec 10
    if ($salud.estado -cne 'UP') { throw 'El gateway informa de un servicio no disponible.' }
    Write-Host 'Entorno verificado: contenedores, volumen exclusivo, red, conexiones configuradas y salud.'
    exit 0
} catch {
    Write-Error "Verificación de seguridad fallida: $($_.Exception.Message)" -ErrorAction Continue
    exit 1
}
