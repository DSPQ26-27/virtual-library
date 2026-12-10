$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
& powershell -NoProfile -NonInteractive -File .\verificar-entorno.ps1
if ($LASTEXITCODE -ne 0) { throw 'Entorno sin verificar.' }
@'
BEGIN;
DO $$ BEGIN
 IF EXISTS(SELECT 1 FROM catalogo.ejemplares) OR EXISTS(SELECT 1 FROM prestamos.prestamos) OR (SELECT count(*) FROM catalogo.libros)<>100000 THEN
 RAISE EXCEPTION 'Se requiere catalogo recien importado sin circulacion'; END IF;
END $$;
CREATE TEMP TABLE conservar ON COMMIT DROP AS SELECT id FROM catalogo.libros ORDER BY id LIMIT 10000;
DELETE FROM catalogo.libro_materias WHERE libro_id NOT IN (SELECT id FROM conservar);
DELETE FROM catalogo.libros WHERE id NOT IN (SELECT id FROM conservar);
DELETE FROM catalogo.materias m WHERE NOT EXISTS(SELECT 1 FROM catalogo.libro_materias lm WHERE lm.materia_id=m.id);
COMMIT;
ANALYZE catalogo.libros;
'@ | & docker exec -i "$env:BIBLIOTECA_PERF_PROJECT-db-1" psql -X -qAt -U perf_user -d biblioteca_performance -v ON_ERROR_STOP=1
if ($LASTEXITCODE -ne 0) { throw 'Fallo la reduccion transaccional.' }
# La importacion ya creo esta cuenta. Su sesion anterior se cerro al terminar.
$url=$env:BIBLIOTECA_PERF_URL
$session=New-Object Microsoft.PowerShell.Commands.WebRequestSession
$autenticado=$false
try {
    $csrf=Invoke-RestMethod -Uri "$url/api/auth/csrf" -WebSession $session -TimeoutSec 30
    $login=@{email='importacion-perf@example.test';password='Importacion123!'} | ConvertTo-Json -Compress
    $usuario=Invoke-RestMethod -Method Post -Uri "$url/api/auth/login" -WebSession $session -Headers @{'X-CSRF-TOKEN'=$csrf.token} -ContentType 'application/json' -Body $login -TimeoutSec 30
    $autenticado=$true
    if ($usuario.email -ne 'importacion-perf@example.test' -or 'LIBRARIAN' -notin @($usuario.roles)) { throw 'Cuenta de importacion no valida.' }
    $r=Invoke-RestMethod -Uri "$url/api/libros?size=1" -WebSession $session -TimeoutSec 30
    if ($r.totalElements -ne 10000) { throw 'La API no confirma los 10000 libros.' }
} finally {
    if ($autenticado) {
        try {
            $csrf=Invoke-RestMethod -Uri "$url/api/auth/csrf" -WebSession $session -TimeoutSec 30
            Invoke-RestMethod -Method Post -Uri "$url/api/auth/logout" -WebSession $session -Headers @{'X-CSRF-TOKEN'=$csrf.token} -TimeoutSec 30 | Out-Null
        } catch { Write-Warning 'No se pudo cerrar la sesion de comprobacion.' }
    }
}
