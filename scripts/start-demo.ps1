param(
    [ValidateRange(1, 65535)]
    [int]$WebPort = 15173
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$composeArgs = @('-p', 'ctms21-tourism', '-f', 'compose.yaml', '-f', 'compose.tourism-demo.yaml')
$previousWebPort = $env:WEB_PORT

function Invoke-DemoCompose {
    & docker compose @composeArgs @args
    if ($LASTEXITCODE -ne 0) {
        throw "Docker Compose failed with exit code $LASTEXITCODE."
    }
}

Push-Location -LiteralPath $repoRoot
try {
    $env:WEB_PORT = [string]$WebPort
    # Reset only the isolated tourism Compose project's database volume.
    Invoke-DemoCompose down --volumes
    Invoke-DemoCompose up -d --build --wait backend
    Invoke-DemoCompose cp src/backend/src/test/resources/fixtures/pa5_tourism_demo.sql db:/tmp/pa5_tourism_demo.sql
    Invoke-DemoCompose exec -T db psql -X -1 -v ON_ERROR_STOP=1 -U ctms21_demo -d ctms21_tourism -f /tmp/pa5_tourism_demo.sql
    Invoke-DemoCompose up -d --build --wait web
    Write-Host "Tourism demo: http://127.0.0.1:$WebPort"
} finally {
    $env:WEB_PORT = $previousWebPort
    Pop-Location
}
