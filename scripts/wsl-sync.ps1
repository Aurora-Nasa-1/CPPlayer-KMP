#Requires -Version 7.0
<#
.SYNOPSIS
    Bidirectional sync and full migration between Windows (source repo) and WSL2 XFS workspace.

.USAGE
    pwsh -File scripts/wsl-sync.ps1 status
    pwsh -File scripts/wsl-sync.ps1 migrate [-Force] [-DryRun]
    pwsh -File scripts/wsl-sync.ps1 push [-Force] [-DryRun] [-SkipIgnored] [-IncludeReference] [-SyncRefs]
    pwsh -File scripts/wsl-sync.ps1 pull [-Force] [-DryRun] [-SkipIgnored] [-IncludeReference] [-SyncRefs]
    pwsh -File scripts/wsl-sync.ps1 auto [-Force] [-DryRun] [-SkipIgnored] [-IncludeReference]
#>
$ErrorActionPreference = 'Stop'

$Action = 'status'
$ActionSet = $false
$Force = $false
$DryRun = $false
$SkipIgnored = $false
$IncludeReference = $false
$SyncRefs = $false
$Distro = 'cachyos'
$WslRepo = '/home/vos/workspace/CPPlayer-KMP'

for ($i = 0; $i -lt $args.Count; $i++) {
    $a = [string]$args[$i]
    switch -Regex ($a) {
        '^(status|migrate|push|pull|auto)$' {
            if (-not $ActionSet) { $Action = $a.ToLowerInvariant(); $ActionSet = $true }
            else { throw "Unexpected extra action '$a'." }
        }
        '^-Action$' {
            if ($i + 1 -ge $args.Count) { throw '-Action requires a value.' }
            $Action = ([string]$args[++$i]).ToLowerInvariant()
            $ActionSet = $true
        }
        '^-Force$' { $Force = $true }
        '^-DryRun$' { $DryRun = $true }
        '^-SkipIgnored$' { $SkipIgnored = $true }
        '^-IncludeReference$' { $IncludeReference = $true }
        '^-SyncRefs$' { $SyncRefs = $true }
        '^-Distro$' {
            if ($i + 1 -ge $args.Count) { throw '-Distro requires a value.' }
            $Distro = [string]$args[++$i]
        }
        '^-WslRepo$' {
            if ($i + 1 -ge $args.Count) { throw '-WslRepo requires a value.' }
            $WslRepo = [string]$args[++$i]
        }
        '^(-h|--help|-\?)$' {
            Write-Host 'Usage: pwsh -File scripts/wsl-sync.ps1 [status|migrate|push|pull|auto] [-Force] [-DryRun] [-SkipIgnored] [-IncludeReference] [-SyncRefs] [-Distro <name>] [-WslRepo <path>]'
            exit 0
        }
        default { throw "Unknown argument: $a" }
    }
}

$WinRepo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$Utf8NoBom = [System.Text.UTF8Encoding]::new($false)
$IgnoreWorkingPattern = '^(local\.properties|hs_err_pid.*\.log|replay_pid.*\.log|[^/]+\.init\.gradle|build-verify-.*|\.gradle-verify-.*|artifacts/.*)$'

function ConvertTo-BashSingleQuoted([string]$Value) {
    return "'" + $Value.Replace("'", "'""'""'") + "'"
}

function Invoke-GitRawBytes {
    param([string]$RepoDir, [string[]]$GitArgs, [switch]$AllowFail)
    $psi = [System.Diagnostics.ProcessStartInfo]::new()
    $psi.FileName = 'git'
    $psi.WorkingDirectory = $RepoDir
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    foreach ($a in $GitArgs) { $psi.ArgumentList.Add($a) }
    $proc = [System.Diagnostics.Process]::Start($psi)
    $ms = [System.IO.MemoryStream]::new()
    $proc.StandardOutput.BaseStream.CopyTo($ms)
    $err = $proc.StandardError.ReadToEnd()
    $proc.WaitForExit()
    if (-not $AllowFail -and $proc.ExitCode -ne 0) {
        throw "git $($GitArgs -join ' ') failed ($($proc.ExitCode)): $err"
    }
    return [pscustomobject]@{
        ExitCode = $proc.ExitCode
        Bytes    = $ms.ToArray()
        Stderr   = $err
    }
}

function Split-NullSeparatedUtf8([byte[]]$Bytes) {
    $items = [Collections.Generic.List[string]]::new()
    $start = 0
    for ($i = 0; $i -lt $Bytes.Length; $i++) {
        if ($Bytes[$i] -eq 0) {
            $items.Add($Utf8NoBom.GetString($Bytes, $start, $i - $start))
            $start = $i + 1
        }
    }
    if ($start -lt $Bytes.Length) {
        $items.Add($Utf8NoBom.GetString($Bytes, $start, $Bytes.Length - $start))
    }
    return $items
}

function Invoke-WslStream {
    param([string]$BashScript, [byte[]]$StdinBytes = $null, [switch]$BinaryStdout)
    $psi = [System.Diagnostics.ProcessStartInfo]::new()
    $psi.FileName = 'wsl.exe'
    $psi.UseShellExecute = $false
    $psi.RedirectStandardInput = ($null -ne $StdinBytes)
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    if (-not $BinaryStdout) {
        $psi.StandardOutputEncoding = $Utf8NoBom
    }
    $psi.StandardErrorEncoding = $Utf8NoBom
    foreach ($a in @('-d', $Distro, '-e', 'bash', '-lc', ($BashScript.Replace("`r`n", "`n")))) {
        $psi.ArgumentList.Add($a)
    }

    $proc = [System.Diagnostics.Process]::Start($psi)
    $ms = $null
    $stdoutTask = if ($BinaryStdout) {
        $ms = [System.IO.MemoryStream]::new()
        $proc.StandardOutput.BaseStream.CopyToAsync($ms)
    } else {
        $proc.StandardOutput.ReadToEndAsync()
    }
    $stderrTask = $proc.StandardError.ReadToEndAsync()
    $writeErr = $null
    if ($null -ne $StdinBytes) {
        try {
            $proc.StandardInput.BaseStream.Write($StdinBytes, 0, $StdinBytes.Length)
            $proc.StandardInput.BaseStream.Close()
        } catch [System.IO.IOException] {
            $writeErr = $_.Exception.Message
        }
    }
    $proc.WaitForExit()
    if ($BinaryStdout) {
        $stdoutTask.GetAwaiter().GetResult()
        $stdoutVal = $ms.ToArray()
    } else {
        $stdoutVal = $stdoutTask.GetAwaiter().GetResult()
    }
    $stderrVal = $stderrTask.GetAwaiter().GetResult()
    if ($writeErr -and $proc.ExitCode -eq 0) {
        $stderrVal = "stdin write error: $writeErr`n$stderrVal"
    }
    return [pscustomobject]@{
        ExitCode    = $proc.ExitCode
        Stdout      = if ($BinaryStdout) { $null } else { $stdoutVal }
        StdoutBytes = if ($BinaryStdout) { $stdoutVal } else { $null }
        Stderr      = $stderrVal
    }
}

function Write-TarHeader {
    param(
        [System.IO.Stream]$Stream,
        [string]$Name,
        [int]$Mode,
        [long]$Size,
        [byte]$TypeFlag,
        [long]$MtimeUnix = 0
    )
    $header = [byte[]]::new(512)
    $ascii = [System.Text.Encoding]::ASCII
    $nameBytes = $ascii.GetBytes($Name)
    [Array]::Copy($nameBytes, 0, $header, 0, [Math]::Min(100, $nameBytes.Length))
    [Array]::Copy($ascii.GetBytes(([Convert]::ToString($Mode, 8).PadLeft(7, '0')) + "`0"), 0, $header, 100, 8)
    [Array]::Copy($ascii.GetBytes("0000000`0"), 0, $header, 108, 8)
    [Array]::Copy($ascii.GetBytes("0000000`0"), 0, $header, 116, 8)
    [Array]::Copy($ascii.GetBytes(([Convert]::ToString($Size, 8).PadLeft(11, '0')) + "`0"), 0, $header, 124, 12)
    [Array]::Copy($ascii.GetBytes(([Convert]::ToString($MtimeUnix, 8).PadLeft(11, '0')) + "`0"), 0, $header, 136, 12)
    [Array]::Copy($ascii.GetBytes('        '), 0, $header, 148, 8)
    $header[156] = $TypeFlag
    [Array]::Copy($ascii.GetBytes("ustar`0"), 0, $header, 257, 6)
    [Array]::Copy($ascii.GetBytes('00'), 0, $header, 263, 2)
    [int]$sum = 0
    for ($i = 0; $i -lt 512; $i++) { $sum += $header[$i] }
    [Array]::Copy($ascii.GetBytes(([Convert]::ToString($sum, 8).PadLeft(6, '0')) + "`0 "), 0, $header, 148, 8)
    $Stream.Write($header, 0, 512)
}

