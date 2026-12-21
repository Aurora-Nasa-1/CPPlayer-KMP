#Requires -Version 7.0
[CmdletBinding()]
param(
    [switch]$Console,
    [switch]$RefreshClasspath,
    # 默认使用 JBR 25 + Generational Shenandoah GC（与开发测试目标一致）；如需改用 OpenJ9 再显式加 -OpenJ9。
    [switch]$OpenJ9,
    # 桌面（javaw）模式默认接管软件 stdout/stderr 并在本窗口实时回显 + 落盘；
    # 日志量过大或只想静默跑时加 -NoLog 关掉。
    [switch]$NoLog,
    [ValidateRange(1, 60)]
    [int]$PollSeconds = 3
)

$ErrorActionPreference = 'Stop'

$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$appClasses = Join-Path $root 'app\build\classes\kotlin\desktop\main'
$appResources = Join-Path $root 'app\build\processedResources\desktop\main'
$coreClasses = Join-Path $root 'core\build\classes\kotlin\desktop\main'
$coreResources = Join-Path $root 'core\build\processedResources\desktop\main'
$coreLibs = Join-Path $root 'core\build\libs'
$sdkClasses = Join-Path $root 'provider-sdk-kmp\build\classes\kotlin\desktop\main'
$sdkLibs = Join-Path $root 'provider-sdk-kmp\build\libs'
$nativeDir = Join-Path $root 'app\native'
$classpathFile = Join-Path $root 'app\build\desktop-runtime-classpath.txt'
$fullJbr = Join-Path $root '.jbr\windows-x64'
$openJ9Root = Join-Path $root '.openj9\windows-x64'
# 本次运行的软件日志（`*.log` 已在 .gitignore 里）。固定路径便于出错时直接回看。
$logFile = Join-Path $root 'logs\desktop-last-build.log'
$script:LogWriter = $null
$script:LogStreams = @()

function Show-ErrorAndExit([string]$Message) {
    if ($Console) {
        Write-Error $Message
    } else {
        try {
            Add-Type -AssemblyName PresentationFramework -ErrorAction Stop
            [System.Windows.MessageBox]::Show($Message, 'CPPlayer 启动失败', 'OK', 'Error') | Out-Null
        } catch {
            Write-Error $Message
        }
    }
    exit 1
}

# 同一个模块在 build/libs 里可能残留多个版本的 jar（例如 provider-sdk-kmp-desktop
# 同时有 0.1.0 与 1.0.0）。全部塞进 classpath 时，旧版本可能抢在前面，
# 表现为宿主调新 API 时 NoSuchMethodError。这里按「模块名前缀」分组只留最新一个。
function Resolve-JarsNewestPerModule([System.IO.FileInfo[]]$Jars) {
    if (-not $Jars -or $Jars.Count -eq 0) { return @() }
    $kept = @()
    foreach ($group in ($Jars | Group-Object { ($_.BaseName -replace '-\d+\.\d+\.\d+(-[A-Za-z0-9\.-]+)?$', '') })) {
        $newest = $group.Group | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
        if ($group.Count -gt 1) {
            Write-Warning "classpath 里 $($group.Name) 有 $($group.Count) 个版本，只用最新的 $($newest.Name)"
        }
        $kept += $newest
    }
    return $kept
}

function Get-LatestFileUtc([string]$DirPath) {
    if (-not (Test-Path -LiteralPath $DirPath -PathType Container)) {
        return [datetime]::MinValue
    }
    $latest = Get-ChildItem -LiteralPath $DirPath -Recurse -File -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTimeUtc -Descending |
        Select-Object -First 1
    if ($latest) { return $latest.LastWriteTimeUtc }
    return [datetime]::MinValue
}

# 构建产物指纹：路径 + 文件内容 hash。mtime 会被 Kotlin 重编译 / robocopy 回传刷新，
# 即使字节码一模一样也会触发假重启；这里按内容判断。用 (size, mtime) 做一级缓存，
# 避免每 3 秒把几百 MB 产物重读一遍。
$script:BuildSignatureCache = @{}

