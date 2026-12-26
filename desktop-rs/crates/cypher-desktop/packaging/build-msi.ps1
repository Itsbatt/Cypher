param(
    [string]$Version = "1.7.4"
)

$ErrorActionPreference = "Stop"
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$WorkspaceRoot = Resolve-Path (Join-Path $ScriptDir "..\..\..")
$DistDir = Join-Path $WorkspaceRoot "dist"
New-Item -ItemType Directory -Force -Path $DistDir | Out-Null

$WixCmd = Get-Command wix -ErrorAction SilentlyContinue
$PortableWixDll = Join-Path $env:LOCALAPPDATA "wix-cli-4.0.6\tools\net6.0\any\wix.dll"
if (-not $WixCmd -and -not (Test-Path $PortableWixDll)) {
    Write-Warning "WiX Toolset v4 (wix.exe) no está instalado en este equipo."
    Write-Host "El manifiesto MSI per-user está listo en: $(Join-Path $ScriptDir 'cypher-desktop.wxs')"
    Write-Host "UpgradeCode configurado: 7c1f9a52-6f1b-4c59-9b0e-2f5f2f7b6a10"
    Write-Host "Instala WiX con: dotnet tool install --global wix"
    exit 0
}

$OutMsi = Join-Path $DistDir "CypherMusic-$Version.msi"
Push-Location $ScriptDir
try {
    if ($WixCmd) {
        & wix build "cypher-desktop.wxs" -o $OutMsi
    } else {
        & dotnet $PortableWixDll build "cypher-desktop.wxs" -o $OutMsi
    }
    if ($LASTEXITCODE -ne 0) {
        throw "WiX build falló con código $LASTEXITCODE"
    }
} finally {
    Pop-Location
}
Write-Host "MSI per-user generado en: $OutMsi"
