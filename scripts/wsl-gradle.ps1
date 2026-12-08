#Requires -Version 7.0
$ErrorActionPreference = 'Stop'

# Parse wrapper flags manually so arbitrary Gradle flags (-P..., -x, -D..., --rerun, etc.) pass through untouched.
$SyncOnly = $false
$SkipSync = $false
$ForceSync = $false
$StopDaemon = $false
$CleanOldReports = $false
$UseJemalloc = $true
$PullDesktopArtifacts = $false
$NoPullArtifacts = $false
$Distro = 'cachyos'
$WslRepo = '/home/vos/workspace/CPPlayer-KMP'
$TimeoutSeconds = 1800
$GradleArgsList = [Collections.Generic.List[string]]::new()

for ($idx = 0; $idx -lt $args.Count; $idx++) {
    $a = [string]$args[$idx]
    switch ($a) {
        '--' {
            for ($j = $idx + 1; $j -lt $args.Count; $j++) {
                $GradleArgsList.Add([string]$args[$j])
            }
            $idx = $args.Count
        }
        '-SyncOnly' { $SyncOnly = $true }
        '-SkipSync' { $SkipSync = $true }
        '-NoSync' { $SkipSync = $true }
        '-ForceSync' { $ForceSync = $true }
        '-StopDaemon' { $StopDaemon = $true }
        '-CleanOldReports' { $CleanOldReports = $true }
        '-Jemalloc' { $UseJemalloc = $true }
        '-Glibc' { $UseJemalloc = $false }
        '-PullDesktopArtifacts' { $PullDesktopArtifacts = $true }
        '-NoPullArtifacts' { $NoPullArtifacts = $true }
        '-SkipPull' { $NoPullArtifacts = $true }
        '-Distro' {
            if ($idx + 1 -ge $args.Count) { throw '-Distro requires a value.' }
            $Distro = [string]$args[++$idx]
        }
        '-WslRepo' {
            if ($idx + 1 -ge $args.Count) { throw '-WslRepo requires a value.' }
            $WslRepo = [string]$args[++$idx]
        }
        '-TimeoutSeconds' {
            if ($idx + 1 -ge $args.Count) { throw '-TimeoutSeconds requires a value.' }
            $TimeoutSeconds = [int]$args[++$idx]
        }
        default { $GradleArgsList.Add($a) }
    }
}
$GradleArgs = $GradleArgsList.ToArray()

$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$tag = 'wsl-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [Guid]::NewGuid().ToString('N').Substring(0, 6)
$reportDir = Join-Path $root "artifacts\wsl-gradle\$tag"

function Invoke-GitRawBytes {
    param([string[]]$GitArgs)
    $psi = [System.Diagnostics.ProcessStartInfo]::new()
    $psi.FileName = 'git'
    $psi.WorkingDirectory = $root
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    foreach ($a in $GitArgs) { $psi.ArgumentList.Add($a) }

    $proc = [System.Diagnostics.Process]::Start($psi)
    $ms = [System.IO.MemoryStream]::new()
    $proc.StandardOutput.BaseStream.CopyTo($ms)
    $err = $proc.StandardError.ReadToEnd()
    $proc.WaitForExit()
    if ($proc.ExitCode -ne 0) {
        throw "git $($GitArgs -join ' ') failed ($($proc.ExitCode)): $err"
    }
    return $ms.ToArray()
}

function Split-NullSeparatedUtf8 {
    param([byte[]]$Bytes)
    $items = [Collections.Generic.List[string]]::new()
    $utf8 = [System.Text.UTF8Encoding]::new($false)
    $start = 0
    for ($i = 0; $i -lt $Bytes.Length; $i++) {
        if ($Bytes[$i] -eq 0) {
            $items.Add($utf8.GetString($Bytes, $start, $i - $start))
            $start = $i + 1
        }
    }
    if ($start -lt $Bytes.Length) {
        $items.Add($utf8.GetString($Bytes, $start, $Bytes.Length - $start))
    }
    return $items
}

function ConvertTo-BashSingleQuoted {
    param([string]$Value)
    return "'" + $Value.Replace("'", "'""'""'") + "'"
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
    $copyLen = [Math]::Min(100, $nameBytes.Length)
    [Array]::Copy($nameBytes, 0, $header, 0, $copyLen)

    $modeStr = ([Convert]::ToString($Mode, 8).PadLeft(7, '0')) + "`0"
    [Array]::Copy($ascii.GetBytes($modeStr), 0, $header, 100, 8)
    [Array]::Copy($ascii.GetBytes("0000000`0"), 0, $header, 108, 8)
    [Array]::Copy($ascii.GetBytes("0000000`0"), 0, $header, 116, 8)

    $sizeStr = ([Convert]::ToString($Size, 8).PadLeft(11, '0')) + "`0"
    [Array]::Copy($ascii.GetBytes($sizeStr), 0, $header, 124, 12)
    $mtimeStr = ([Convert]::ToString($MtimeUnix, 8).PadLeft(11, '0')) + "`0"
    [Array]::Copy($ascii.GetBytes($mtimeStr), 0, $header, 136, 12)
    [Array]::Copy($ascii.GetBytes('        '), 0, $header, 148, 8)
    $header[156] = $TypeFlag
    [Array]::Copy($ascii.GetBytes("ustar`0"), 0, $header, 257, 6)
    [Array]::Copy($ascii.GetBytes('00'), 0, $header, 263, 2)

    [int]$sum = 0
    for ($i = 0; $i -lt 512; $i++) { $sum += $header[$i] }
    $chkStr = ([Convert]::ToString($sum, 8).PadLeft(6, '0')) + "`0 "
    [Array]::Copy($ascii.GetBytes($chkStr), 0, $header, 148, 8)

    $Stream.Write($header, 0, 512)
}