function Add-TarEntry {
    param(
        [System.IO.Stream]$Stream,
        [string]$EntryPath,
        [byte[]]$Content,
        [int]$Mode = 420,
        [long]$MtimeUnix = 0
    )
    $pathBytes = $Utf8NoBom.GetBytes($EntryPath)
    $needsPax = $pathBytes.Length -gt 99
    if (-not $needsPax) {
        foreach ($b in $pathBytes) {
            if ($b -gt 127) { $needsPax = $true; break }
        }
    }
    if ($needsPax) {
        $body = "path=$EntryPath`n"
        $bodyLen = $Utf8NoBom.GetByteCount($body)
        $total = 0
        for ($d = 1; $d -le 12; $d++) {
            $candidate = $bodyLen + 1 + $d
            if ($candidate.ToString().Length -eq $d) { $total = $candidate; break }
        }
        $paxBytes = $Utf8NoBom.GetBytes("$total $body")
        Write-TarHeader -Stream $Stream -Name 'PaxHeader/entry' -Mode 420 -Size $paxBytes.Length -TypeFlag ([byte][char]'x') -MtimeUnix $MtimeUnix
        $Stream.Write($paxBytes, 0, $paxBytes.Length)
        $pad = (512 - ($paxBytes.Length % 512)) % 512
        if ($pad -gt 0) { $Stream.Write([byte[]]::new($pad), 0, $pad) }
        $fallbackName = 'pax_' + [BitConverter]::ToString([System.Security.Cryptography.SHA256]::HashData($pathBytes)).Replace('-', '').Substring(0, 16)
    } else {
        $fallbackName = $EntryPath
    }
    Write-TarHeader -Stream $Stream -Name $fallbackName -Mode $Mode -Size $Content.Length -TypeFlag ([byte][char]'0') -MtimeUnix $MtimeUnix
    if ($Content.Length -gt 0) {
        $Stream.Write($Content, 0, $Content.Length)
        $pad = (512 - ($Content.Length % 512)) % 512
        if ($pad -gt 0) { $Stream.Write([byte[]]::new($pad), 0, $pad) }
    }
}

function Get-FileSha256Hex([string]$FullPath) {
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $fs = [IO.File]::Open($FullPath, [IO.FileMode]::Open, [IO.FileAccess]::Read, ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
        try { return [Convert]::ToHexString($sha.ComputeHash($fs)).ToLowerInvariant() } finally { $fs.Dispose() }
    } finally { $sha.Dispose() }
}

