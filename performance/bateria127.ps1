param([Parameter(Mandatory=$true)][ValidateSet('Resistencia','Escalabilidad','Fallo','Todo')][string]$Prueba)
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$fallos=@()
$pruebas=if ($Prueba -eq 'Todo') {@('Resistencia','Escalabilidad','Fallo')} else {@($Prueba)}
foreach ($tipo in $pruebas) {
    $tamanos=if ($tipo -eq 'Escalabilidad') {@(10000,100000)} else {@(100000)}
    foreach ($libros in $tamanos) {
        & powershell -NoProfile -ExecutionPolicy Bypass -File .\ejecutar.ps1 -Prueba127 $tipo -Libros127 $libros
        if ($LASTEXITCODE -ne 0) { $fallos += "$tipo-$libros"; if ($tipo -ne 'Escalabilidad') { throw "Revisar el informe de $tipo antes de continuar." } }
    }
}


if ($fallos.Count) { throw "Revisar casos que incumplen criterios: $($fallos -join ',')" }