function Add-TarEntry {
    param(
        [System.IO.Stream]$Stream,
        [string]$EntryPath,
        [byte[]]$Content,
        [int]$Mode = 0x1A4, # 0644
        [long]$MtimeUnix = 0
    )
    $utf8 = [System.Text.UTF8Encoding]::new($false)
    $pathBytes = $utf8.GetBytes($EntryPath)
    $needsPax = $false
    foreach ($b in $pathBytes) {
        if ($b -gt 127) { $needsPax = $true; break }
    }
    if ($pathBytes.Length -gt 99) { $needsPax = $true }

    if ($needsPax) {
        $body = "path=$EntryPath`n"
        $bodyLen = $utf8.GetByteCount($body)
        $total = 0
        for ($d = 1; $d -le 12; $d++) {
            $candidate = $bodyLen + 1 + $d
            if ($candidate.ToString().Length -eq $d) {
                $total = $candidate
                break
            }
        }
        $paxBytes = $utf8.GetBytes("$total $body")
        Write-TarHeader -Stream $Stream -Name 'PaxHeader/entry' -Mode 0x1A4 -Size $paxBytes.Length -TypeFlag ([byte][char]'x') -MtimeUnix $MtimeUnix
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

function Invoke-WslWithStream {
    param(
        [string]$BashScript,
        [byte[]]$StdinBytes = $null
    )
    $psi = [System.Diagnostics.ProcessStartInfo]::new()
    $psi.FileName = 'wsl.exe'
    $psi.UseShellExecute = $false
    $psi.RedirectStandardInput = ($null -ne $StdinBytes)
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.StandardOutputEncoding = [System.Text.UTF8Encoding]::new($false)
    $psi.StandardErrorEncoding = [System.Text.UTF8Encoding]::new($false)
    foreach ($a in @('-d', $Distro, '-e', 'bash', '-lc', $BashScript)) {
        $psi.ArgumentList.Add($a)
    }

    $proc = [System.Diagnostics.Process]::Start($psi)
    $stdoutTask = $proc.StandardOutput.ReadToEndAsync()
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
    $stdout = $stdoutTask.GetAwaiter().GetResult()
    $stderr = $stderrTask.GetAwaiter().GetResult()
    if ($writeErr -and $proc.ExitCode -eq 0) {
        $stderr = "stdin write error: $writeErr`n$stderr"
    }
    return [pscustomobject]@{
        ExitCode = $proc.ExitCode
        Stdout   = $stdout
        Stderr   = $stderr
    }
}

function Invoke-WslBinaryStdout {
    param(
        [string]$BashScript,
        [byte[]]$StdinBytes = $null
    )
    $psi = [System.Diagnostics.ProcessStartInfo]::new()
    $psi.FileName = 'wsl.exe'
    $psi.UseShellExecute = $false
    $psi.RedirectStandardInput = ($null -ne $StdinBytes)
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.StandardErrorEncoding = [System.Text.UTF8Encoding]::new($false)
    foreach ($a in @('-d', $Distro, '-e', 'bash', '-lc', $BashScript)) {
        $psi.ArgumentList.Add($a)
    }

    $proc = [System.Diagnostics.Process]::Start($psi)
    $ms = [System.IO.MemoryStream]::new()
    $stdoutTask = $proc.StandardOutput.BaseStream.CopyToAsync($ms)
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
    $stdoutTask.GetAwaiter().GetResult()
    $stderr = $stderrTask.GetAwaiter().GetResult()
    $proc.WaitForExit()
    if ($writeErr -and $proc.ExitCode -eq 0) {
        $stderr = "stdin write error: $writeErr`n$stderr"
    }
    return [pscustomobject]@{
        ExitCode    = $proc.ExitCode
        StdoutBytes = $ms.ToArray()
        Stderr      = $stderr
    }
}

function Sync-MirroredDirectory {
    param(
        [string]$SourceDir,
        [string]$TargetDir
    )
    if (-not (Test-Path -LiteralPath $SourceDir -PathType Container)) { return }
    [IO.Directory]::CreateDirectory($TargetDir) | Out-Null
    & robocopy.exe $SourceDir $TargetDir /MIR /NJH /NJS /NDL /NFL /NC /NS /NP | Out-Null
    if ($LASTEXITCODE -ge 8) {
        throw "robocopy /MIR failed ($LASTEXITCODE): $SourceDir -> $TargetDir"
    }
}

function Sync-RepoToWsl {
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $nowUnix = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
    $winHead = ((& git -C $root rev-parse HEAD) | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or -not $winHead) { throw 'Failed to resolve Windows git HEAD.' }

    $winBranch = ((& git -C $root symbolic-ref --quiet --short HEAD 2>$null) | Out-String).Trim()

    $execSet = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $stageBytes = Invoke-GitRawBytes @('-c', 'core.quotePath=false', 'ls-files', '--stage', '-z')
    foreach ($entry in (Split-NullSeparatedUtf8 $stageBytes)) {
        if (-not $entry) { continue }
        $tabIdx = $entry.IndexOf("`t")
        if ($tabIdx -gt 0 -and $entry.StartsWith('100755 ')) {
            [void]$execSet.Add($entry.Substring($tabIdx + 1))
        }
    }

    $statusBytes = Invoke-GitRawBytes @('-c', 'core.quotePath=false', 'status', '--porcelain=v1', '-z', '-uall')
    $tokens = Split-NullSeparatedUtf8 $statusBytes

    $activeSet = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $pushList = [Collections.Generic.List[string]]::new()
    $deletedList = [Collections.Generic.List[string]]::new()

    $ignorePattern = '^(local\.properties|hs_err_pid.*\.log|replay_pid.*\.log|[^/]+\.init\.gradle|build-verify-.*|\.gradle-verify-.*|artifacts/.*)$'

    for ($i = 0; $i -lt $tokens.Count; $i++) {
        $tok = $tokens[$i]
        if (-not $tok -or $tok.Length -lt 4) { continue }

        $xy = $tok.Substring(0, 2)
        $path = $tok.Substring(3).Replace('\', '/')

        $origPath = $null
        if ($xy[0] -in @('R', 'C') -or $xy[1] -in @('R', 'C')) {
            if ($i + 1 -lt $tokens.Count) {
                $origPath = $tokens[$i + 1].Replace('\', '/')
                $i++
            }
        }

        if ($origPath -and ($origPath -notmatch $ignorePattern)) {
            [void]$activeSet.Add($origPath)
            $origDisk = Join-Path $root ($origPath.Replace('/', '\'))
            if (-not (Test-Path -LiteralPath $origDisk -PathType Leaf)) {
                $deletedList.Add($origPath)
            }
        }

        if ($path -match $ignorePattern) { continue }

        [void]$activeSet.Add($path)
        $diskPath = Join-Path $root ($path.Replace('/', '\'))
        if (Test-Path -LiteralPath $diskPath -PathType Leaf) {
            $pushList.Add($path)
        } else {
            $deletedList.Add($path)
        }
    }

    $qWslRepo = ConvertTo-BashSingleQuoted $WslRepo
    $headCheck = Invoke-WslWithStream "git -C $qWslRepo rev-parse HEAD && git -C $qWslRepo cat-file -e $winHead^{commit} 2>/dev/null && echo HAS_HEAD || echo NEED_HEAD"
    if ($headCheck.ExitCode -ne 0) {
        throw "Failed to inspect WSL2 repo ($WslRepo) [exit=$($headCheck.ExitCode)]: $($headCheck.Stderr) $($headCheck.Stdout)"
    }
    $headLines = @($headCheck.Stdout -split "`r?`n" | Where-Object { $_ })
    $wslHead = $headLines[0].Trim()
    $hasHead = ($headLines[-1].Trim() -eq 'HAS_HEAD')

    if ($wslHead -ne $winHead) {
        if (-not $ForceSync) {
            & git -C $root merge-base --is-ancestor $wslHead HEAD 2>$null
            if ($LASTEXITCODE -ne 0) {
                throw "ABORT: WSL2 HEAD ($($wslHead.Substring(0,8))) has commits not on Windows. Run 'pwsh -File scripts/wsl-sync.ps1 pull' first, or pass -ForceSync to discard WSL2 commits."
            }
        }
        if (-not $hasHead) {
            Write-Host "[sync] Streaming missing commits ($($wslHead.Substring(0,8)) -> $($winHead.Substring(0,8))) via stdin..." -ForegroundColor Cyan
            $mergeBase = ((& git -C $root merge-base $wslHead $winHead 2>$null) | Out-String).Trim()
            # bundle 的正端必须是 ref 名，裸 SHA 会被 git 拒绝（"Refusing to create empty bundle"）。
            # $winHead 就是 rev-parse HEAD 的结果，直接用 HEAD 等价且可被 bundle 接受。
            $bundleArgs = if ($LASTEXITCODE -eq 0 -and $mergeBase) {
                @('bundle', 'create', '-', "$mergeBase..HEAD")
            } else {
                @('bundle', 'create', '-', 'HEAD')
            }
            $bundleBytes = Invoke-GitRawBytes $bundleArgs
            $unbundleRes = Invoke-WslWithStream "git -C $qWslRepo bundle unbundle - >/dev/null" $bundleBytes
            if ($unbundleRes.ExitCode -ne 0) {
                throw "WSL2 git bundle unbundle failed: $($unbundleRes.Stderr)"
            }
        }

        $checkoutCmd = if ($winBranch) {
            $qBranch = ConvertTo-BashSingleQuoted $winBranch
            "git -C $qWslRepo checkout -q -B $qBranch $winHead || (git -C $qWslRepo clean -fdq && git -C $qWslRepo checkout -q -B $qBranch $winHead)"
        } else {
            "git -C $qWslRepo checkout -q --detach $winHead"
        }
        $resetRes = Invoke-WslWithStream "git -C $qWslRepo reset -q --hard && $checkoutCmd"
        if ($resetRes.ExitCode -ne 0) {
            throw "WSL2 git checkout/reset to $winHead failed: $($resetRes.Stderr)"
        }
    }

    $tarMs = [System.IO.MemoryStream]::new()
    $utf8 = [System.Text.UTF8Encoding]::new($false)

    $activeJoined = if ($activeSet.Count -gt 0) { ($activeSet -join "`0") + "`0" } else { '' }
    $deletedJoined = if ($deletedList.Count -gt 0) { ($deletedList -join "`0") + "`0" } else { '' }
    Add-TarEntry -Stream $tarMs -EntryPath '.wsl-sync-meta/active.nul' -Content ($utf8.GetBytes($activeJoined)) -MtimeUnix $nowUnix
    Add-TarEntry -Stream $tarMs -EntryPath '.wsl-sync-meta/deleted.nul' -Content ($utf8.GetBytes($deletedJoined)) -MtimeUnix $nowUnix

    foreach ($relPath in $pushList) {
        $diskPath = Join-Path $root ($relPath.Replace('/', '\'))
        $bytes = [System.IO.File]::ReadAllBytes($diskPath)
        $isShell = ($relPath -eq 'gradlew') -or ($relPath -match '\.sh$')
        if ($isShell -and $bytes.Length -gt 0) {
            $text = $utf8.GetString($bytes).Replace("`r`n", "`n")
            $bytes = $utf8.GetBytes($text)
        }
        $mode = if ($isShell -or $execSet.Contains($relPath)) { 493 } else { 420 } # 0755 : 0644
        $mtime = [DateTimeOffset]::new([IO.File]::GetLastWriteTimeUtc($diskPath)).ToUnixTimeSeconds()
        Add-TarEntry -Stream $tarMs -EntryPath $relPath -Content $bytes -Mode $mode -MtimeUnix $mtime
    }

    $tarMs.Write([byte[]]::new(1024), 0, 1024)
    $tarBytes = $tarMs.ToArray()

    $forceSyncFlag = if ($ForceSync) { '1' } else { '0' }
    $applyScript = @"
set -euo pipefail
repo=$qWslRepo
force_sync=$forceSyncFlag
stage=`$(mktemp -d /tmp/cpp-sync-XXXXXX)
trap 'rm -rf "`$stage"' EXIT

tar -xf - -C "`$stage"

declare -A active_map=()
if [ -s "`$stage/.wsl-sync-meta/active.nul" ]; then
    while IFS= read -r -d '' p; do
        [ -n "`$p" ] && active_map["`$p"]=1
    done < "`$stage/.wsl-sync-meta/active.nul"
fi

if [ "`$force_sync" != "1" ] && [ -f "`$repo/.git/wsl-sync-state.tsv" ]; then
    declare -A base_dirty=()
    declare -A base_del=()
    while IFS=`$'\t' read -r kind c1 c2; do
        case "`$kind" in
            DIRTY) [ -n "`${c2:-}" ] && base_dirty["`$c2"]="`$c1" ;;
            DEL) [ -n "`${c1:-}" ] && base_del["`$c1"]=1 ;;
        esac
    done < "`$repo/.git/wsl-sync-state.tsv"

    conflict_list=()
    while IFS= read -r -d '' entry; do
        [ -z "`$entry" ] && continue
        xy=`${entry:0:2}
        p=`${entry:3}
        if [[ "`$xy" == R* || "`$xy" == C* || "`$xy" == ?R || "`$xy" == ?C ]]; then
            IFS= read -r -d '' _orig || true
        fi
        case "`$p" in
            local.properties|hs_err_pid*.log|replay_pid*.log|*.init.gradle|build-verify-*|.gradle-verify-*|artifacts/*) continue ;;
        esac
        cur_tag="C"
        if [ -f "`$repo/`$p" ]; then
            cur_tag="F:`$(sha256sum "`$repo/`$p" | cut -d' ' -f1)"
        elif [ ! -e "`$repo/`$p" ]; then
            cur_tag="D"
        fi
        base_tag="C"
        if [ -n "`${base_dirty["`$p"]:-}" ]; then
            base_tag="F:`${base_dirty["`$p"]}"
        elif [ -n "`${base_del["`$p"]:-}" ]; then
            base_tag="D"
        fi
        if [ "`$cur_tag" != "`$base_tag" ]; then
            if [ -f "`$stage/`$p" ]; then
                win_tag="F:`$(sha256sum "`$stage/`$p" | cut -d' ' -f1)"
                [ "`$cur_tag" != "`$win_tag" ] && conflict_list+=("`$p")
            elif [ -z "`${active_map["`$p"]+x}" ] || [ "`$cur_tag" != "D" ]; then
                conflict_list+=("`$p")
            fi
        fi
    done < <(git -C "`$repo" -c core.quotePath=false status --porcelain=v1 -z -uall)

    if [ "`${#conflict_list[@]}" -gt 0 ]; then
        echo "ABORT_WSL_EDITS:`${conflict_list[*]:0:10}" >&2
        exit 23
    fi
fi

reverted=0
removed_stale=0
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
            removed_stale=`$((removed_stale + 1))
        else
            git -C "`$repo" checkout -q -- "`$p"
            reverted=`$((reverted + 1))
        fi
    fi
done < <(git -C "`$repo" -c core.quotePath=false status --porcelain=v1 -z -uall)

deleted=0
if [ -s "`$stage/.wsl-sync-meta/deleted.nul" ]; then
    while IFS= read -r -d '' p; do
        [ -z "`$p" ] && continue
        if [ -e "`$repo/`$p" ] || [ -L "`$repo/`$p" ]; then
            rm -f -- "`$repo/`$p"
            deleted=`$((deleted + 1))
        fi
    done < "`$stage/.wsl-sync-meta/deleted.nul"
fi

updated=0
unchanged=0
while IFS= read -r -d '' src; do
    rel=`${src#"`$stage"/}
    case "`$rel" in
        .wsl-sync-meta/*) continue ;;
    esac
    dst="`$repo/`$rel"
    same_file=0
    if [ -f "`$dst" ]; then
        if { [ -x "`$src" ] && [ -x "`$dst" ]; } || { [ ! -x "`$src" ] && [ ! -x "`$dst" ]; }; then
            if [ "`$(stat -c %s "`$src")" = "`$(stat -c %s "`$dst")" ] && [ "`$(sha256sum < "`$src")" = "`$(sha256sum < "`$dst")" ]; then
                same_file=1
            fi
        fi
    fi
    if [ "`$same_file" -eq 1 ]; then
        unchanged=`$((unchanged + 1))
    else
        mode=644
        [ -x "`$src" ] && mode=755
        # -p 保留 tar 头里来自 Windows 的 mtime；否则 install 会把时间设成同步时刻，
        # 造成 WSL/Windows 时间戳漂移 -> robocopy 回传 + 桌面端假重启。
        install -p -D -m "`$mode" "`$src" "`$dst"
        updated=`$((updated + 1))
    fi
done < <(find "`$stage" -type f -print0)

echo "SYNC_OK updated=`$updated unchanged=`$unchanged reverted=`$reverted stale_removed=`$removed_stale deleted=`$deleted"
"@

    $syncRes = Invoke-WslWithStream ($applyScript.Replace("`r`n", "`n")) $tarBytes
    if ($syncRes.ExitCode -eq 23) {
        throw "ABORT: WSL2 has uncommitted/untracked edits since last sync ($($syncRes.Stderr.Trim())). Run 'pwsh -File scripts/wsl-sync.ps1 pull' first, or pass -ForceSync to overwrite WSL2."
    }
    if ($syncRes.ExitCode -ne 0) {
        throw "WSL2 sync apply failed ($($syncRes.ExitCode)):`n$($syncRes.Stderr)`n$($syncRes.Stdout)"
    }
    # Refresh git/working-tree baseline in .git/wsl-sync-state.tsv while preserving existing SHARED hashes
    $statePath = Join-Path $root '.git\wsl-sync-state.tsv'
    $sharedLines = [Collections.Generic.List[string]]::new()
    if (Test-Path -LiteralPath $statePath -PathType Leaf) {
        foreach ($line in (Get-Content -LiteralPath $statePath -Encoding UTF8)) {
            if ($line.StartsWith("SHARED`t")) { $sharedLines.Add($line) }
        }
    }
    $stateLines = [Collections.Generic.List[string]]::new()
    $stateLines.Add("SYNCED_AT`t$([DateTime]::UtcNow.ToString('o'))")
    $stateLines.Add("HEAD`t$winHead")
    $stateLines.Add("BRANCH`t$winBranch")
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        foreach ($relPath in ($pushList | Sort-Object)) {
            $diskPath = Join-Path $root ($relPath.Replace('/', '\'))
            $fs = [IO.File]::Open($diskPath, [IO.FileMode]::Open, [IO.FileAccess]::Read, ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
            try { $h = [Convert]::ToHexString($sha.ComputeHash($fs)).ToLowerInvariant() } finally { $fs.Dispose() }
            $stateLines.Add("DIRTY`t$h`t$relPath")
        }
    } finally { $sha.Dispose() }
    foreach ($d in ($deletedList | Sort-Object)) { $stateLines.Add("DEL`t$d") }
    foreach ($sLine in $sharedLines) { $stateLines.Add($sLine) }
    $tsvText = ($stateLines -join "`n") + "`n"
    $tsvBytes = [System.Text.UTF8Encoding]::new($false).GetBytes($tsvText)
    [IO.File]::WriteAllBytes($statePath, $tsvBytes)
    [void](Invoke-WslWithStream "cat > $qWslRepo/.git/wsl-sync-state.tsv" $tsvBytes)
    $sw.Stop()
    $elapsedSec = [math]::Round($sw.Elapsed.TotalSeconds, 2)
    Write-Host "[sync] $($syncRes.Stdout.Trim()) (${elapsedSec}s, pushed=$($pushList.Count), deleted=$($deletedList.Count))" -ForegroundColor Green
}

function Pull-DesktopArtifactsFromWsl {
    param([bool]$UpdateClasspathFile)
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $qWslRepo = ConvertTo-BashSingleQuoted $WslRepo

    $winAppResDir = Join-Path $root 'app\build\processedResources\desktop\main'
    $appResStampPath = Join-Path $root 'app\build\.wsl-app-resources.stamp'
    $winAppResStamp = if ((Test-Path -LiteralPath $winAppResDir -PathType Container) -and (Test-Path -LiteralPath $appResStampPath -PathType Leaf)) {
        (Get-Content -Raw -LiteralPath $appResStampPath).Trim()
    } else { '' }

    $winCoreResDir = Join-Path $root 'core\build\processedResources\desktop\main'
    $coreResStampPath = Join-Path $root 'core\build\.wsl-core-resources.stamp'
    $winCoreResStamp = if ((Test-Path -LiteralPath $winCoreResDir -PathType Container) -and (Test-Path -LiteralPath $coreResStampPath -PathType Leaf)) {
        (Get-Content -Raw -LiteralPath $coreResStampPath).Trim()
    } else { '' }

    $qWinAppStamp = ConvertTo-BashSingleQuoted $winAppResStamp
    $qWinCoreStamp = ConvertTo-BashSingleQuoted $winCoreResStamp

    $pullScript = @"
set -euo pipefail
repo=$qWslRepo
win_app_stamp=$qWinAppStamp
win_core_stamp=$qWinCoreStamp
meta_root=`$(mktemp -d /tmp/cpp-pull-XXXXXX)
trap 'rm -rf "`$meta_root"' EXIT
mkdir -p "`$meta_root/.wsl-pull-meta"

entries=()
add_dir_if_nonempty() {
    local rel="`$1"
    if [ -d "`$repo/`$rel" ] && [ -n "`$(find "`$repo/`$rel" -mindepth 1 -print -quit 2>/dev/null)" ]; then
        entries+=("`$rel")
    fi
}
dir_stamp() {
    local rel="`$1"
    if [ -d "`$repo/`$rel" ] && [ -n "`$(find "`$repo/`$rel" -type f -print -quit 2>/dev/null)" ]; then
        (cd "`$repo/`$rel" && find . -type f -printf '%P\t%s\t%T@\n' | LC_ALL=C sort | sha256sum | cut -d' ' -f1)
    fi
}

add_dir_if_nonempty "app/build/classes/kotlin/desktop/main"
add_dir_if_nonempty "core/build/classes/kotlin/desktop/main"
add_dir_if_nonempty "provider-sdk-kmp/build/classes/kotlin/desktop/main"

if [ -d "`$repo/core/build/libs" ] && [ -n "`$(find "`$repo/core/build/libs" -maxdepth 1 -name '*.jar' -print -quit 2>/dev/null)" ]; then
    entries+=("core/build/libs")
fi
if [ -d "`$repo/provider-sdk-kmp/build/libs" ] && [ -n "`$(find "`$repo/provider-sdk-kmp/build/libs" -maxdepth 1 -name '*.jar' -print -quit 2>/dev/null)" ]; then
    entries+=("provider-sdk-kmp/build/libs")
fi

app_stamp=`$(dir_stamp "app/build/processedResources/desktop/main" || true)
if [ -n "`$app_stamp" ]; then
    printf '%s\n' "`$app_stamp" > "`$meta_root/.wsl-pull-meta/app-res.stamp"
    if [ "`$app_stamp" != "`$win_app_stamp" ]; then
        entries+=("app/build/processedResources/desktop/main")
    fi
fi

core_stamp=`$(dir_stamp "core/build/processedResources/desktop/main" || true)
if [ -n "`$core_stamp" ]; then
    printf '%s\n' "`$core_stamp" > "`$meta_root/.wsl-pull-meta/core-res.stamp"
    if [ "`$core_stamp" != "`$win_core_stamp" ]; then
        entries+=("core/build/processedResources/desktop/main")
    fi
fi

if [ -f "`$repo/app/build/desktop-runtime-classpath.txt" ]; then
    cp "`$repo/app/build/desktop-runtime-classpath.txt" "`$meta_root/.wsl-pull-meta/desktop-runtime-classpath.txt"
fi
wsl_gradle_home="`${GRADLE_USER_HOME:-`$HOME/.gradle}"
printf '%s\n' "`$wsl_gradle_home" > "`$meta_root/.wsl-pull-meta/wsl-gradle-home.txt"

if [ "`${#entries[@]}" -gt 0 ]; then
    tar -cf - -C "`$meta_root" .wsl-pull-meta -C "`$repo" "`${entries[@]}"
else
    tar -cf - -C "`$meta_root" .wsl-pull-meta
fi
"@

    $pullRes = Invoke-WslBinaryStdout ($pullScript.Replace("`r`n", "`n"))
    if ($pullRes.ExitCode -ne 0) {
        throw "WSL2 desktop artifact stream failed ($($pullRes.ExitCode)): $($pullRes.Stderr)"
    }
    if ($pullRes.StdoutBytes.Length -eq 0) {
        Write-Host '[pull] No desktop artifacts present in WSL2 yet.' -ForegroundColor Yellow
        return
    }

    $pullStage = Join-Path $env:TEMP ("cpp-wsl-pull-$tag")
    $pullTar = Join-Path $env:TEMP ("cpp-wsl-pull-$tag.tar")
    [IO.Directory]::CreateDirectory($pullStage) | Out-Null
    $missingJarsPulled = 0
    $syncedItems = [Collections.Generic.List[string]]::new()

    try {
        [IO.File]::WriteAllBytes($pullTar, $pullRes.StdoutBytes)
        & tar.exe --force-local -xf $pullTar -C $pullStage
        if ($LASTEXITCODE -ne 0) {
            # Windows 自带的 bsdtar 不认 GNU tar 的 --force-local；它本身能处理 C:\ 盘符，直接重试。
            & tar.exe -xf $pullTar -C $pullStage
        }
        if ($LASTEXITCODE -ne 0) {
            throw "Failed to extract WSL2 artifact tar on Windows ($LASTEXITCODE)."
        }

        $mirrorPairs = @(
            @{ Rel = 'app\build\classes\kotlin\desktop\main'; Label = 'appClasses' },
            @{ Rel = 'app\build\processedResources\desktop\main'; Label = 'appRes' },
            @{ Rel = 'core\build\classes\kotlin\desktop\main'; Label = 'coreClasses' },
            @{ Rel = 'core\build\processedResources\desktop\main'; Label = 'coreRes' },
            @{ Rel = 'core\build\libs'; Label = 'coreLibs' },
            @{ Rel = 'provider-sdk-kmp\build\classes\kotlin\desktop\main'; Label = 'sdkClasses' },
            @{ Rel = 'provider-sdk-kmp\build\libs'; Label = 'sdkLibs' }
        )
        foreach ($pair in $mirrorPairs) {
            $src = Join-Path $pullStage $pair.Rel
            if (Test-Path -LiteralPath $src -PathType Container) {
                Sync-MirroredDirectory -SourceDir $src -TargetDir (Join-Path $root $pair.Rel)
                $syncedItems.Add($pair.Label)
            }
        }

        $metaDir = Join-Path $pullStage '.wsl-pull-meta'
        $pulledAppStamp = Join-Path $metaDir 'app-res.stamp'
        if ((Test-Path -LiteralPath $pulledAppStamp -PathType Leaf) -and (Test-Path -LiteralPath $winAppResDir -PathType Container)) {
            [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($appResStampPath)) | Out-Null
            Copy-Item -LiteralPath $pulledAppStamp -Destination $appResStampPath -Force
        }
        $pulledCoreStamp = Join-Path $metaDir 'core-res.stamp'
        if ((Test-Path -LiteralPath $pulledCoreStamp -PathType Leaf) -and (Test-Path -LiteralPath $winCoreResDir -PathType Container)) {
            [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($coreResStampPath)) | Out-Null
            Copy-Item -LiteralPath $pulledCoreStamp -Destination $coreResStampPath -Force
        }

        $wslCpFile = Join-Path $metaDir 'desktop-runtime-classpath.txt'
        $winCpFile = Join-Path $root 'app\build\desktop-runtime-classpath.txt'
        $shouldWriteCp = (Test-Path -LiteralPath $wslCpFile -PathType Leaf) -and ($UpdateClasspathFile -or (-not (Test-Path -LiteralPath $winCpFile -PathType Leaf)))
        if ($shouldWriteCp) {
            $wslGradleHome = (Get-Content -Raw -LiteralPath (Join-Path $metaDir 'wsl-gradle-home.txt')).Trim().TrimEnd('/')
            $winGradleHome = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME.TrimEnd('\') } else { Join-Path $env:USERPROFILE '.gradle' }
            $wslRepoNorm = $WslRepo.TrimEnd('/')
            $wslDepsRoot = Join-Path $root 'app\build\wsl-deps'

            $mappedEntries = [Collections.Generic.List[object]]::new()
            $missingCacheRels = [Collections.Generic.List[string]]::new()
            $missingCacheSeen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)

            foreach ($rawLine in (Get-Content -LiteralPath $wslCpFile -Encoding UTF8)) {
                $t = $rawLine.Trim()
                if (-not $t) { continue }
                if ($t.StartsWith("$wslRepoNorm/", [StringComparison]::Ordinal)) {
                    $rel = $t.Substring($wslRepoNorm.Length + 1).Replace('/', '\')
                    $mappedEntries.Add([pscustomobject]@{ Kind = 'Direct'; Path = (Join-Path $root $rel) })
                } elseif ($wslGradleHome -and $t.StartsWith("$wslGradleHome/", [StringComparison]::Ordinal)) {
                    $relUnix = $t.Substring($wslGradleHome.Length + 1)
                    $winCachePath = Join-Path $winGradleHome ($relUnix.Replace('/', '\'))
                    if (Test-Path -LiteralPath $winCachePath -PathType Leaf) {
                        $mappedEntries.Add([pscustomobject]@{ Kind = 'Direct'; Path = $winCachePath })
                    } else {
                        $wslDepsPath = Join-Path $wslDepsRoot ($relUnix.Replace('/', '\'))
                        if (-not (Test-Path -LiteralPath $wslDepsPath -PathType Leaf)) {
                            if ($missingCacheSeen.Add($relUnix)) {
                                $missingCacheRels.Add($relUnix)
                            }
                        }
                        $mappedEntries.Add([pscustomobject]@{ Kind = 'WslDep'; Path = $wslDepsPath })
                    }
                }
            }

            if ($missingCacheRels.Count -gt 0) {
                $utf8 = [System.Text.UTF8Encoding]::new($false)
                $nullBytes = $utf8.GetBytes(($missingCacheRels -join "`0") + "`0")
                $qWslGradle = ConvertTo-BashSingleQuoted $wslGradleHome
                $fetchMissingScript = "set -euo pipefail; cd $qWslGradle && tar -cf - --null -T -"
                $missRes = Invoke-WslBinaryStdout $fetchMissingScript $nullBytes
                if ($missRes.ExitCode -ne 0) {
                    throw "Failed to pull missing Gradle cache jars from WSL2 ($($missRes.ExitCode)): $($missRes.Stderr)"
                }
                if ($missRes.StdoutBytes.Length -gt 0) {
                    $missTar = Join-Path $env:TEMP ("cpp-wsl-deps-$tag.tar")
                    try {
                        [IO.Directory]::CreateDirectory($wslDepsRoot) | Out-Null
                        [IO.File]::WriteAllBytes($missTar, $missRes.StdoutBytes)
                        & tar.exe --force-local -xf $missTar -C $wslDepsRoot 2>$null
                        if ($LASTEXITCODE -ne 0) {
                            & tar.exe -xf $missTar -C $wslDepsRoot
                        }
                        if ($LASTEXITCODE -ne 0) {
                            throw "Failed to extract missing Gradle cache jars ($LASTEXITCODE)."
                        }
                        $missingJarsPulled = $missingCacheRels.Count
                    } finally {
                        if (Test-Path -LiteralPath $missTar) { Remove-Item -LiteralPath $missTar -Force -ErrorAction SilentlyContinue }
                    }
                }
            }

            $outLines = [Collections.Generic.List[string]]::new()
            foreach ($entry in $mappedEntries) {
                if (($entry.Kind -eq 'Direct') -or (Test-Path -LiteralPath $entry.Path -PathType Leaf)) {
                    $outLines.Add($entry.Path)
                }
            }
            [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($winCpFile)) | Out-Null
            [IO.File]::WriteAllLines($winCpFile, $outLines, [System.Text.UTF8Encoding]::new($false))
            $syncedItems.Add('classpath')
        }
    } finally {
        if (Test-Path -LiteralPath $pullTar) { Remove-Item -LiteralPath $pullTar -Force -ErrorAction SilentlyContinue }
        if (Test-Path -LiteralPath $pullStage) { Remove-Item -LiteralPath $pullStage -Recurse -Force -ErrorAction SilentlyContinue }
    }

    $sw.Stop()
    $elapsedSec = [math]::Round($sw.Elapsed.TotalSeconds, 2)
    $itemsSummary = if ($syncedItems.Count -gt 0) { $syncedItems -join ',' } else { 'up-to-date' }
    Write-Host "[pull] Synced WSL2 desktop artifacts -> Windows ($itemsSummary, missingJars=$missingJarsPulled, ${elapsedSec}s)" -ForegroundColor Green
}

if (-not $SkipSync) {
    Sync-RepoToWsl
}

if ($SyncOnly) {
    return
}

if (-not $GradleArgs -or $GradleArgs.Count -eq 0) {
    $GradleArgs = @(':app:compileKotlinDesktop', ':app:desktopProcessResources', ':core:compileKotlinDesktop')
}

$hasTestTask = @($GradleArgs | Where-Object { $_ -match '(Test|:check)$' }).Count -gt 0
$wantsAutoPull = @($GradleArgs | Where-Object { $_ -match '^(?::?(?:app|core|provider-sdk-kmp):)?(?:compileKotlinDesktop|desktopMainClasses|desktopProcessResources|desktopJar|assemble|build|classes)$' }).Count -gt 0
$shouldPullDesktop = (-not $NoPullArtifacts) -and ($PullDesktopArtifacts -or $wantsAutoPull)
$appTaskRequested = @($GradleArgs | Where-Object { $_ -match '^(?::app:(?:compileKotlinDesktop|desktopMainClasses|writeDesktopRuntimeClasspath|assemble|build)|assemble|build)$' }).Count -gt 0

[IO.Directory]::CreateDirectory($reportDir) | Out-Null
if ($CleanOldReports) {
    foreach ($dirName in @('artifacts\wsl-gradle', 'artifacts\wsl-test')) {
        $oldRoot = Join-Path $root $dirName
        if (Test-Path -LiteralPath $oldRoot) {
            Get-ChildItem -LiteralPath $oldRoot -Directory | Where-Object { $_.Name -ne $tag } | Remove-Item -Recurse -Force
        }
    }
}

$qWslRepo = ConvertTo-BashSingleQuoted $WslRepo
$qGradleArgs = ($GradleArgs | ForEach-Object { ConvertTo-BashSingleQuoted $_ }) -join ' '
$stopFlag = if ($StopDaemon) { '1' } else { '0' }
$clearXmlFlag = if ($hasTestTask) { '1' } else { '0' }
$wantJemallocFlag = if ($UseJemalloc) { '1' } else { '0' }
$allocLabel = if ($UseJemalloc) { 'jemalloc(retain:true)' } else { 'glibc(MALLOC_ARENA_MAX=2)' }

$runScript = @"
set -uo pipefail
repo=$qWslRepo
log_file="/tmp/cpp-wsl-$tag.log"
rc_file="/tmp/cpp-wsl-$tag.rc"
trap 'rm -f "`$log_file" "`$rc_file"' EXIT

cd "`$repo"
unset http_proxy https_proxy HTTP_PROXY HTTPS_PROXY all_proxy ALL_PROXY
export no_proxy="127.0.0.1,localhost"
export MALLOC_ARENA_MAX="`${MALLOC_ARENA_MAX:-2}"

if [ "$clearXmlFlag" = "1" ]; then
    find . -path '*/build/test-results/*' -name 'TEST-*.xml' -delete 2>/dev/null || true
fi

want_jemalloc="$wantJemallocFlag"
if [ "`$want_jemalloc" = "1" ]; then
    export LD_PRELOAD="/usr/lib/libjemalloc.so.2"
    export MALLOC_CONF="background_thread:true,dirty_decay_ms:1000,muzzy_decay_ms:1000,metadata_thp:disabled,retain:true"
else
    unset LD_PRELOAD MALLOC_CONF
fi

need_stop=0
for p in /proc/[0-9]*; do
    pid=`${p##*/}
    [ "`$pid" = "`$`$" ] && continue
    exe=`$(readlink -f "`$p/exe" 2>/dev/null || true)
    case "`$exe" in
        */java) ;;
        *) continue ;;
    esac
    [ -r "`$p/cmdline" ] || continue
    cmd=`$(tr '\0' ' ' < "`$p/cmdline" 2>/dev/null || true)
    case "`$cmd" in
        *org.gradle.launcher.daemon.bootstrap.GradleDaemon*|*org.jetbrains.kotlin.daemon.KotlinCompileDaemon*)
            has_je=0
            if [ -r "`$p/maps" ] && grep -q 'libjemalloc\.so' "`$p/maps" 2>/dev/null; then
                has_je=1
            fi
            if [ "`$has_je" != "`$want_jemalloc" ]; then
                need_stop=1
                break
            fi
            ;;
    esac
done
if [ "`$need_stop" = "1" ]; then
    echo "[wsl-gradle] Existing daemon allocator mismatches requested mode (jemalloc=`$want_jemalloc); stopping daemon..."
    ./gradlew --stop >/dev/null 2>&1 || true
    for p in /proc/[0-9]*; do
        pid=`${p##*/}
        [ "`$pid" = "`$`$" ] && continue
        exe=`$(readlink -f "`$p/exe" 2>/dev/null || true)
        case "`$exe" in
            */java) ;;
            *) continue ;;
        esac
        [ -r "`$p/cmdline" ] || continue
        cmd=`$(tr '\0' ' ' < "`$p/cmdline" 2>/dev/null || true)
        case "`$cmd" in
            *org.jetbrains.kotlin.daemon.KotlinCompileDaemon*)
                has_je=0
                if [ -r "`$p/maps" ] && grep -q 'libjemalloc\.so' "`$p/maps" 2>/dev/null; then
                    has_je=1
                fi
                if [ "`$has_je" != "`$want_jemalloc" ]; then
                    kill "`$pid" 2>/dev/null || true
                fi
                ;;
        esac
    done
    sleep 0.5
fi

setsid bash -c 'log="`$1"; rc="`$2"; shift 2; ./gradlew "`$@" --console=plain > "`$log" 2>&1; echo `$? > "`$rc"' _ "`$log_file" "`$rc_file" $qGradleArgs < /dev/null > /dev/null 2>&1 &
runner_pid=`$!

printed=0
last_output=`$(date +%s)
start_ts=`$last_output

while [ ! -f "`$rc_file" ]; do
    if [ -f "`$log_file" ]; then
        total=`$(wc -l < "`$log_file" 2>/dev/null || echo 0)
        if [ "`$total" -gt "`$printed" ]; then
            sed -n "`$((printed + 1)),`${total}p" "`$log_file"
            printed=`$total
            last_output=`$(date +%s)
        fi
    fi
    now=`$(date +%s)
    if [ `$((now - start_ts)) -gt $TimeoutSeconds ]; then
        echo "[wsl-gradle] Timeout after ${TimeoutSeconds}s, killing runner..." >&2
        kill -TERM -"`$runner_pid" 2>/dev/null || kill "`$runner_pid" 2>/dev/null || true
        echo 124 > "`$rc_file"
        break
    fi
    if [ `$((now - last_output)) -ge 45 ]; then
        echo "[wsl-gradle] ...still running (`$((now - start_ts))s elapsed)"
        last_output=`$now
    fi
    sleep 1
done

if [ -f "`$log_file" ]; then
    total=`$(wc -l < "`$log_file" 2>/dev/null || echo 0)
    if [ "`$total" -gt "`$printed" ]; then
        sed -n "`$((printed + 1)),`${total}p" "`$log_file"
    fi
fi

rc=`$(cat "`$rc_file" 2>/dev/null || echo 1)
if [ "$stopFlag" = "1" ]; then
    ./gradlew --stop >/dev/null 2>&1 || true
fi
exit "`$rc"
"@

Write-Host "[wsl-gradle] Running in WSL2 ($Distro, $allocLabel): ./gradlew $($GradleArgs -join ' ')" -ForegroundColor Cyan

$psi = [System.Diagnostics.ProcessStartInfo]::new()
$psi.FileName = 'wsl.exe'
$psi.UseShellExecute = $false
$psi.RedirectStandardOutput = $true
$psi.RedirectStandardError = $true
$psi.StandardOutputEncoding = [System.Text.UTF8Encoding]::new($false)
$psi.StandardErrorEncoding = [System.Text.UTF8Encoding]::new($false)
foreach ($a in @('-d', $Distro, '-e', 'bash', '-lc', ($runScript.Replace("`r`n", "`n")))) {
    $psi.ArgumentList.Add($a)
}

$logWriter = [System.IO.StreamWriter]::new((Join-Path $reportDir 'gradle.log'), $false, [System.Text.UTF8Encoding]::new($false))
$proc = [System.Diagnostics.Process]::Start($psi)

$errTask = $proc.StandardError.ReadToEndAsync()
while (-not $proc.StandardOutput.EndOfStream) {
    $line = $proc.StandardOutput.ReadLine()
    if ($null -ne $line) {
        $logWriter.WriteLine($line)
        Write-Host $line
    }
}
$proc.WaitForExit()
$stderrText = $errTask.GetAwaiter().GetResult()
if ($stderrText) {
    $logWriter.WriteLine($stderrText)
    Write-Host $stderrText -ForegroundColor Yellow
}
$logWriter.Dispose()
$gradleExit = $proc.ExitCode

$xmlFiles = @()
$totalTests = 0
$totalFail = 0
$totalErr = 0
$totalSkip = 0

if ($hasTestTask) {
    $xmlFetchScript = @"
cd $qWslRepo
mapfile -d '' xmls < <(find . -path '*/build/test-results/*' -name 'TEST-*.xml' -print0 2>/dev/null)
if [ `${#xmls[@]} -gt 0 ]; then
    tar -cf - --null -T <(printf '%s\0' "`${xmls[@]}")
fi
"@

    $xmlRes = Invoke-WslBinaryStdout ($xmlFetchScript.Replace("`r`n", "`n"))
    $xmlTarPath = Join-Path $reportDir 'test-results.tar'
    if ($xmlRes.StdoutBytes.Length -gt 0) {
        [IO.File]::WriteAllBytes($xmlTarPath, $xmlRes.StdoutBytes)
        & tar.exe --force-local -xf $xmlTarPath -C $reportDir 2>$null
        if ($LASTEXITCODE -ne 0) {
            & tar.exe -xf $xmlTarPath -C $reportDir
        }
        if ($LASTEXITCODE -ne 0) {
            throw "Failed to extract test XMLs from WSL2 ($LASTEXITCODE)."
        }
        Remove-Item -LiteralPath $xmlTarPath -Force
    }

    $xmlFiles = @(Get-ChildItem -LiteralPath $reportDir -Recurse -Filter 'TEST-*.xml' -ErrorAction SilentlyContinue)
    if ($xmlFiles.Count -gt 0) {
        $rows = [Collections.Generic.List[object]]::new()
        foreach ($xf in $xmlFiles) {
            [xml]$doc = Get-Content -Raw -LiteralPath $xf.FullName
            foreach ($suite in $doc.SelectNodes('//testsuite')) {
                $t = [int]$suite.tests
                $f = [int]$suite.failures
                $e = [int]$suite.errors
                $s = [int]$suite.skipped
                $totalTests += $t; $totalFail += $f; $totalErr += $e; $totalSkip += $s
                $rows.Add([pscustomobject]@{
                    suite    = $suite.name
                    tests    = $t
                    failures = $f
                    errors   = $e
                    skipped  = $s
                })
            }
        }
        [IO.File]::WriteAllText((Join-Path $reportDir 'summary.json'), ($rows | ConvertTo-Json -Depth 3), [Text.UTF8Encoding]::new($false))
        Write-Host "[wsl-gradle] XML Summary: suites=$($rows.Count) tests=$totalTests failures=$totalFail errors=$totalErr skipped=$totalSkip | reports=$reportDir" -ForegroundColor Cyan
    }
} else {
    Write-Host "[wsl-gradle] Log saved: $(Join-Path $reportDir 'gradle.log')" -ForegroundColor Cyan
}

if ($gradleExit -ne 0) {
    throw "WSL2 Gradle exited with code $gradleExit. Log: $(Join-Path $reportDir 'gradle.log')"
}

if ($hasTestTask) {
    if ($xmlFiles.Count -eq 0) {
        throw "Test task requested, but no TEST-*.xml files were collected. Check $(Join-Path $reportDir 'gradle.log')"
    }
    if ($totalFail -gt 0 -or $totalErr -gt 0 -or $totalSkip -gt 0) {
        throw "Non-green test XML (failures=$totalFail, errors=$totalErr, skipped=$totalSkip). Reports: $reportDir"
    }
}

if ($shouldPullDesktop) {
    Pull-DesktopArtifactsFromWsl -UpdateClasspathFile:($appTaskRequested -or $PullDesktopArtifacts)
}
