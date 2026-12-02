#Requires -Version 7.0
<#
.SYNOPSIS
  Publish one plugin release and update the local CPPlayer catalog.

.DESCRIPTION
  Wraps scripts/publish-plugin.mjs. By default it packages the plugin, updates
  v2/index.json and index.json, and validates the legacy catalog. It does not
  upload or push unless -Publish / -Upload / -Push is passed.

.EXAMPLE
  pwsh -File scripts/publish-plugin.ps1 -Config E:/project/kugouMusic-api-cpplayer/publish.json -DryRun

.EXAMPLE
  pwsh -File scripts/publish-plugin.ps1 -Config E:/project/kugouMusic-api-cpplayer/publish.json -Publish
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$Config,
    [string]$Version,
    [string]$Changelog,
    [switch]$SetVersion,
    [int]$VersionCode,
    [switch]$Upload,
    [switch]$Commit,
    [switch]$Push,
    [switch]$Publish,
    [switch]$SkipV1,
    [switch]$SkipV2,
    [switch]$Replace,
    [switch]$DryRun,
    [switch]$Json
)

$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$node = Get-Command node -ErrorAction Stop

$arguments = [Collections.Generic.List[string]]::new()
$arguments.Add((Join-Path $PSScriptRoot 'publish-plugin.mjs'))
$arguments.Add('--config')
$arguments.Add((Resolve-Path -LiteralPath $Config).Path)

if ($Version) { $arguments.Add('--version'); $arguments.Add($Version) }
if ($Changelog) { $arguments.Add('--changelog'); $arguments.Add($Changelog) }
if ($SetVersion) { $arguments.Add('--set-version') }
if ($PSBoundParameters.ContainsKey('VersionCode')) { $arguments.Add('--version-code'); $arguments.Add([string]$VersionCode) }
if ($Upload -or $Publish) { $arguments.Add('--upload') }
if ($Commit -or $Push -or $Publish) { $arguments.Add('--commit') }
if ($Push -or $Publish) { $arguments.Add('--push') }
if ($SkipV1) { $arguments.Add('--skip-v1') }
if ($SkipV2) { $arguments.Add('--skip-v2') }
if ($Replace) { $arguments.Add('--replace') }
if ($DryRun) { $arguments.Add('--dry-run') }
if ($Json) { $arguments.Add('--json') }

Push-Location $root
try {
    & $node.Source @arguments
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
}
