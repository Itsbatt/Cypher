param(
    [string]$Version = "1.7.4"
)

$ErrorActionPreference = "Stop"
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$WorkspaceRoot = Resolve-Path (Join-Path $ScriptDir "..\..\..")
$RepoRoot = Resolve-Path (Join-Path $WorkspaceRoot "..")
$ReleaseExe = Join-Path $WorkspaceRoot "target\release\cypher-desktop.exe"
$YtDlpSrc = Join-Path $RepoRoot "desktop\src\main\resources\native\yt-dlp.exe"
$IconSrc = Join-Path $RepoRoot "desktop\packaging\cypher.ico"

if (-not (Test-Path $ReleaseExe)) {
    throw "No se encontró el binario release en $ReleaseExe. Ejecuta 'cargo build --release' primero."
}

$DistDir = Join-Path $WorkspaceRoot "dist"
$StageDir = Join-Path $DistDir "CypherMusic-$Version-windows-portable"
$ZipPath = Join-Path $DistDir "CypherMusic-$Version-windows-portable.zip"

if (Test-Path $StageDir) { Remove-Item -Recurse -Force $StageDir }
if (Test-Path $ZipPath) { Remove-Item -Force $ZipPath }

New-Item -ItemType Directory -Force -Path $StageDir | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $StageDir "data") | Out-Null

Copy-Item $ReleaseExe (Join-Path $StageDir "cypher-desktop.exe")
New-Item -ItemType File -Force -Path (Join-Path $StageDir ".portable") | Out-Null

if (Test-Path $IconSrc) {
    Copy-Item $IconSrc (Join-Path $StageDir "cypher.ico")
}
if (Test-Path $YtDlpSrc) {
    Copy-Item $YtDlpSrc (Join-Path $StageDir "yt-dlp.exe")
} else {
    Write-Warning "No se encontró yt-dlp.exe en $YtDlpSrc"
}

Compress-Archive -Path (Join-Path $StageDir "*") -DestinationPath $ZipPath -Force
Write-Host "Portable ZIP generado: $ZipPath"
