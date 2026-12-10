<#
.SYNOPSIS
  比较两版 Provider SDK JAR 的公开签名，禁止 GA 之后删除或改签名。

.DESCRIPTION
  L2（JVM/JAR 适配器）层是三方可安装面：作者按旧 SDK 编译出的 JAR 会在宿主里
  直接反射加载，因此**删类、删成员、改构造器签名**都是破坏性变更，而 Kotlin
  源码层面的「加一个带默认值的字段」在字节码里就是构造器换签名。

  本脚本用 javap 抽取两版的类与成员签名，只报「上一版有、这一版没有」的条目；
  新增永远通过。退出码 1 表示存在破坏。

.EXAMPLE
  pwsh -File scripts/verify-sdk-binary-compat.ps1 `
    -Previous artifacts/provider-sdk/maven/cp/player/provider-sdk-kmp-desktop/0.1.0/provider-sdk-kmp-desktop-0.1.0.jar `
    -Current  provider-sdk-kmp/build/libs/provider-sdk-kmp-desktop.jar
#>
param(
    [Parameter(Mandatory = $true)][string]$Previous,
    [Parameter(Mandatory = $true)][string]$Current,
    [string]$Javap = "E:/java/bin/javap.exe"
)

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Get-JarSignature([string]$Jar) {
    $path = (Resolve-Path -LiteralPath $Jar).Path
    $zip = [System.IO.Compression.ZipFile]::OpenRead($path)
    try {
        $classes = @($zip.Entries |
            Where-Object { $_.FullName -like "*.class" -and $_.FullName -notlike "META-INF/*" } |
            ForEach-Object { ($_.FullName -replace '\.class$', '') -replace '/', '.' } |
            # $1 / $2 ... are Kotlin lambda and anonymous classes: implementation
            # details, never part of the adapter-facing surface.
            Where-Object { $_ -notmatch '\$\d+$' } |
            Sort-Object -Unique)
    } finally {
        $zip.Dispose()
    }
    if ($classes.Count -eq 0) { throw "No classes in $Jar" }

    $output = & $Javap -p -classpath $path @classes 2>&1
    if ($LASTEXITCODE -ne 0) { throw "javap failed for $Jar`n$($output -join "`n")" }

    $map = @{}
    $current = $null
    foreach ($line in $output) {
        $text = [string]$line
        if ($text -match '^(?:public |protected |private |final |abstract |open |sealed |static )*(?:class|interface|enum) ([A-Za-z0-9_.$]+)') {
            $current = $Matches[1]
            $map[$current] = [System.Collections.Generic.List[string]]::new()
            continue
        }
        if ($null -ne $current -and $text.Trim() -and $text -notmatch '^\s*Compiled from' -and $text -notmatch '^\s*[{}]\s*$') {
            # Only public/protected members form the adapter-facing surface.
            # Kotlin's inlined lambdas and synthetic accessors are private or
            # package-private and may change freely.
            if ($text -notmatch '^\s*(public|protected)\s') { continue }
            $map[$current].Add(($text -replace '\s+', ' ').Trim())
        }
    }
    return $map
}

$before = Get-JarSignature $Previous
$after = Get-JarSignature $Current

$problems = [System.Collections.Generic.List[string]]::new()
foreach ($class in $before.Keys) {
    if (-not $after.ContainsKey($class)) {
        $problems.Add("Removed class: $class")
        continue
    }
    foreach ($member in $before[$class]) {
        if (-not $after[$class].Contains($member)) {
            $problems.Add("Removed or retyped member: $class :: $member")
        }
    }
}

if ($problems.Count -gt 0) {
    Write-Host "Provider SDK binary compatibility broken ($($problems.Count) entries):"
    $problems | Select-Object -First 200 | ForEach-Object { Write-Host "  $_" }
    if ($problems.Count -gt 200) { Write-Host "  ... $($problems.Count - 200) more" }
    exit 1
}

Write-Host "Provider SDK binary compatibility holds: $($before.Count) classes, no removals."
exit 0