function Get-WinSharedIgnoredPaths([bool]$WithReference) {
    $result = [Collections.Generic.List[string]]::new()
    foreach ($leaf in @('AGENTS.md', 'sentry.properties')) {
        $p = Join-Path $WinRepo $leaf
        if (Test-Path -LiteralPath $p -PathType Leaf) { $result.Add($leaf) }
    }
    $scriptsDir = Join-Path $WinRepo 'scripts'
    if (Test-Path -LiteralPath $scriptsDir -PathType Container) {
        foreach ($f in Get-ChildItem -LiteralPath $scriptsDir -File -ErrorAction SilentlyContinue) {
            if ($f.Name -match '(vip|license|keygen)') {
                $result.Add('scripts/' + $f.Name)
            }
        }
    }
    $walkRules = @(
        @{ Rel = '.workbuddy'; Exclude = @('trash') },
        @{ Rel = '.workbuddy-ai'; Exclude = @() },
        @{ Rel = 'native'; Exclude = @('target', 'target-*', '*.dll', '*.so', '*.dylib', '*.exe', '*.pdb', '*.lib', '*.a') }
    )
    if ($WithReference) {
        $walkRules += @{ Rel = 'reference'; Exclude = @('build', '.gradle', 'target', 'node_modules', '.dart_tool', '.cxx') }
    }
    foreach ($rule in $walkRules) {
        $baseDir = Join-Path $WinRepo ($rule.Rel.Replace('/', '\'))
        if (-not (Test-Path -LiteralPath $baseDir -PathType Container)) { continue }
        $stack = [Collections.Generic.Stack[string]]::new()
        $stack.Push($baseDir)
        while ($stack.Count -gt 0) {
            $cur = $stack.Pop()
            foreach ($dir in [IO.Directory]::EnumerateDirectories($cur)) {
                $name = [IO.Path]::GetFileName($dir)
                $skip = $false
                foreach ($pat in $rule.Exclude) {
                    if ($name -like $pat) { $skip = $true; break }
                }
                if (-not $skip) { $stack.Push($dir) }
            }
            foreach ($file in [IO.Directory]::EnumerateFiles($cur)) {
                $name = [IO.Path]::GetFileName($file)
                $skip = $false
                foreach ($pat in $rule.Exclude) {
                    if ($name -like $pat) { $skip = $true; break }
                }
                if (-not $skip) {
                    $rel = [IO.Path]::GetRelativePath($WinRepo, $file).Replace('\', '/')
                    $result.Add($rel)
                }
            }
        }
    }
    return $result
}

function Get-WinSnapshot([bool]$WithReference) {
    $head = (Invoke-GitRawBytes $WinRepo @('rev-parse', 'HEAD')).Bytes
    $headSha = $Utf8NoBom.GetString($head).Trim()
    $branchRes = Invoke-GitRawBytes $WinRepo @('symbolic-ref', '--quiet', '--short', 'HEAD') -AllowFail
    $branch = if ($branchRes.ExitCode -eq 0) { $Utf8NoBom.GetString($branchRes.Bytes).Trim() } else { '' }
    $originRes = Invoke-GitRawBytes $WinRepo @('remote', 'get-url', 'origin') -AllowFail
    $originUrl = if ($originRes.ExitCode -eq 0) { $Utf8NoBom.GetString($originRes.Bytes).Trim() } else { '' }

    $execSet = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $stageBytes = (Invoke-GitRawBytes $WinRepo @('-c', 'core.quotePath=false', 'ls-files', '--stage', '-z')).Bytes
    foreach ($entry in (Split-NullSeparatedUtf8 $stageBytes)) {
        if (-not $entry) { continue }
        $tabIdx = $entry.IndexOf("`t")
        if ($tabIdx -gt 0 -and $entry.StartsWith('100755 ')) { [void]$execSet.Add($entry.Substring($tabIdx + 1)) }
    }

    $dirtyMap = [ordered]@{}
    $deletedSet = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $activeSet = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $statusBytes = (Invoke-GitRawBytes $WinRepo @('-c', 'core.quotePath=false', 'status', '--porcelain=v1', '-z', '-uall')).Bytes
    $tokens = Split-NullSeparatedUtf8 $statusBytes
    for ($i = 0; $i -lt $tokens.Count; $i++) {
        $tok = $tokens[$i]
        if (-not $tok -or $tok.Length -lt 4) { continue }
        $xy = $tok.Substring(0, 2)
        $path = $tok.Substring(3).Replace('\', '/')
        $origPath = $null
        if ($xy[0] -in @('R', 'C') -or $xy[1] -in @('R', 'C')) {
            if ($i + 1 -lt $tokens.Count) { $origPath = $tokens[++$i].Replace('\', '/') }
        }
        if ($origPath -and ($origPath -notmatch $IgnoreWorkingPattern)) {
            [void]$activeSet.Add($origPath)
            $origDisk = Join-Path $WinRepo ($origPath.Replace('/', '\'))
            if (-not (Test-Path -LiteralPath $origDisk -PathType Leaf)) { [void]$deletedSet.Add($origPath) }
        }
        if ($path -match $IgnoreWorkingPattern) { continue }
        [void]$activeSet.Add($path)
        $diskPath = Join-Path $WinRepo ($path.Replace('/', '\'))
        if (Test-Path -LiteralPath $diskPath -PathType Leaf) {
            $dirtyMap[$path] = Get-FileSha256Hex $diskPath
        } else {
            [void]$deletedSet.Add($path)
        }
    }

    $sharedMap = [ordered]@{}
    foreach ($rel in (Get-WinSharedIgnoredPaths $WithReference)) {
        $sharedMap[$rel] = Get-FileSha256Hex (Join-Path $WinRepo ($rel.Replace('/', '\')))
    }

    $branches = @($Utf8NoBom.GetString((Invoke-GitRawBytes $WinRepo @('for-each-ref', '--format=%(refname:short)', 'refs/heads')).Bytes) -split "`r?`n" | Where-Object { $_ })
    $tagCount = @($Utf8NoBom.GetString((Invoke-GitRawBytes $WinRepo @('tag')).Bytes) -split "`r?`n" | Where-Object { $_ }).Count
    $stashes = @($Utf8NoBom.GetString((Invoke-GitRawBytes $WinRepo @('stash', 'list', '--format=%H|%gs')).Bytes) -split "`r?`n" | Where-Object { $_ })

    $statePath = Join-Path $WinRepo '.git\wsl-sync-state.tsv'
    $baseline = if (Test-Path -LiteralPath $statePath -PathType Leaf) {
        Read-SyncStateTsv (Get-Content -Raw -LiteralPath $statePath -Encoding UTF8)
    } else { $null }

    return [pscustomobject]@{
        Head       = $headSha
        Branch     = $branch
        OriginUrl  = $originUrl
        ExecSet    = $execSet
        DirtyMap   = $dirtyMap
        DeletedSet = $deletedSet
        ActiveSet  = $activeSet
        SharedMap  = $sharedMap
        Branches   = $branches
        TagCount   = $tagCount
        Stashes    = $stashes
        Baseline   = $baseline
    }
}

function Get-WslSnapshot([bool]$WithReference) {
    $qRepo = ConvertTo-BashSingleQuoted $WslRepo
    $refFlag = if ($WithReference) { '1' } else { '0' }
    $script = @"
set -euo pipefail
repo=$qRepo
if [ ! -d "`$repo/.git" ]; then
    echo "ERR_NO_REPO"
    exit 0
fi
head=`$(git -C "`$repo" rev-parse HEAD)
branch=`$(git -C "`$repo" symbolic-ref --quiet --short HEAD 2>/dev/null || true)
origin=`$(git -C "`$repo" remote get-url origin 2>/dev/null || true)
branches=`$(git -C "`$repo" for-each-ref --format='%(refname:short)' refs/heads | paste -sd ',' -)
tag_count=`$(git -C "`$repo" tag | wc -l | tr -d ' ')
stash_count=`$(git -C "`$repo" stash list | wc -l | tr -d ' ')
echo "HEAD|`$head"
echo "BRANCH|`$branch"
echo "ORIGIN|`$origin"
echo "BRANCHES|`$branches"
echo "TAGS|`$tag_count"
echo "STASHES|`$stash_count"
if [ -f "`$repo/.git/wsl-sync-state.tsv" ]; then
    echo "STATE_B64|`$(base64 -w0 "`$repo/.git/wsl-sync-state.tsv")"
fi
ignore_re='^(local\.properties|hs_err_pid.*\.log|replay_pid.*\.log|[^/]+\.init\.gradle|build-verify-.*|\.gradle-verify-.*|artifacts/.*)$'
while IFS= read -r -d '' entry; do
    [ -z "`$entry" ] && continue
    xy=`${entry:0:2}
    p=`${entry:3}
    if [[ "`$xy" == R* || "`$xy" == C* || "`$xy" == ?R || "`$xy" == ?C ]]; then
        IFS= read -r -d '' orig || true
        if [ -n "`${orig:-}" ] && ! [[ "`$orig" =~ `$ignore_re ]]; then
            if [ ! -e "`$repo/`$orig" ]; then
                echo "DEL|`$orig"
            fi
        fi
    fi
    if [[ "`$p" =~ `$ignore_re ]]; then
        continue
    fi
    if [ -f "`$repo/`$p" ]; then
        h=`$(sha256sum "`$repo/`$p" | cut -d' ' -f1)
        echo "DIRTY|`$h|`$p"
    elif [ ! -e "`$repo/`$p" ]; then
        echo "DEL|`$p"
    fi
done < <(git -C "`$repo" -c core.quotePath=false status --porcelain=v1 -z -uall)

hash_if_file() {
    local rel="`$1"
    if [ -f "`$repo/`$rel" ]; then
        echo "SHARED|`$(sha256sum "`$repo/`$rel" | cut -d' ' -f1)|`$rel"
    fi
}
hash_if_file "AGENTS.md"
hash_if_file "sentry.properties"
if [ -d "`$repo/scripts" ]; then
    while IFS= read -r -d '' f; do
        echo "SHARED|`$(sha256sum "`$f" | cut -d' ' -f1)|`${f#"`$repo"/}"
    done < <(find "`$repo/scripts" -maxdepth 1 -type f \( -name '*vip*' -o -name '*license*' -o -name '*keygen*' \) -print0)
fi
if [ -d "`$repo/.workbuddy" ]; then
    while IFS= read -r -d '' f; do
        echo "SHARED|`$(sha256sum "`$f" | cut -d' ' -f1)|`${f#"`$repo"/}"
    done < <(find "`$repo/.workbuddy" -path "`$repo/.workbuddy/trash" -prune -o -type f -print0)
fi
if [ -d "`$repo/.workbuddy-ai" ]; then
    while IFS= read -r -d '' f; do
        echo "SHARED|`$(sha256sum "`$f" | cut -d' ' -f1)|`${f#"`$repo"/}"
    done < <(find "`$repo/.workbuddy-ai" -type f -print0)
fi
if [ -d "`$repo/native" ]; then
    while IFS= read -r -d '' f; do
        echo "SHARED|`$(sha256sum "`$f" | cut -d' ' -f1)|`${f#"`$repo"/}"
    done < <(find "`$repo/native" \( -name 'target' -o -name 'target-*' \) -prune -o -type f ! \( -name '*.dll' -o -name '*.so' -o -name '*.dylib' -o -name '*.exe' -o -name '*.pdb' -o -name '*.lib' -o -name '*.a' \) -print0)
fi
if [ "$refFlag" = "1" ] && [ -d "`$repo/reference" ]; then
    while IFS= read -r -d '' f; do
        echo "SHARED|`$(sha256sum "`$f" | cut -d' ' -f1)|`${f#"`$repo"/}"
    done < <(find "`$repo/reference" \( -name 'build' -o -name '.gradle' -o -name 'target' -o -name 'node_modules' -o -name '.dart_tool' -o -name '.cxx' \) -prune -o -type f -print0)
fi
"@
    $res = Invoke-WslStream $script
    if ($res.ExitCode -ne 0) { throw "Failed to inspect WSL repo ($($res.ExitCode)): $($res.Stderr)" }

    $dirtyMap = [ordered]@{}
    $deletedSet = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $sharedMap = [ordered]@{}
    $head = ''; $branch = ''; $origin = ''; $branches = @(); $tagCount = 0; $stashCount = 0; $baseline = $null

    foreach ($line in ($res.Stdout -split "`r?`n")) {
        if (-not $line) { continue }
        if ($line -eq 'ERR_NO_REPO') { throw "WSL repo not found at $WslRepo" }
        $parts = $line.Split('|', 3)
        switch ($parts[0]) {
            'HEAD' { $head = $parts[1] }
            'BRANCH' { $branch = $parts[1] }
            'ORIGIN' { $origin = $parts[1] }
            'BRANCHES' { $branches = if ($parts[1]) { $parts[1].Split(',') } else { @() } }
            'TAGS' { $tagCount = [int]$parts[1] }
            'STASHES' { $stashCount = [int]$parts[1] }
            'STATE_B64' {
                $tsvText = $Utf8NoBom.GetString([Convert]::FromBase64String($parts[1]))
                $baseline = Read-SyncStateTsv $tsvText
            }
            'DIRTY' { $dirtyMap[$parts[2]] = $parts[1] }
            'DEL' { [void]$deletedSet.Add($parts[1]) }
            'SHARED' { $sharedMap[$parts[2]] = $parts[1] }
        }
    }
    return [pscustomobject]@{
        Head       = $head
        Branch     = $branch
        OriginUrl  = $origin
        DirtyMap   = $dirtyMap
        DeletedSet = $deletedSet
        SharedMap  = $sharedMap
        Branches   = $branches
        TagCount   = $tagCount
        StashCount = $stashCount
        Baseline   = $baseline
    }
}

function Compare-WorkingMaps($MapA, $DelA, $MapB, $DelB) {
    $diffFiles = [Collections.Generic.List[string]]::new()
    $allKeys = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($k in $MapA.Keys) { [void]$allKeys.Add($k) }
    foreach ($k in $MapB.Keys) { [void]$allKeys.Add($k) }
    foreach ($k in $DelA) { [void]$allKeys.Add($k) }
    foreach ($k in $DelB) { [void]$allKeys.Add($k) }
    foreach ($k in ($allKeys | Sort-Object)) {
        $va = if ($MapA.Contains($k)) { "F:$($MapA[$k])" } elseif ($DelA.Contains($k)) { 'D' } else { 'C' }
        $vb = if ($MapB.Contains($k)) { "F:$($MapB[$k])" } elseif ($DelB.Contains($k)) { 'D' } else { 'C' }
        if ($va -ne $vb) { $diffFiles.Add($k) }
    }
    return ,$diffFiles
}

function Get-DirtyChangesSinceBaseline($CurrentMap, $CurrentDel, $Baseline) {
    $changed = [Collections.Generic.List[string]]::new()
    if (-not $Baseline -or -not $Baseline.ContainsKey('dirty')) {
        foreach ($k in $CurrentMap.Keys) { $changed.Add($k) }
        foreach ($k in $CurrentDel) { $changed.Add($k) }
        return $changed
    }
    $baseDirty = $Baseline['dirty']
    $baseDel = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    if ($Baseline.ContainsKey('deleted') -and $Baseline['deleted']) {
        foreach ($d in $Baseline['deleted']) { [void]$baseDel.Add([string]$d) }
    }
    $allKeys = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($k in $CurrentMap.Keys) { [void]$allKeys.Add($k) }
    foreach ($k in $CurrentDel) { [void]$allKeys.Add($k) }
    if ($baseDirty) { foreach ($k in $baseDirty.Keys) { [void]$allKeys.Add([string]$k) } }
    foreach ($k in $baseDel) { [void]$allKeys.Add($k) }
    foreach ($k in ($allKeys | Sort-Object)) {
        $vc = if ($CurrentMap.Contains($k)) { "F:$($CurrentMap[$k])" } elseif ($CurrentDel.Contains($k)) { 'D' } else { 'C' }
        $vb = if ($baseDirty -and $baseDirty.ContainsKey($k)) { "F:$($baseDirty[$k])" } elseif ($baseDel.Contains($k)) { 'D' } else { 'C' }
        if ($vc -ne $vb) { $changed.Add($k) }
    }
    return ,$changed
}

function Get-SharedChangesSinceBaseline($CurrentShared, $Baseline, [bool]$WithReference) {
    $changed = [Collections.Generic.List[string]]::new()
    $baseShared = if ($Baseline -and $Baseline.ContainsKey('shared')) { $Baseline['shared'] } else { @{} }
    $allKeys = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($k in $CurrentShared.Keys) { [void]$allKeys.Add($k) }
    if ($baseShared) {
        foreach ($k in $baseShared.Keys) {
            $ks = [string]$k
            if (-not $WithReference -and $ks.StartsWith('reference/')) { continue }
            [void]$allKeys.Add($ks)
        }
    }
    foreach ($k in ($allKeys | Sort-Object)) {
        if (-not $WithReference -and $k.StartsWith('reference/')) { continue }
        $vc = if ($CurrentShared.Contains($k)) { $CurrentShared[$k] } else { '<ABSENT>' }
        $vb = if ($baseShared -and $baseShared.ContainsKey($k)) { [string]$baseShared[$k] } else { '<ABSENT>' }
        if ($vc -ne $vb) { $changed.Add($k) }
    }
    return ,$changed
}

function Test-WslCommitIsAncestorOfWin([string]$WslHead) {
    $res = Invoke-GitRawBytes $WinRepo @('merge-base', '--is-ancestor', $WslHead, 'HEAD') -AllowFail
    return ($res.ExitCode -eq 0)
}

function Read-SyncStateTsv([string]$Text) {
    $dirty = @{}
    $deleted = [Collections.Generic.List[string]]::new()
    $shared = @{}
    $head = ''; $branch = ''; $syncedAtUtc = ''
    foreach ($line in ($Text -split "`r?`n")) {
        if (-not $line) { continue }
        $cols = $line.Split("`t", 3)
        switch ($cols[0]) {
            'SYNCED_AT' { $syncedAtUtc = $cols[1] }
            'HEAD'      { $head = $cols[1] }
            'BRANCH'    { $branch = $cols[1] }
            'DIRTY'     { if ($cols.Length -ge 3) { $dirty[$cols[2]] = $cols[1] } }
            'DEL'       { if ($cols.Length -ge 2) { $deleted.Add($cols[1]) } }
            'SHARED'    { if ($cols.Length -ge 3) { $shared[$cols[2]] = $cols[1] } }
        }
    }
    return @{
        syncedAtUtc = $syncedAtUtc
        head        = $head
        branch      = $branch
        dirty       = $dirty
        deleted     = @($deleted)
        shared      = $shared
    }
}

function Save-SyncState($WinSnap, $WslSnap, [bool]$KeepPrevSharedWhenSkipped, [bool]$WithReference) {
    $shared = [ordered]@{}
    if ($KeepPrevSharedWhenSkipped -and $WinSnap.Baseline -and $WinSnap.Baseline.ContainsKey('shared')) {
        foreach ($k in $WinSnap.Baseline['shared'].Keys) { $shared[$k] = $WinSnap.Baseline['shared'][$k] }
    } else {
        if (-not $WithReference -and $WinSnap.Baseline -and $WinSnap.Baseline.ContainsKey('shared')) {
            foreach ($k in $WinSnap.Baseline['shared'].Keys) {
                $ks = [string]$k
                if ($ks.StartsWith('reference/')) { $shared[$ks] = $WinSnap.Baseline['shared'][$k] }
            }
        }
        foreach ($k in $WinSnap.SharedMap.Keys) { $shared[$k] = $WinSnap.SharedMap[$k] }
    }
    $lines = [Collections.Generic.List[string]]::new()
    $lines.Add("SYNCED_AT`t$([DateTime]::UtcNow.ToString('o'))")
    $lines.Add("HEAD`t$($WinSnap.Head)")
    $lines.Add("BRANCH`t$($WinSnap.Branch)")
    foreach ($k in ($WinSnap.DirtyMap.Keys | Sort-Object)) {
        $lines.Add("DIRTY`t$($WinSnap.DirtyMap[$k])`t$k")
    }
    foreach ($k in ($WinSnap.DeletedSet | Sort-Object)) {
        $lines.Add("DEL`t$k")
    }
    foreach ($k in ($shared.Keys | Sort-Object)) {
        $lines.Add("SHARED`t$($shared[$k])`t$k")
    }
    $tsv = ($lines -join "`n") + "`n"
    $tsvBytes = $Utf8NoBom.GetBytes($tsv)
    [IO.File]::WriteAllBytes((Join-Path $WinRepo '.git\wsl-sync-state.tsv'), $tsvBytes)
    $qRepo = ConvertTo-BashSingleQuoted $WslRepo
    $res = Invoke-WslStream "cat > $qRepo/.git/wsl-sync-state.tsv" $tsvBytes
    if ($res.ExitCode -ne 0) { throw "Failed to write WSL sync state: $($res.Stderr)" }
}

function Show-Status($WinSnap, $WslSnap) {
    Write-Host '=== Windows <-> WSL2 Sync Status ===' -ForegroundColor Cyan
    Write-Host ("Windows : {0}  HEAD={1}  branch={2}  dirty={3}  del={4}  branches={5}  tags={6}  stashes={7}" -f `
        $WinRepo, $WinSnap.Head.Substring(0, 8), ($WinSnap.Branch ? $WinSnap.Branch : '(detached)'), `
        $WinSnap.DirtyMap.Count, $WinSnap.DeletedSet.Count, $WinSnap.Branches.Count, $WinSnap.TagCount, $WinSnap.Stashes.Count)
    Write-Host ("WSL2    : {0}  HEAD={1}  branch={2}  dirty={3}  del={4}  branches={5}  tags={6}  stashes={7}" -f `
        $WslRepo, $WslSnap.Head.Substring(0, 8), ($WslSnap.Branch ? $WslSnap.Branch : '(detached)'), `
        $WslSnap.DirtyMap.Count, $WslSnap.DeletedSet.Count, $WslSnap.Branches.Count, $WslSnap.TagCount, $WslSnap.StashCount)
    Write-Host ("Remotes : Win origin=$($WinSnap.OriginUrl) | WSL origin=$($WslSnap.OriginUrl)")

    $workDiff = Compare-WorkingMaps $WinSnap.DirtyMap $WinSnap.DeletedSet $WslSnap.DirtyMap $WslSnap.DeletedSet
    $sharedDiff = [Collections.Generic.List[string]]::new()
    $allShared = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($k in $WinSnap.SharedMap.Keys) { [void]$allShared.Add($k) }
    foreach ($k in $WslSnap.SharedMap.Keys) { [void]$allShared.Add($k) }
    foreach ($k in ($allShared | Sort-Object)) {
        $wa = if ($WinSnap.SharedMap.Contains($k)) { $WinSnap.SharedMap[$k] } else { '' }
        $wb = if ($WslSnap.SharedMap.Contains($k)) { $WslSnap.SharedMap[$k] } else { '' }
        if ($wa -ne $wb) { $sharedDiff.Add($k) }
    }

    Write-Host ("HEAD match      : {0}" -f ($WinSnap.Head -eq $WslSnap.Head))
    Write-Host ("Working diffs   : {0}" -f $workDiff.Count)
    foreach ($d in ($workDiff | Select-Object -First 20)) { Write-Host "  ~ $d" -ForegroundColor Yellow }
    if ($workDiff.Count -gt 20) { Write-Host "  ... +$($workDiff.Count - 20) more" -ForegroundColor Yellow }
    Write-Host ("Shared ignored  : {0} differing files" -f $sharedDiff.Count)
    foreach ($d in ($sharedDiff | Select-Object -First 20)) { Write-Host "  * $d" -ForegroundColor DarkYellow }
    if ($sharedDiff.Count -gt 20) { Write-Host "  ... +$($sharedDiff.Count - 20) more" -ForegroundColor DarkYellow }

    $base = if ($WslSnap.Baseline) { $WslSnap.Baseline } else { $WinSnap.Baseline }
    if ($base) {
        $winChanged = Get-DirtyChangesSinceBaseline $WinSnap.DirtyMap $WinSnap.DeletedSet $base
        $wslChanged = Get-DirtyChangesSinceBaseline $WslSnap.DirtyMap $WslSnap.DeletedSet $base
        Write-Host ("Since baseline  : syncedAt=$($base['syncedAtUtc']) | winEdited=$($winChanged.Count) | wslEdited=$($wslChanged.Count)") -ForegroundColor Gray
    } else {
        Write-Host 'Since baseline  : no sync baseline yet (run migrate or push/pull).' -ForegroundColor Gray
    }
}

function Sync-WinToWsl {
    param([bool]$IsMigrate, $WinSnap, $WslSnap)

    $base = if ($WslSnap.Baseline) { $WslSnap.Baseline } else { $WinSnap.Baseline }
    if (-not $Force) {
        if ($WslSnap.Head -ne $WinSnap.Head) {
            if (-not (Test-WslCommitIsAncestorOfWin $WslSnap.Head)) {
                throw "ABORT: WSL2 HEAD ($($WslSnap.Head.Substring(0,8))) has commits not on Windows. Run 'pwsh -File scripts/wsl-sync.ps1 pull' first, or pass -Force."
            }
        }
        $wslIndependent = [Collections.Generic.List[string]]::new()
        if ($base) {
            foreach ($f in (Get-DirtyChangesSinceBaseline $WslSnap.DirtyMap $WslSnap.DeletedSet $base)) {
                $va = if ($WinSnap.DirtyMap.Contains($f)) { "F:$($WinSnap.DirtyMap[$f])" } elseif ($WinSnap.DeletedSet.Contains($f)) { 'D' } else { 'C' }
                $vb = if ($WslSnap.DirtyMap.Contains($f)) { "F:$($WslSnap.DirtyMap[$f])" } elseif ($WslSnap.DeletedSet.Contains($f)) { 'D' } else { 'C' }
                if ($va -ne $vb) { $wslIndependent.Add($f) }
            }
        } elseif (-not $IsMigrate) {
            foreach ($f in (Compare-WorkingMaps $WinSnap.DirtyMap $WinSnap.DeletedSet $WslSnap.DirtyMap $WslSnap.DeletedSet)) {
                if ($WslSnap.DirtyMap.Contains($f) -and -not $WinSnap.DirtyMap.Contains($f)) { $wslIndependent.Add($f) }
            }
        }
        if ($wslIndependent.Count -gt 0) {
            $list = ($wslIndependent | Select-Object -First 15) -join ', '
            throw "ABORT: WSL2 has uncommitted/untracked changes differing from Windows ($($wslIndependent.Count) files: $list). Run 'pull' first or pass -Force."
        }
        if (-not $SkipIgnored -and $base) {
            $withRef = ($IsMigrate -or $IncludeReference)
            $winSharedChanged = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
            foreach ($s in (Get-SharedChangesSinceBaseline $WinSnap.SharedMap $base $withRef)) { [void]$winSharedChanged.Add($s) }
            $wslSharedChanged = Get-SharedChangesSinceBaseline $WslSnap.SharedMap $base $withRef
            $sharedConflicts = @($wslSharedChanged | Where-Object { $winSharedChanged.Contains($_) -and ($WinSnap.SharedMap[$_] -ne $WslSnap.SharedMap[$_]) })
            if ($sharedConflicts.Count -gt 0) {
                throw "ABORT: Shared ignored files changed on BOTH Windows and WSL2: $($sharedConflicts -join ', '). Pass -Force to overwrite WSL2."
            }
            $wslOnlyShared = @($wslSharedChanged | Where-Object { -not $winSharedChanged.Contains($_) })
            if ($wslOnlyShared.Count -gt 0 -and -not $IsMigrate) {
                throw "ABORT: WSL2 modified shared ignored files ($($wslOnlyShared -join ', ')). Run 'pull' first or pass -Force."
            }
        }
    }

    if ($DryRun) {
        Write-Host "[dry-run] Would sync Windows -> WSL2 (migrate=$IsMigrate, HEAD=$($WinSnap.Head.Substring(0,8)), dirty=$($WinSnap.DirtyMap.Count), deleted=$($WinSnap.DeletedSet.Count))." -ForegroundColor Yellow
        return
    }

    $qWslRepo = ConvertTo-BashSingleQuoted $WslRepo

    if ($IsMigrate) {
        $winUserName = ($Utf8NoBom.GetString((Invoke-GitRawBytes $WinRepo @('config', 'user.name') -AllowFail).Bytes)).Trim()
        $winUserEmail = ($Utf8NoBom.GetString((Invoke-GitRawBytes $WinRepo @('config', 'user.email') -AllowFail).Bytes)).Trim()
        $qName = ConvertTo-BashSingleQuoted $winUserName
        $qEmail = ConvertTo-BashSingleQuoted $winUserEmail
        $qOrigin = ConvertTo-BashSingleQuoted $WinSnap.OriginUrl
        $qWinMount = ConvertTo-BashSingleQuoted ('/mnt/' + $WinRepo.Substring(0, 1).ToLowerInvariant() + $WinRepo.Substring(2).Replace('\', '/'))
        $cfgRes = Invoke-WslStream @"
set -euo pipefail
if [ -n $qName ] && [ -z "`$(git config --global user.name 2>/dev/null || true)" ]; then git config --global user.name $qName; fi
if [ -n $qEmail ] && [ -z "`$(git config --global user.email 2>/dev/null || true)" ]; then git config --global user.email $qEmail; fi
if [ -n $qOrigin ]; then git -C $qWslRepo remote set-url origin $qOrigin; fi
if git -C $qWslRepo remote get-url win >/dev/null 2>&1; then
    git -C $qWslRepo remote set-url win $qWinMount
else
    git -C $qWslRepo remote add win $qWinMount
fi
"@
        if ($cfgRes.ExitCode -ne 0) { throw "Failed configuring WSL git identity/remotes: $($cfgRes.Stderr)" }

        $winLocalProps = Join-Path $WinRepo 'local.properties'
        if (Test-Path -LiteralPath $winLocalProps -PathType Leaf) {
            $filteredLines = [Collections.Generic.List[string]]::new()
            $filteredLines.Add('# Generated from Windows local.properties for WSL2 (Windows sdk.dir omitted)')
            foreach ($line in (Get-Content -LiteralPath $winLocalProps -Encoding UTF8)) {
                if ($line -match '^\s*sdk\.dir\s*=') { continue }
                $filteredLines.Add($line)
            }
            $b64Props = [Convert]::ToBase64String($Utf8NoBom.GetBytes(($filteredLines -join "`n") + "`n"))
            [void](Invoke-WslStream "if [ ! -f $qWslRepo/local.properties ]; then printf '%s' '$b64Props' | base64 -d > $qWslRepo/local.properties; fi")
        }
    }

    if ($IsMigrate -or $SyncRefs -or ($WslSnap.Head -ne $WinSnap.Head)) {
        $tempRefs = [Collections.Generic.List[string]]::new()
        try {
            $bundleTargets = [Collections.Generic.List[string]]::new()
            if ($IsMigrate -or $SyncRefs) {
                $bundleTargets.Add('--branches')
                $bundleTargets.Add('--tags')
                $bundleTargets.Add('--remotes=origin')
                if ($IsMigrate -and $WinSnap.Stashes.Count -gt 0) {
                    for ($si = 0; $si -lt $WinSnap.Stashes.Count; $si++) {
                        $sha = $WinSnap.Stashes[$si].Split('|', 2)[0]
                        $tmpRef = "refs/wsl-sync-stash/$si"
                        [void](Invoke-GitRawBytes $WinRepo @('update-ref', $tmpRef, $sha))
                        $tempRefs.Add($tmpRef)
                        $bundleTargets.Add($tmpRef)
                    }
                }
                Write-Host '[sync] Streaming full git bundle (branches, tags, origin refs, stashes) -> WSL2...' -ForegroundColor Cyan
                $bundleBytes = (Invoke-GitRawBytes $WinRepo (@('bundle', 'create', '-') + $bundleTargets.ToArray())).Bytes
            } else {
                $mergeBaseRes = Invoke-GitRawBytes $WinRepo @('merge-base', $WslSnap.Head, 'HEAD') -AllowFail
                $mb = $Utf8NoBom.GetString($mergeBaseRes.Bytes).Trim()
                $bArgs = if ($mergeBaseRes.ExitCode -eq 0 -and $mb) { @('bundle', 'create', '-', "$mb..HEAD") } else { @('bundle', 'create', '-', 'HEAD') }
                Write-Host "[sync] Streaming incremental git bundle ($($WslSnap.Head.Substring(0,8)) -> $($WinSnap.Head.Substring(0,8))) -> WSL2..." -ForegroundColor Cyan
                $bundleBytes = (Invoke-GitRawBytes $WinRepo $bArgs).Bytes
            }

            $qBranch = ConvertTo-BashSingleQuoted $WinSnap.Branch
            $hasStashes = ($IsMigrate -and $WinSnap.Stashes.Count -gt 0)
            $stashFetchSpec = if ($hasStashes) { " 'refs/wsl-sync-stash/*:refs/wsl-sync-stash/*'" } else { '' }
            $stashRestoreLines = [Collections.Generic.List[string]]::new()
            if ($IsMigrate) {
                $stashRestoreLines.Add("git -C $qWslRepo update-ref -d refs/stash 2>/dev/null || true")
                $stashRestoreLines.Add("rm -f $qWslRepo/.git/logs/refs/stash")
                for ($si = $WinSnap.Stashes.Count - 1; $si -ge 0; $si--) {
                    $parts = $WinSnap.Stashes[$si].Split('|', 2)
                    $qMsg = ConvertTo-BashSingleQuoted $parts[1]
                    $stashRestoreLines.Add("git -C $qWslRepo stash store -m $qMsg $($parts[0])")
                }
                if ($hasStashes) {
                    $stashRestoreLines.Add("git -C $qWslRepo for-each-ref --format='%(refname)' refs/wsl-sync-stash | xargs -r -n1 git -C $qWslRepo update-ref -d")
                }
            }
            $stashRestoreBlock = $stashRestoreLines -join "`n"
            $checkoutBlock = if ($WinSnap.Branch) {
                "git -C $qWslRepo checkout -q -B $qBranch $($WinSnap.Head)"
            } else {
                "git -C $qWslRepo checkout -q --detach $($WinSnap.Head)"
            }
            $fetchRefsCmd = if ($IsMigrate -or $SyncRefs) {
                "git -C $qWslRepo checkout -q --detach HEAD && git -C $qWslRepo fetch --force --no-tags `"`$bfile`" 'refs/heads/*:refs/heads/*' 'refs/tags/*:refs/tags/*' 'refs/remotes/origin/*:refs/remotes/origin/*'$stashFetchSpec >/dev/null"
            } else {
                "git -C $qWslRepo bundle unbundle `"`$bfile`" >/dev/null"
            }

            $gitApplyRes = Invoke-WslStream @"
set -euo pipefail
bfile=`$(mktemp /tmp/cpp-bundle-XXXXXX.bundle)
trap 'rm -f "`$bfile"' EXIT
cat > "`$bfile"
$fetchRefsCmd
git -C $qWslRepo reset -q --hard
$checkoutBlock
$stashRestoreBlock
"@ $bundleBytes
            if ($gitApplyRes.ExitCode -ne 0) { throw "Failed applying git bundle in WSL2: $($gitApplyRes.Stderr)" }
        } finally {
            foreach ($tr in $tempRefs) {
                [void](Invoke-GitRawBytes $WinRepo @('update-ref', '-d', $tr) -AllowFail)
            }
        }
    } elseif ($WinSnap.Branch -and ($WslSnap.Branch -ne $WinSnap.Branch)) {
        $qBranch = ConvertTo-BashSingleQuoted $WinSnap.Branch
        $brRes = Invoke-WslStream "git -C $qWslRepo checkout -q -B $qBranch $($WinSnap.Head)"
        if ($brRes.ExitCode -ne 0) { throw "Failed switching WSL branch: $($brRes.Stderr)" }
    }

    # Build PAX tar of working tree dirty/untracked + shared ignored files
    $tarMs = [System.IO.MemoryStream]::new()
    $nowUnix = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
    $activeJoined = if ($WinSnap.ActiveSet.Count -gt 0) { ($WinSnap.ActiveSet -join "`0") + "`0" } else { '' }
    $deletedJoined = if ($WinSnap.DeletedSet.Count -gt 0) { ($WinSnap.DeletedSet -join "`0") + "`0" } else { '' }
    Add-TarEntry -Stream $tarMs -EntryPath '.wsl-sync-meta/active.nul' -Content ($Utf8NoBom.GetBytes($activeJoined)) -MtimeUnix $nowUnix
    Add-TarEntry -Stream $tarMs -EntryPath '.wsl-sync-meta/deleted.nul' -Content ($Utf8NoBom.GetBytes($deletedJoined)) -MtimeUnix $nowUnix

    $didResetWsl = $IsMigrate -or $SyncRefs -or ($WslSnap.Head -ne $WinSnap.Head)
    $pushedWork = 0
    foreach ($relPath in $WinSnap.DirtyMap.Keys) {
        if (-not $didResetWsl -and $WslSnap.DirtyMap.Contains($relPath) -and ($WslSnap.DirtyMap[$relPath] -eq $WinSnap.DirtyMap[$relPath])) {
            continue
        }
        $diskPath = Join-Path $WinRepo ($relPath.Replace('/', '\'))
        $bytes = [IO.File]::ReadAllBytes($diskPath)
        $isShell = ($relPath -eq 'gradlew') -or ($relPath -match '\.sh$')
        if ($isShell -and $bytes.Length -gt 0) {
            $bytes = $Utf8NoBom.GetBytes($Utf8NoBom.GetString($bytes).Replace("`r`n", "`n"))
        }
        $mode = if ($isShell -or $WinSnap.ExecSet.Contains($relPath)) { 493 } else { 420 }
        $mtime = [DateTimeOffset]::new([IO.File]::GetLastWriteTimeUtc($diskPath)).ToUnixTimeSeconds()
        Add-TarEntry -Stream $tarMs -EntryPath $relPath -Content $bytes -Mode $mode -MtimeUnix $mtime
        $pushedWork++
    }

    $pushedShared = 0
    $deletedShared = [Collections.Generic.List[string]]::new()
    if (-not $SkipIgnored) {
        foreach ($relPath in $WinSnap.SharedMap.Keys) {
            if ($WslSnap.SharedMap.Contains($relPath) -and ($WslSnap.SharedMap[$relPath] -eq $WinSnap.SharedMap[$relPath])) {
                continue
            }
            $diskPath = Join-Path $WinRepo ($relPath.Replace('/', '\'))
            $bytes = [IO.File]::ReadAllBytes($diskPath)
            $isShell = ($relPath -match '\.sh$')
            if ($isShell -and $bytes.Length -gt 0) {
                $bytes = $Utf8NoBom.GetBytes($Utf8NoBom.GetString($bytes).Replace("`r`n", "`n"))
            }
            $mode = if ($isShell) { 493 } else { 420 }
            $mtime = [DateTimeOffset]::new([IO.File]::GetLastWriteTimeUtc($diskPath)).ToUnixTimeSeconds()
            Add-TarEntry -Stream $tarMs -EntryPath $relPath -Content $bytes -Mode $mode -MtimeUnix $mtime
            $pushedShared++
        }
        if ($base -and $base.ContainsKey('shared')) {
            foreach ($k in $base['shared'].Keys) {
                $rel = [string]$k
                if (-not $IncludeReference -and -not $IsMigrate -and $rel.StartsWith('reference/')) { continue }
                if (-not $WinSnap.SharedMap.Contains($rel) -and $WslSnap.SharedMap.Contains($rel)) {
                    $deletedShared.Add($rel)
                }
            }
        }
    }
    $delSharedJoined = if ($deletedShared.Count -gt 0) { ($deletedShared -join "`0") + "`0" } else { '' }
    Add-TarEntry -Stream $tarMs -EntryPath '.wsl-sync-meta/deleted-shared.nul' -Content ($Utf8NoBom.GetBytes($delSharedJoined)) -MtimeUnix $nowUnix
    $tarMs.Write([byte[]]::new(1024), 0, 1024)

    $applyRes = Invoke-WslStream @"
set -euo pipefail
repo=$qWslRepo
stage=`$(mktemp -d /tmp/cpp-sync-XXXXXX)
trap 'rm -rf "`$stage"' EXIT
tar -xf - -C "`$stage"

declare -A active_map=()
if [ -s "`$stage/.wsl-sync-meta/active.nul" ]; then
    while IFS= read -r -d '' p; do [ -n "`$p" ] && active_map["`$p"]=1; done < "`$stage/.wsl-sync-meta/active.nul"
fi

reverted=0
stale=0
while IFS= read -r -d '' entry; do
    [ -z "`$entry" ] && continue
    xy=`${entry:0:2}
    p=`${entry:3}
    if [[ "`$xy" == R* || "`$xy" == C* || "`$xy" == ?R || "`$xy" == ?C ]]; then
        IFS= read -r -d '' orig || true
        if [ -n "`${orig:-}" ] && [ -z "`${active_map["`$orig"]+x}" ]; then
            git -C "`$repo" checkout -q -- "`$orig" 2>/dev/null || true
            reverted=`$((reverted + 1))
        fi
    fi
    if [ -z "`${active_map["`$p"]+x}" ]; then
        if [ "`$xy" = "??" ]; then
            rm -f -- "`$repo/`$p"
            stale=`$((stale + 1))
        else
            git -C "`$repo" checkout -q -- "`$p"
            reverted=`$((reverted + 1))
        fi
    fi
done < <(git -C "`$repo" -c core.quotePath=false status --porcelain=v1 -z -uall)

deleted=0
for nul_file in "`$stage/.wsl-sync-meta/deleted.nul" "`$stage/.wsl-sync-meta/deleted-shared.nul"; do
    if [ -s "`$nul_file" ]; then
        while IFS= read -r -d '' p; do
            [ -z "`$p" ] && continue
            if [ -e "`$repo/`$p" ] || [ -L "`$repo/`$p" ]; then
                rm -f -- "`$repo/`$p"
                deleted=`$((deleted + 1))
            fi
        done < "`$nul_file"
    fi
done

updated=0
while IFS= read -r -d '' src; do
    rel=`${src#"`$stage"/}
    case "`$rel" in .wsl-sync-meta/*) continue ;; esac
    mode=644
    [ -x "`$src" ] && mode=755
    install -p -D -m "`$mode" "`$src" "`$repo/`$rel"
    updated=`$((updated + 1))
done < <(find "`$stage" -type f -print0)

echo "WIN_TO_WSL_OK updated=`$updated reverted=`$reverted stale=`$stale deleted=`$deleted"
"@ ($tarMs.ToArray())
    if ($applyRes.ExitCode -ne 0) { throw "Failed applying tar to WSL2: $($applyRes.Stderr)" }

    $refreshedWin = Get-WinSnapshot ($IsMigrate -or $IncludeReference)
    Save-SyncState $refreshedWin $WslSnap ($SkipIgnored) ($IsMigrate -or $IncludeReference)
    Write-Host "[sync] $($applyRes.Stdout.Trim()) (workFiles=$pushedWork, sharedFiles=$pushedShared)" -ForegroundColor Green
}

function Sync-WslToWin {
    param($WinSnap, $WslSnap)

    $qWslRepo = ConvertTo-BashSingleQuoted $WslRepo
    $base = if ($WinSnap.Baseline) { $WinSnap.Baseline } else { $WslSnap.Baseline }

    # Fetch WSL commits into Windows temp ref first (non-destructive) so we can run exact ancestry checks
    $fetchedWslCommits = $false
    if ($WslSnap.Head -ne $WinSnap.Head) {
        $bundleArgs = if ($SyncRefs) { '--branches --tags' } else { 'HEAD' }
        $bundleRes = Invoke-WslStream "set -euo pipefail; git -C $qWslRepo bundle create - $bundleArgs" -BinaryStdout
        if ($bundleRes.ExitCode -ne 0) { throw "Failed creating bundle from WSL2: $($bundleRes.Stderr)" }
        $tmpBundle = Join-Path $env:TEMP ("cpp-pull-wsl-$([Guid]::NewGuid().ToString('N').Substring(0, 8)).bundle")
        try {
            [IO.File]::WriteAllBytes($tmpBundle, $bundleRes.StdoutBytes)
            $fetchRes = Invoke-GitRawBytes $WinRepo @('fetch', '--no-tags', $tmpBundle, "$($WslSnap.Head):refs/wsl-sync-tmp/head") -AllowFail
            if ($fetchRes.ExitCode -ne 0) {
                # fallback: bundle HEAD ref
                [void](Invoke-GitRawBytes $WinRepo @('fetch', '--no-tags', $tmpBundle, 'HEAD:refs/wsl-sync-tmp/head'))
            }
            $fetchedWslCommits = $true
        } finally {
            Remove-Item -LiteralPath $tmpBundle -Force -ErrorAction SilentlyContinue
        }
    }

    try {
        if (-not $Force) {
            if ($WslSnap.Head -ne $WinSnap.Head) {
                $anc = Invoke-GitRawBytes $WinRepo @('merge-base', '--is-ancestor', $WinSnap.Head, $WslSnap.Head) -AllowFail
                if ($anc.ExitCode -ne 0) {
                    throw "ABORT: Windows HEAD ($($WinSnap.Head.Substring(0,8))) has commits not in WSL2. Run 'push' first or pass -Force."
                }
            }
            $winIndependent = [Collections.Generic.List[string]]::new()
            if ($base) {
                foreach ($f in (Get-DirtyChangesSinceBaseline $WinSnap.DirtyMap $WinSnap.DeletedSet $base)) {
                    $va = if ($WinSnap.DirtyMap.Contains($f)) { "F:$($WinSnap.DirtyMap[$f])" } elseif ($WinSnap.DeletedSet.Contains($f)) { 'D' } else { 'C' }
                    $vb = if ($WslSnap.DirtyMap.Contains($f)) { "F:$($WslSnap.DirtyMap[$f])" } elseif ($WslSnap.DeletedSet.Contains($f)) { 'D' } else { 'C' }
                    if ($va -ne $vb) { $winIndependent.Add($f) }
                }
            } else {
                foreach ($f in (Compare-WorkingMaps $WinSnap.DirtyMap $WinSnap.DeletedSet $WslSnap.DirtyMap $WslSnap.DeletedSet)) {
                    if ($WinSnap.DirtyMap.Contains($f) -and -not $WslSnap.DirtyMap.Contains($f)) { $winIndependent.Add($f) }
                }
            }
            if ($winIndependent.Count -gt 0) {
                $list = ($winIndependent | Select-Object -First 15) -join ', '
                throw "ABORT: Windows has uncommitted/untracked changes differing from WSL2 ($($winIndependent.Count) files: $list). Run 'push' first or pass -Force."
            }
            if (-not $SkipIgnored -and $base) {
                $wslSharedChanged = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
                foreach ($s in (Get-SharedChangesSinceBaseline $WslSnap.SharedMap $base $IncludeReference)) { [void]$wslSharedChanged.Add($s) }
                $winSharedChanged = Get-SharedChangesSinceBaseline $WinSnap.SharedMap $base $IncludeReference
                $sharedConflicts = @($winSharedChanged | Where-Object { $wslSharedChanged.Contains($_) -and ($WinSnap.SharedMap[$_] -ne $WslSnap.SharedMap[$_]) })
                if ($sharedConflicts.Count -gt 0) {
                    throw "ABORT: Shared ignored files changed on BOTH sides: $($sharedConflicts -join ', '). Pass -Force to overwrite Windows."
                }
                $winOnlyShared = @($winSharedChanged | Where-Object { -not $wslSharedChanged.Contains($_) })
                if ($winOnlyShared.Count -gt 0) {
                    throw "ABORT: Windows modified shared ignored files ($($winOnlyShared -join ', ')). Run 'push' first or pass -Force."
                }
            }
        }

        if ($DryRun) {
            Write-Host "[dry-run] Would pull WSL2 -> Windows (HEAD=$($WslSnap.Head.Substring(0,8)), dirty=$($WslSnap.DirtyMap.Count), deleted=$($WslSnap.DeletedSet.Count))." -ForegroundColor Yellow
            return
        }

        if ($WslSnap.Head -ne $WinSnap.Head) {
            [void](Invoke-GitRawBytes $WinRepo @('reset', '-q', '--hard'))
            if ($WslSnap.Branch) {
                [void](Invoke-GitRawBytes $WinRepo @('checkout', '-q', '-B', $WslSnap.Branch, $WslSnap.Head))
            } else {
                [void](Invoke-GitRawBytes $WinRepo @('checkout', '-q', '--detach', $WslSnap.Head))
            }
        } elseif ($WslSnap.Branch -and ($WinSnap.Branch -ne $WslSnap.Branch)) {
            [void](Invoke-GitRawBytes $WinRepo @('checkout', '-q', '-B', $WslSnap.Branch, $WslSnap.Head))
        }

        # Revert/remove Windows dirty/untracked files that are no longer dirty in WSL
        $wslActive = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        foreach ($k in $WslSnap.DirtyMap.Keys) { [void]$wslActive.Add($k) }
        foreach ($k in $WslSnap.DeletedSet) { [void]$wslActive.Add($k) }

        $reverted = 0; $stale = 0; $deleted = 0
        $statusBytes = (Invoke-GitRawBytes $WinRepo @('-c', 'core.quotePath=false', 'status', '--porcelain=v1', '-z', '-uall')).Bytes
        $tokens = Split-NullSeparatedUtf8 $statusBytes
        for ($i = 0; $i -lt $tokens.Count; $i++) {
            $tok = $tokens[$i]
            if (-not $tok -or $tok.Length -lt 4) { continue }
            $xy = $tok.Substring(0, 2)
            $p = $tok.Substring(3).Replace('\', '/')
            if ($xy[0] -in @('R', 'C') -or $xy[1] -in @('R', 'C')) {
                if ($i + 1 -lt $tokens.Count) {
                    $orig = $tokens[++$i].Replace('\', '/')
                    if (($orig -notmatch $IgnoreWorkingPattern) -and -not $wslActive.Contains($orig)) {
                        [void](Invoke-GitRawBytes $WinRepo @('checkout', '-q', '--', $orig) -AllowFail)
                        $reverted++
                    }
                }
            }
            if ($p -match $IgnoreWorkingPattern) { continue }
            if (-not $wslActive.Contains($p)) {
                if ($xy -eq '??') {
                    $dp = Join-Path $WinRepo ($p.Replace('/', '\'))
                    if (Test-Path -LiteralPath $dp -PathType Leaf) { Remove-Item -LiteralPath $dp -Force; $stale++ }
                } else {
                    [void](Invoke-GitRawBytes $WinRepo @('checkout', '-q', '--', $p) -AllowFail)
                    $reverted++
                }
            }
        }
        foreach ($d in $WslSnap.DeletedSet) {
            $dp = Join-Path $WinRepo ($d.Replace('/', '\'))
            if (Test-Path -LiteralPath $dp -PathType Leaf) { Remove-Item -LiteralPath $dp -Force; $deleted++ }
        }

        $didResetWin = ($WslSnap.Head -ne $WinSnap.Head)
        $pullPaths = [Collections.Generic.List[string]]::new()
        foreach ($k in $WslSnap.DirtyMap.Keys) {
            if ($didResetWin -or -not ($WinSnap.DirtyMap.Contains($k) -and $WinSnap.DirtyMap[$k] -eq $WslSnap.DirtyMap[$k])) {
                $pullPaths.Add($k)
            }
        }
        if (-not $SkipIgnored) {
            foreach ($k in $WslSnap.SharedMap.Keys) {
                if (-not ($WinSnap.SharedMap.Contains($k) -and $WinSnap.SharedMap[$k] -eq $WslSnap.SharedMap[$k])) {
                    $pullPaths.Add($k)
                }
            }
            if ($base -and $base.ContainsKey('shared')) {
                foreach ($k in $base['shared'].Keys) {
                    $rel = [string]$k
                    if (-not $IncludeReference -and $rel.StartsWith('reference/')) { continue }
                    if (-not $WslSnap.SharedMap.Contains($rel) -and $WinSnap.SharedMap.Contains($rel)) {
                        $dp = Join-Path $WinRepo ($rel.Replace('/', '\'))
                        if (Test-Path -LiteralPath $dp -PathType Leaf) { Remove-Item -LiteralPath $dp -Force; $deleted++ }
                    }
                }
            }
        }

        $updated = 0
        if ($pullPaths.Count -gt 0) {
            $nullList = $Utf8NoBom.GetBytes(($pullPaths -join "`0") + "`0")
            $tarRes = Invoke-WslStream "set -euo pipefail; cd $qWslRepo && tar -cf - --null -T -" $nullList -BinaryStdout
            if ($tarRes.ExitCode -ne 0) { throw "Failed pulling files from WSL2: $($tarRes.Stderr)" }
            $stageDir = Join-Path $env:TEMP ("cpp-wsl-pull-files-$([Guid]::NewGuid().ToString('N').Substring(0, 8))")
            $stageTar = $stageDir + '.tar'
            [IO.Directory]::CreateDirectory($stageDir) | Out-Null
            try {
                [IO.File]::WriteAllBytes($stageTar, $tarRes.StdoutBytes)
                & tar.exe --force-local -xf $stageTar -C $stageDir 2>$null
                if ($LASTEXITCODE -ne 0) { & tar.exe -xf $stageTar -C $stageDir }
                if ($LASTEXITCODE -ne 0) { throw "Failed extracting pulled files tar ($LASTEXITCODE)." }
                foreach ($rel in $pullPaths) {
                    $src = Join-Path $stageDir ($rel.Replace('/', '\'))
                    $dst = Join-Path $WinRepo ($rel.Replace('/', '\'))
                    if (Test-Path -LiteralPath $src -PathType Leaf) {
                        [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($dst)) | Out-Null
                        $bytes = [IO.File]::ReadAllBytes($src)
                        if ($rel -match '\.(bat|cmd)$' -and $bytes.Length -gt 0) {
                            $txt = $Utf8NoBom.GetString($bytes).Replace("`r`n", "`n").Replace("`n", "`r`n")
                            $bytes = $Utf8NoBom.GetBytes($txt)
                        }
                        [IO.File]::WriteAllBytes($dst, $bytes)
                        [IO.File]::SetLastWriteTimeUtc($dst, [IO.File]::GetLastWriteTimeUtc($src))
                        $updated++
                    }
                }
            } finally {
                Remove-Item -LiteralPath $stageTar -Force -ErrorAction SilentlyContinue
                Remove-Item -LiteralPath $stageDir -Recurse -Force -ErrorAction SilentlyContinue
            }
        }

        $refreshedWin = Get-WinSnapshot $IncludeReference
        Save-SyncState $refreshedWin $WslSnap ($SkipIgnored) $IncludeReference
        Write-Host "[sync] WSL_TO_WIN_OK updated=$updated reverted=$reverted stale=$stale deleted=$deleted" -ForegroundColor Green
    } finally {
        if ($fetchedWslCommits) {
            [void](Invoke-GitRawBytes $WinRepo @('update-ref', '-d', 'refs/wsl-sync-tmp/head') -AllowFail)
        }
    }
}

$needRef = ($Action -eq 'migrate') -or $IncludeReference
$winSnap = Get-WinSnapshot $needRef
$wslSnap = Get-WslSnapshot $needRef

switch ($Action) {
    'status' {
        Show-Status $winSnap $wslSnap
    }
    'migrate' {
        Sync-WinToWsl -IsMigrate $true -WinSnap $winSnap -WslSnap $wslSnap
    }
    'push' {
        Sync-WinToWsl -IsMigrate $false -WinSnap $winSnap -WslSnap $wslSnap
    }
    'pull' {
        Sync-WslToWin -WinSnap $winSnap -WslSnap $wslSnap
    }
    'auto' {
        $base = if ($WslSnap.Baseline) { $WslSnap.Baseline } else { $WinSnap.Baseline }
        if (-not $base) {
            throw "No sync baseline found for 'auto'. Run 'migrate', 'push', or 'pull' once first."
        }
        $winDirtyChanged = (Get-DirtyChangesSinceBaseline $winSnap.DirtyMap $winSnap.DeletedSet $base).Count -gt 0
        $wslDirtyChanged = (Get-DirtyChangesSinceBaseline $wslSnap.DirtyMap $wslSnap.DeletedSet $base).Count -gt 0
        $winSharedChanged = if ($SkipIgnored) { $false } else { (Get-SharedChangesSinceBaseline $winSnap.SharedMap $base $IncludeReference).Count -gt 0 }
        $wslSharedChanged = if ($SkipIgnored) { $false } else { (Get-SharedChangesSinceBaseline $wslSnap.SharedMap $base $IncludeReference).Count -gt 0 }
        $baseHead = [string]$base['head']
        $winMoved = $winSnap.Head -ne $baseHead
        $wslMoved = $wslSnap.Head -ne $baseHead

        $winChanged = $winMoved -or $winDirtyChanged -or $winSharedChanged
        $wslChanged = $wslMoved -or $wslDirtyChanged -or $wslSharedChanged

        if (-not $winChanged -and -not $wslChanged) {
            if (($winSnap.Head -eq $wslSnap.Head) -and ((Compare-WorkingMaps $winSnap.DirtyMap $winSnap.DeletedSet $wslSnap.DirtyMap $wslSnap.DeletedSet).Count -eq 0)) {
                Write-Host '[sync] Already in sync (0 changes on either side).' -ForegroundColor Green
            } else {
                Show-Status $winSnap $wslSnap
                throw "State differs from baseline expectation; specify 'push' or 'pull' explicitly."
            }
        } elseif ($winChanged -and -not $wslChanged) {
            Write-Host '[auto] Windows has new changes -> pushing to WSL2...' -ForegroundColor Cyan
            Sync-WinToWsl -IsMigrate $false -WinSnap $winSnap -WslSnap $wslSnap
        } elseif ($wslChanged -and -not $winChanged) {
            Write-Host '[auto] WSL2 has new changes -> pulling to Windows...' -ForegroundColor Cyan
            Sync-WslToWin -WinSnap $winSnap -WslSnap $wslSnap
        } else {
            Show-Status $winSnap $wslSnap
            throw "CONFLICT: Both Windows and WSL2 changed since last sync! Review status above and run 'push -Force' or 'pull -Force'."
        }
    }
}
