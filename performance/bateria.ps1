param([Parameter(Mandatory=$true)][ValidateSet('Smoke','Carga','Estres','Todo')][string]$Prueba)
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$pruebas = if ($Prueba -eq 'Todo') { @('Smoke','Carga','Estres') } else { @($Prueba) }
$fallos=@()
foreach ($tipo in $pruebas) {
    $niveles = switch ($tipo) { 'Carga' { @(10,25,50) }; default { @(1) } }
    foreach ($nivel in $niveles) {
        $caso = switch ($tipo) { 'Carga' { "carga-$nivel" }; 'Estres' {'estres'}; default { 'smoke' } }
        $duracion = if ($tipo -eq 'Carga') { 300 } elseif ($tipo -eq 'Estres') { 1800 } else { 30 }
        Write-Host "Iniciando $caso con una base nueva. La preparacion queda fuera de Gatling."
        $inicioCaso=[DateTime]::UtcNow
        & powershell -NoProfile -ExecutionPolicy Bypass -File .\ejecutar.ps1 -PrepararDatos -Modo $tipo -Usuarios $(if ($tipo -eq 'Carga') {$nivel} else {1}) -Duracion $duracion -Caso $caso
        $codigo=$LASTEXITCODE
        $ruta=Join-Path $PSScriptRoot "../docs/performance/$caso/resumen.json"
        if (!(Test-Path -LiteralPath $ruta) -or (Get-Item -LiteralPath $ruta).LastWriteTimeUtc -lt $inicioCaso) { throw "No se genero un informe nuevo para $caso. Revisar la terminal." }
        $resumen=Get-Content -LiteralPath $ruta -Raw | ConvertFrom-Json
        if ($resumen.estado -eq 'invalida') { throw "Ejecucion invalida en ${caso}: revisar cuentas agotadas o visitas recortadas. No se interpreta como capacidad." }
        if ($codigo -ne 0) {
            $fallos += $caso
            if ($tipo -eq 'Smoke') { throw 'El smoke debe pasar antes de carga o estres.' }
            if ($tipo -eq 'Estres') { throw 'El estres no termino correctamente. Revisar la integridad y los errores de ejecucion.' }
        }
    }
}
if ($fallos.Count) { Write-Warning "Casos que incumplen los criterios: $($fallos -join ', '). Informes conservados."; exit 1 }
