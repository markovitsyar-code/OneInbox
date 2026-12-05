# Installs or upgrades One Inbox for Windows.
# 1. Trusts the One Inbox certificate on this PC (once; needs administrator rights).
# 2. Installs the newest OneInbox-desktop-*.msix in this folder. Upgrades keep your accounts and data.
$ErrorActionPreference = "Stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$cer = Join-Path $here "OneInbox-certificate.cer"
$msix = Get-ChildItem $here -Filter "OneInbox-desktop-*.msix" | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $msix) { Write-Host "Put this script in the same folder as the OneInbox-desktop-....msix file."; Read-Host "Press Enter to close"; exit 1 }

$thumb = (New-Object System.Security.Cryptography.X509Certificates.X509Certificate2 $cer).Thumbprint
$trusted = (Get-ChildItem Cert:\LocalMachine\TrustedPeople | Where-Object { $_.Thumbprint -eq $thumb }) -and
           (Get-ChildItem Cert:\LocalMachine\Root | Where-Object { $_.Thumbprint -eq $thumb })
if (-not $trusted) {
  $isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
  if (-not $isAdmin) {
    Write-Host "Asking for administrator rights to trust the One Inbox certificate (only the first time)..."
    Start-Process powershell -Verb RunAs -Wait -ArgumentList "-NoProfile -ExecutionPolicy Bypass -Command Import-Certificate -FilePath '$cer' -CertStoreLocation Cert:\LocalMachine\TrustedPeople; Import-Certificate -FilePath '$cer' -CertStoreLocation Cert:\LocalMachine\Root"
  } else {
    Import-Certificate -FilePath $cer -CertStoreLocation Cert:\LocalMachine\TrustedPeople | Out-Null
    Import-Certificate -FilePath $cer -CertStoreLocation Cert:\LocalMachine\Root | Out-Null
  }
}
Write-Host "Installing $($msix.Name)..."
Add-AppxPackage -Path $msix.FullName -ForceUpdateFromAnyVersion -ForceApplicationShutdown
Write-Host "Done. Open One Inbox from the Start menu."
Start-Process "shell:AppsFolder\$((Get-AppxPackage OneInbox.Desktop).PackageFamilyName)!OneInbox"
