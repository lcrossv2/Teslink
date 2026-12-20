param([switch]$Offline)

& (Join-Path $PSScriptRoot 'Build-App.ps1') -Offline:$Offline -Headless