function Get-BuildSignature {
    $paths = @($appClasses, $appResources, $coreClasses, $coreResources, $coreLibs, $sdkClasses, $sdkLibs, $nativeDir, $classpathFile)
    $parts = [Collections.Generic.List[string]]::new()
    $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)

    foreach ($p in $paths) {
        if (-not (Test-Path -LiteralPath $p)) { continue }
        $files = if ((Get-Item -LiteralPath $p) -is [IO.FileInfo]) {
            @(Get-Item -LiteralPath $p)
        } else {
            @(Get-ChildItem -LiteralPath $p -Recurse -File -ErrorAction SilentlyContinue)
        }
        foreach ($f in $files) {
            $full = $f.FullName
            [void]$seen.Add($full)
            $stamp = "$($f.Length)|$($f.LastWriteTimeUtc.Ticks)"
            $cached = $script:BuildSignatureCache[$full]
            if ($cached -and $cached.Stamp -eq $stamp) {
                $hash = $cached.Hash
            } else {
                $sha = [Security.Cryptography.SHA256]::Create()
                try {
                    $fs = [IO.File]::Open($full, [IO.FileMode]::Open, [IO.FileAccess]::Read, ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
                    try { $hash = [Convert]::ToHexString($sha.ComputeHash($fs)) } finally { $fs.Dispose() }
                } catch {
                    # 回传过程中文件可能正被重写；交给调用方的两轮防抖兜底。
                    $hash = "ERR:$stamp"
                } finally { $sha.Dispose() }
                $script:BuildSignatureCache[$full] = [pscustomobject]@{ Stamp = $stamp; Hash = $hash }
            }
            $parts.Add("$full|$hash")
        }
    }

    foreach ($old in @($script:BuildSignatureCache.Keys)) {
        if (-not $seen.Contains($old)) { [void]$script:BuildSignatureCache.Remove($old) }
    }

    $shaAll = [Security.Cryptography.SHA256]::Create()
    try {
        return [Convert]::ToHexString($shaAll.ComputeHash([Text.Encoding]::UTF8.GetBytes((($parts | Sort-Object) -join "`n"))))
    } finally { $shaAll.Dispose() }
}

# 判定一个 JVM 目录是不是 Semeru OpenJ9（release 的 IMPLEMENTOR 或 MODULES 都能认）。
function Test-OpenJ9Home([string]$HomeDir) {
    $release = Join-Path $HomeDir 'release'
    if (-not (Test-Path -LiteralPath $release -PathType Leaf)) { return $false }
    $text = [IO.File]::ReadAllText($release)
    return $text.Contains('IMPLEMENTOR="IBM Corporation"') -or $text.Contains('openj9.jvm')
}

