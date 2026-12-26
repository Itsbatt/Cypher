param(
    [string]$Version = "1.7.4"
)

$ErrorActionPreference = "Stop"
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$WorkspaceRoot = Resolve-Path (Join-Path $ScriptDir "..\..\..")
$DistDir = Join-Path $WorkspaceRoot "dist"
New-Item -ItemType Directory -Force -Path $DistDir | Out-Null

$WixCmd = Get-Command wix -ErrorAction SilentlyContinue
if (-not $WixCmd) {
    Write-Warning "WiX Toolset v4 (wix.exe) no está instalado en este equipo."
    Write-Host "El manifiesto MSI per-user está listo en: $(Join-Path $ScriptDir 'cypher-desktop.wxs')"
    Write-Host "UpgradeCode configurado: 7c1f9a52-6f1b-4c59-9b0e-2f5f2f7b6a10"
    Write-Host "Instala WiX con: dotnet tool install --global wix"
    exit 0
}

$OutMsi = Join-Path $DistDir "CypherMusic-$Version.msi"
& wix build (Join-Path $ScriptDir "cypher-desktop.wxs") -o $OutMsi
if ($LASTEXITCODE -ne 0) {
    throw "WiX build falló con código $LASTEXITCODE"
}
Write-Host "MSI per-user generado en: $OutMsi"
