#Requires -Version 7.0
$ErrorActionPreference = 'Stop'
& (Join-Path $PSScriptRoot 'wsl-gradle.ps1') @args
exit $LASTEXITCODE
