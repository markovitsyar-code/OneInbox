# Builds and signs OneInbox-desktop-<version>.msix from the app image made by Gradle (createDistributable)
# and the notification helper (dotnet publish). Run on Windows (GitHub Actions windows-latest).
param(
  [Parameter(Mandatory = $true)][string]$Version,      # e.g. 1.0.12
  [Parameter(Mandatory = $true)][string]$AppImage,     # desktop/build/compose/binaries/main/app/OneInbox
  [Parameter(Mandatory = $true)][string]$Helper,       # folder with OneInboxNotify.exe
  [Parameter(Mandatory = $true)][string]$OutFile,
  [string]$CertPassword = ""
)
$ErrorActionPreference = "Stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path

$sdk = Get-ChildItem "C:\Program Files (x86)\Windows Kits\10\bin" -Directory |
  Where-Object { Test-Path (Join-Path $_.FullName "x64\makeappx.exe") } | Sort-Object Name -Descending | Select-Object -First 1
if (-not $sdk) { throw "Windows SDK (makeappx.exe) not found" }
$makeappx = Join-Path $sdk.FullName "x64\makeappx.exe"
$signtool = Join-Path $sdk.FullName "x64\signtool.exe"
Write-Host "Using $makeappx"

$layout = Join-Path $env:RUNNER_TEMP "msix-layout"
if (Test-Path $layout) { Remove-Item $layout -Recurse -Force }
Copy-Item $AppImage $layout -Recurse
Copy-Item (Join-Path $Helper "OneInboxNotify.exe") $layout
# The app looks for the helper next to its resources too.
if (Test-Path (Join-Path $layout "app")) { Copy-Item (Join-Path $Helper "OneInboxNotify.exe") (Join-Path $layout "app") }
Copy-Item (Join-Path $here "Assets") (Join-Path $layout "Assets") -Recurse
(Get-Content (Join-Path $here "AppxManifest.xml") -Raw).Replace("VERSION", "$Version.0") | Set-Content (Join-Path $layout "AppxManifest.xml") -Encoding UTF8

& $makeappx pack /o /d $layout /p $OutFile
if ($LASTEXITCODE -ne 0) { throw "makeappx failed" }
if (-not $CertPassword) { Write-Host "No certificate password: package built but NOT signed"; exit 0 }
& $signtool sign /fd SHA256 /f (Join-Path $here "oneinbox-msix.pfx") /p $CertPassword $OutFile
if ($LASTEXITCODE -ne 0) { throw "signtool failed" }
Write-Host "Built $OutFile"