# 选择 Windows JVM：显式 -OpenJ9 时才用 Semeru OpenJ9；默认使用 release 同款 jlink 精简 JBR（JDK 25），
# 最后回退完整 .jbr / E:\java / JAVA_HOME / PATH。
function Get-WindowsJvm([string]$ExeName) {
    if ($OpenJ9) {
        $openJ9Exe = Join-Path $openJ9Root "bin\$ExeName"
        if ((Test-Path -LiteralPath $openJ9Exe -PathType Leaf) -and (Test-OpenJ9Home $openJ9Root)) {
            $script:usingOpenJ9 = $true
            return $openJ9Exe
        }
    }
    $script:usingOpenJ9 = $false

    $trimmedRoots = @(
        (Join-Path $root 'app\build\compose\binaries\main\app\CPPlayer\runtime'),
        (Join-Path $root '.jbr\windows-x64-runtime')
    )
    foreach ($tr in $trimmedRoots) {
        if (-not (Test-Path -LiteralPath (Join-Path $tr 'lib\modules') -PathType Leaf)) { continue }
        if (-not (Test-Path -LiteralPath (Join-Path $tr 'bin\server\jvm.dll') -PathType Leaf)) { continue }
        # jlink --strip-native-commands 不产出 java.exe/javaw.exe；用同版本完整 JBR 的启动器补齐。
        foreach ($n in @('java.exe', 'javaw.exe')) {
            $dst = Join-Path $tr "bin\$n"
            if (Test-Path -LiteralPath $dst -PathType Leaf) { continue }
            $src = Join-Path $fullJbr "bin\$n"
            if (Test-Path -LiteralPath $src -PathType Leaf) {
                Copy-Item -LiteralPath $src -Destination $dst -Force
            }
        }
        $candidate = Join-Path $tr "bin\$ExeName"
        if (Test-Path -LiteralPath $candidate -PathType Leaf) { return $candidate }
    }

    $candidates = @(
        (Join-Path $fullJbr "bin\$ExeName"),
        "E:\java\bin\$ExeName"
    )
    if ($env:JAVA_HOME) {
        $candidates += (Join-Path $env:JAVA_HOME "bin\$ExeName")
    }
    $found = $candidates | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
    if (-not $found) {
        $cmd = Get-Command $ExeName -ErrorAction SilentlyContinue
        if ($cmd) { $found = $cmd.Source }
    }
    if (-not $found) {
        Show-ErrorAndExit "未找到可用的 Windows JVM（已检查 .openj9\windows-x64、精简 JBR、.jbr\windows-x64、E:\java、JAVA_HOME 与 PATH）。"
    }
    if ($Console) {
        Write-Warning '未找到 OpenJ9 / jlink 精简 JBR，已回退完整 JVM。'
    }
    return $found
}

# 把当前编译产物与原生 DLL 快照到隔离目录，返回快照路径（内含 jvm.args）。
# 快照免疫 AI 后续重编译引起的 NoClassDefFoundError，关闭时彻底清理。
function New-AppSnapshot {
    $stage = Join-Path $env:TEMP ("cpplayer-live-" + [Guid]::NewGuid().ToString('N').Substring(0, 8))
    New-Item -ItemType Directory -Path $stage -Force | Out-Null
    $cpEntries = [Collections.Generic.List[string]]::new()

    $stageAppClasses = Join-Path $stage 'app-classes'
    Copy-Item -LiteralPath $appClasses -Destination $stageAppClasses -Recurse -Force
    $cpEntries.Add($stageAppClasses)

    if (Test-Path -LiteralPath $appResources) {
        $stageAppRes = Join-Path $stage 'app-resources'
        Copy-Item -LiteralPath $appResources -Destination $stageAppRes -Recurse -Force
        $cpEntries.Add($stageAppRes)
    }

    # core / provider-sdk-kmp：若 classes 比 libs/*.jar 更新（如单跑了 :core:compileKotlinDesktop），优先用最新 classes+resources
    $coreJars = if (Test-Path -LiteralPath $coreLibs) {
        Resolve-JarsNewestPerModule @(Get-ChildItem -LiteralPath $coreLibs -Filter '*.jar' | Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$' })
    } else { @() }
    $coreJarTime = if ($coreJars.Count -gt 0) { ($coreJars | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1).LastWriteTimeUtc } else { [datetime]::MinValue }
    $coreClassesTime = Get-LatestFileUtc $coreClasses

    if ($coreJars.Count -gt 0 -and ($coreJarTime -ge $coreClassesTime)) {
        foreach ($j in $coreJars) {
            $dest = Join-Path $stage $j.Name
            Copy-Item -LiteralPath $j.FullName -Destination $dest -Force
            $cpEntries.Add($dest)
        }
    } elseif (Test-Path -LiteralPath $coreClasses) {
        $stageCoreClasses = Join-Path $stage 'core-classes'
        Copy-Item -LiteralPath $coreClasses -Destination $stageCoreClasses -Recurse -Force
        $cpEntries.Add($stageCoreClasses)
        if (Test-Path -LiteralPath $coreResources) {
            $stageCoreRes = Join-Path $stage 'core-resources'
            Copy-Item -LiteralPath $coreResources -Destination $stageCoreRes -Recurse -Force
            $cpEntries.Add($stageCoreRes)
        }
    }

    $sdkJars = if (Test-Path -LiteralPath $sdkLibs) {
        Resolve-JarsNewestPerModule @(Get-ChildItem -LiteralPath $sdkLibs -Filter '*.jar' | Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$' })
    } else { @() }
    $sdkJarTime = if ($sdkJars.Count -gt 0) { ($sdkJars | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1).LastWriteTimeUtc } else { [datetime]::MinValue }
    $sdkClassesTime = Get-LatestFileUtc $sdkClasses

    if ($sdkJars.Count -gt 0 -and ($sdkJarTime -ge $sdkClassesTime)) {
        foreach ($j in $sdkJars) {
            $dest = Join-Path $stage $j.Name
            Copy-Item -LiteralPath $j.FullName -Destination $dest -Force
            $cpEntries.Add($dest)
        }
    } elseif (Test-Path -LiteralPath $sdkClasses) {
        $stageSdkClasses = Join-Path $stage 'sdk-classes'
        Copy-Item -LiteralPath $sdkClasses -Destination $stageSdkClasses -Recurse -Force
        $cpEntries.Add($stageSdkClasses)
    }

    # 第三方依赖（排除本地模块 build 产物，保留从 WSL2 缓存同步过来的 app\build\wsl-deps\）
    $localBuildRoot = ([IO.Path]::GetFullPath($root)).ToLowerInvariant()
    foreach ($line in (Get-Content -LiteralPath $classpathFile -Encoding UTF8)) {
        $trimmed = $line.Trim()
        if (-not $trimmed) { continue }
        $lower = $trimmed.ToLowerInvariant()
        if ($lower.StartsWith($localBuildRoot) -and ($lower -match '\\build\\') -and ($lower -notmatch '\\app\\build\\wsl-deps\\')) {
            continue
        }
        if (Test-Path -LiteralPath $trimmed) {
            $cpEntries.Add($trimmed)
        }
    }

    # 复制 FlickEngine 原生库到快照根目录（DesktopHiResEngine 直接按 user.dir 找到并加载）
    if (Test-Path -LiteralPath $nativeDir) {
        Get-ChildItem -LiteralPath $nativeDir -Filter '*.dll' | ForEach-Object {
            Copy-Item -LiteralPath $_.FullName -Destination (Join-Path $stage $_.Name) -Force
        }
    }

    $cpJoined = ($cpEntries -join ';').Replace('\', '\\').Replace('"', '\"')
    $argFile = Join-Path $stage 'jvm.args'
    # OpenJ9 不认 HotSpot 的 -XX GC 参数；-Xmn 必须小于 -Xms64m（否则 JVMJ9GC019E）。
    $gcArgs = if ($script:usingOpenJ9) {
        @('-Xgcpolicy:gencon', '-Xgc:concurrentScavenge', '-Xtune:virtualized', '-Xsoftmx:96m', '-Xmn16m')
    } else {
        @(
            '-XX:+UnlockExperimentalVMOptions',
            '-XX:+UseShenandoahGC',
            '-XX:ShenandoahGCMode=generational',
            '-XX:+ShenandoahUncommit',
            '-XX:ShenandoahUncommitDelay=30000',
            '-XX:+UseStringDeduplication',
            '-XX:+UseCompactObjectHeaders'
        )
    }
    $heapArgs = if ($script:usingOpenJ9) { @('-Xms32m', '-Xmx128m') } else { @('-Xms64m', '-Xmx256m') }
    # 接管日志时把 JVM 标准流钉成 UTF-8：中文 Windows 上 JVM 默认按 936(GBK) 输出，
    # 而原生库（Rust）固定写 UTF-8，混在一起无论按哪边解码，窗口里总有一半是乱码。
    $encodingArgs = if ($captureLog) { @('-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8') } else { @() }
    $jvmArgsLines = $heapArgs + @('-Xss512k') + $gcArgs + $encodingArgs + @(
        '--enable-native-access=ALL-UNNAMED',
        '-Dcp.player.releaseChannel=debug',
        '-Dcp.player.isDesktopRun=true',
        '-Dcp.player.forceExitOnClose=true',
        "-Dcp.player.versionName=$script:versionName",
        "-Dcp.player.versionCode=$script:versionCode",
        "-Dcp.player.gitSha=$script:gitSha",
        '-cp',
        "`"$cpJoined`"",
        'cp.player.app.MainKt'
    )
    if ($Console) {
        $vendor = if ($script:usingOpenJ9) { 'OpenJ9' } else { 'HotSpot/JBR' }
        Write-Host "[launch] JVM 运行时 = $vendor ($javaExe)" -ForegroundColor Cyan
    }
    [IO.File]::WriteAllText($argFile, ($jvmArgsLines -join [Environment]::NewLine), [Text.UTF8Encoding]::new($false))
    return $stage
}

function Stop-AppProcess([System.Diagnostics.Process]$Proc) {
    if ($Proc.HasExited) { return }
    try { $Proc.CloseMainWindow() | Out-Null } catch {}
    if (-not $Proc.WaitForExit(5000)) {
        try { $Proc.Kill() } catch {}
        try { $Proc.WaitForExit(2000) } catch {}
    }
}

# --- 软件日志接管 ---------------------------------------------------------
# javaw.exe 是 GUI 子系统程序、没有控制台，System.out / System.err 默认**直接被丢弃**
#（java.util.logging 的 ConsoleHandler 也走 stderr），所以快捷方式那个窗口里看不到任何
# 软件输出。这里把两路显式重定向成管道，用 ReadLineAsync 增量读取（非阻塞，不干扰
# 下面的编译产物轮询），逐行回显到本窗口并同时落盘到 logs\desktop-last-build.log。

function Open-AppLog {
    try {
        $dir = Split-Path -Parent $logFile
        if (-not (Test-Path -LiteralPath $dir -PathType Container)) {
            New-Item -ItemType Directory -Path $dir -Force | Out-Null
        }
        $script:LogWriter = [IO.StreamWriter]::new($logFile, $false, [Text.UTF8Encoding]::new($false))
        $script:LogWriter.AutoFlush = $true
    } catch {
        $script:LogWriter = $null
        Write-Warning "无法写日志文件 ${logFile}：$($_.Exception.Message)"
    }
}

function Write-AppLogHeader([string]$Text) {
    if ($script:LogWriter) {
        try { $script:LogWriter.WriteLine($Text) } catch {}
    }
    Write-Host $Text -ForegroundColor Cyan
}

function Start-AppLogCapture([System.Diagnostics.Process]$Proc) {
    $script:LogStreams = @(
        [pscustomobject]@{ Name = 'out'; Reader = $Proc.StandardOutput; Task = $Proc.StandardOutput.ReadLineAsync(); IsErr = $false }
        [pscustomobject]@{ Name = 'err'; Reader = $Proc.StandardError; Task = $Proc.StandardError.ReadLineAsync(); IsErr = $true }
    )
}

function Write-AppLogLine([string]$Line, [bool]$IsErr) {
    if ($script:LogWriter) {
        try { $script:LogWriter.WriteLine($Line) } catch {}
    }
    if ($IsErr) { Write-Host $Line -ForegroundColor DarkYellow } else { Write-Host $Line }
}

# 一帧最多取 $Budget 行，日志瞬间暴冲时不让窗口卡死；剩下的下一帧继续。
function Read-AppLogPending([int]$Budget = 200) {
    foreach ($s in $script:LogStreams) {
        while ($Budget -gt 0 -and $s.Task -and $s.Task.IsCompleted) {
            $line = $null
            try { $line = $s.Task.Result } catch { $line = $null }
            if ($null -eq $line) { $s.Task = $null; break }   # 流已 EOF
            Write-AppLogLine $line $s.IsErr
            $Budget--
            try { $s.Task = $s.Reader.ReadLineAsync() } catch { $s.Task = $null }
        }
    }
}

# 进程退出 / 重启前把管道里剩下的抽干，避免最后几行（多半是崩溃栈）丢掉。
function Complete-AppLogCapture {
    for ($i = 0; $i -lt 60; $i++) {
        $inflight = @($script:LogStreams | Where-Object { $null -ne $_.Task })
        if ($inflight.Count -eq 0) { break }
        if (-not ($inflight | Where-Object { -not $_.Task.IsCompleted })) {
            Read-AppLogPending 2000
            if (-not ($script:LogStreams | Where-Object { $null -ne $_.Task })) { break }
            continue
        }
        Read-AppLogPending 2000
        Start-Sleep -Milliseconds 100
    }
}

if (-not (Test-Path -LiteralPath $appClasses) -or (-not (Get-ChildItem -LiteralPath $appClasses -Recurse -File -ErrorAction SilentlyContinue | Select-Object -First 1))) {
    Show-ErrorAndExit "未找到上次编译产物：$appClasses`n请先执行 pwsh -File scripts/wsl-gradle.ps1 :app:compileKotlinDesktop :app:desktopProcessResources :core:compileKotlinDesktop"
}

# 正常经 scripts/wsl-gradle.ps1 编译后，Windows 侧已带回 processedResources 与 desktop-runtime-classpath.txt，
# 无需在 Windows 侧启动 Gradle 或 Kotlin 编译器。仅在显式 -RefreshClasspath 或缺少清单/资源时补齐。
$missingCp = -not (Test-Path -LiteralPath $classpathFile -PathType Leaf)
$missingRes = (-not (Test-Path -LiteralPath $appResources -PathType Container)) -or (-not (Get-ChildItem -LiteralPath $appResources -Recurse -File -ErrorAction SilentlyContinue | Select-Object -First 1))
if ($RefreshClasspath -or $missingCp -or $missingRes) {
    $fallbackTasks = [Collections.Generic.List[string]]::new()
    if ($RefreshClasspath -or $missingCp) { $fallbackTasks.Add(':app:writeDesktopRuntimeClasspath') }
    if ($RefreshClasspath -or $missingRes) {
        $fallbackTasks.Add(':app:desktopProcessResources')
        $fallbackTasks.Add(':core:desktopProcessResources')
    }
    $gradlew = Join-Path $root 'gradlew.bat'
    & $gradlew @fallbackTasks '--no-daemon' '--console=plain' | Out-Null
    if ($LASTEXITCODE -ne 0) {
        Show-ErrorAndExit "刷新桌面运行时 classpath / 资源失败（退出码 $LASTEXITCODE）。"
    }
}

$exeName = if ($Console) { 'java.exe' } else { 'javaw.exe' }
$javaExe = Get-WindowsJvm $exeName

# 读取版本元数据，保持与 Gradle run 家族一致
$versionName = '0.0.0'
$versionCode = 0
$gradleProps = Join-Path $root 'gradle.properties'
if (Test-Path -LiteralPath $gradleProps) {
    $m = Select-String -LiteralPath $gradleProps -Pattern '^app\.versionName=(.+)$' | Select-Object -First 1
    if ($m) {
        $versionName = $m.Matches[0].Groups[1].Value.Trim()
        if ($versionName -match '^(\d+)\.(\d+)\.(\d+)') {
            $versionCode = [int]$Matches[1] * 1000000 + [int]$Matches[2] * 1000 + [int]$Matches[3]
        }
    }
}
$gitSha = 'unknown'
try {
    $shaOut = (& git -C $root rev-parse --short HEAD 2>$null)
    if ($LASTEXITCODE -eq 0 -and $shaOut) { $gitSha = $shaOut.Trim() }
} catch {}

$signature = Get-BuildSignature

# -Console 用 java.exe（控制台子系统），输出本来就落在这个窗口里，不再重复接管；
# 默认的 javaw 模式没有控制台，必须显式重定向才看得到日志。
$captureLog = (-not $Console) -and (-not $NoLog)
if ($captureLog) { Open-AppLog }
$firstRun = $true

while ($true) {
    $stage = $null
    $proc = $null
    $restart = $false
    try {
        if (-not $firstRun -and $captureLog) {
            Write-AppLogHeader ''
            Write-AppLogHeader "# $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') 检测到新编译，重启 CPPlayer"
        }
        $stage = New-AppSnapshot
        $argFile = Join-Path $stage 'jvm.args'
        $psi = [System.Diagnostics.ProcessStartInfo]::new()
        $psi.FileName = $javaExe
        $psi.Arguments = "@`"$argFile`""
        $psi.WorkingDirectory = $stage
        $psi.UseShellExecute = $false
        if ($captureLog) {
            $psi.RedirectStandardOutput = $true
            $psi.RedirectStandardError = $true
            # JVM 按 UTF-8 写标准流；不显式指定会退回 Console.OutputEncoding（简体中文机器上是 936），
            # 中文日志行会变成 æ‰¬å£°å™? 这种 mojibake。
            $psi.StandardOutputEncoding = [Text.UTF8Encoding]::new($false)
            $psi.StandardErrorEncoding = [Text.UTF8Encoding]::new($false)
        }
        $proc = [System.Diagnostics.Process]::new()
        $proc.StartInfo = $psi
        if (-not $proc.Start()) { throw "无法启动 JVM：$javaExe" }
        if ($captureLog) {
            Start-AppLogCapture $proc
            if ($firstRun) {
                Write-AppLogHeader "# $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') CPPlayer $versionName ($gitSha) JVM=$javaExe"
                Write-AppLogHeader "# 软件日志实时回显在本窗口，同时写入 $logFile"
            }
        }

        # 日志泵频率固定 150ms（与 $PollSeconds 解耦：日志要跟手，产物指纹检查不必那么勤）。
        $pumpMs = 150
        $sinceCheck = 0.0
        while (-not $proc.HasExited) {
            Start-Sleep -Milliseconds $pumpMs
            if ($captureLog) { Read-AppLogPending }
            $sinceCheck += $pumpMs / 1000.0
            if ($sinceCheck -lt $PollSeconds) { continue }
            $sinceCheck = 0.0

            $current = Get-BuildSignature
            if ($current -eq $signature) { continue }

            # 防抖：重新编译是逐个文件落盘的，等一个轮询周期再确认已稳定。
            Start-Sleep -Seconds $PollSeconds
            if ($captureLog) { Read-AppLogPending }
            $confirmed = Get-BuildSignature
            if ($confirmed -ne $current -or $confirmed -eq $signature) { continue }

            if ($Console) { Write-Host "[watch] 检测到新编译，重启 CPPlayer ..." -ForegroundColor Yellow }
            $signature = $confirmed
            $restart = $true
            Stop-AppProcess $proc
            break
        }
    } finally {
        if ($captureLog) { Complete-AppLogCapture }
        if ($proc) {
            $alive = $false
            try { $alive = -not $proc.HasExited } catch { $alive = $false }
            if ($alive) { try { $proc.Kill() } catch {} }
        }
        if ($stage -and (Test-Path -LiteralPath $stage)) {
            Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue
        }
    }
    $firstRun = $false
    if (-not $restart) { break }
}

if ($script:LogWriter) {
    try {
        $script:LogWriter.WriteLine("# $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') CPPlayer 已退出")
        $script:LogWriter.Dispose()
    } catch {}
    $script:LogWriter = $null
    Write-Host "[log] 本次软件日志已写入 $logFile" -ForegroundColor Cyan
}

