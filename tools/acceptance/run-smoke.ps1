#requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$SourceDir,
    [Parameter(Mandatory)][string]$OutputDir,
    [Parameter(Mandatory)][string]$EdgePath,
    [Parameter(Mandatory)][ValidateRange(1024, 65535)][int]$ApplicationPort,
    [Parameter(Mandatory)][ValidateRange(1024, 65535)][int]$GatewayPort,
    [string]$BackendJar
)

$ErrorActionPreference = 'Stop'
$children = [Collections.Generic.List[object]]::new()
$listenersProof = [Collections.Generic.List[object]]::new()
$processProof = [Collections.Generic.List[object]]::new()
$clock = [Diagnostics.Stopwatch]::StartNew()
$phase = 'preflight'
$runDir = $null
$failure = $null
$cleanupFailures = [Collections.Generic.List[string]]::new()
$exitCode = 1

function Require-Condition([bool]$Condition, [string]$ErrorCode) {
    if (-not $Condition) {
        throw [InvalidOperationException]::new($ErrorCode)
    }
}

function Test-Within([string]$Path, [string]$Directory) {
    $comparison = [StringComparison]::OrdinalIgnoreCase
    return $Path.Equals($Directory, $comparison) -or
        $Path.StartsWith($Directory.TrimEnd([char]92, [char]47) + [IO.Path]::DirectorySeparatorChar, $comparison)
}

function Start-Owned([string]$Name, [string]$Executable, [string[]]$Arguments, [hashtable]$Variables = @{}) {
    $start = [Diagnostics.ProcessStartInfo]::new()
    $start.FileName = $Executable
    $start.WorkingDirectory = $runDir
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    foreach ($argument in $Arguments) { $start.ArgumentList.Add($argument) }
    foreach ($key in @($start.Environment.Keys)) {
        if ($key -match '^(SPRING_|CLOUDOPS_|VITE_|JAVA_TOOL_OPTIONS$|JDK_JAVA_OPTIONS$|_JAVA_OPTIONS$|NODE_OPTIONS$|CLASSPATH$)') {
            [void]$start.Environment.Remove($key)
        }
    }
    foreach ($key in $Variables.Keys) { $start.Environment[$key] = $Variables[$key] }
    $process = [Diagnostics.Process]::Start($start)
    $owned = [pscustomobject]@{ Name = $Name; Process = $process; Out = $null; Err = $null }
    $children.Add($owned)
    $owned.Out = $process.StandardOutput.ReadToEndAsync()
    $owned.Err = $process.StandardError.ReadToEndAsync()
    return $owned
}

function Write-SafeChildStatus($Owned) {
    $lines = @()
    foreach ($task in @($Owned.Out, $Owned.Err)) {
        if ($null -ne $task -and $task.IsCompletedSuccessfully) {
            $lines += $task.Result -split '\r?\n' | Where-Object {
                $_ -cmatch '^(?:A(?:0[1-9]|10) (?:PASS|FAIL|NOT_RUN)|SMOKE_[A-Z_]+(?: [a-zA-Z0-9_-]+){0,3})$'
            }
        }
    }
    $path = Join-Path $runDir ($Owned.Name + '-status.txt')
    [IO.File]::WriteAllLines($path, [string[]]$lines)
}

function Wait-Child($Owned, [int]$TimeoutSeconds) {
    $limit = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    while (-not $Owned.Process.HasExited -and [DateTime]::UtcNow -lt $limit) {
        Start-Sleep -Milliseconds 100
    }
    Require-Condition $Owned.Process.HasExited ($Owned.Name + '-timeout')
    Write-SafeChildStatus $Owned
    Require-Condition ($Owned.Process.ExitCode -eq 0) ($Owned.Name + '-nonzero-exit')
}

function Require-PortFree([int]$Port) {
    $listeners = @(Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)
    Require-Condition ($listeners.Count -eq 0) 'selected-port-already-in-use'
}

function Wait-Listener($Owned, [int]$Port, [string]$MarkerFile) {
    $limit = [DateTime]::UtcNow.AddSeconds(45)
    do {
        Require-Condition (-not $Owned.Process.HasExited) ($Owned.Name + '-exited-before-ready')
        $listeners = @(Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)
        if ($listeners.Count -gt 0) {
            $ownedListener = $listeners.Count -eq 1 -and $listeners[0].OwningProcess -eq $Owned.Process.Id -and
                $listeners[0].LocalAddress -eq '127.0.0.1'
            if (-not $ownedListener) {
                foreach ($listener in $listeners) {
                    $listenersProof.Add([pscustomobject]@{name = $Owned.Name; address = $listener.LocalAddress;
                        port = $Port; pid = $listener.OwningProcess; expectedPid = $Owned.Process.Id; accepted = $false})
                }
                throw [InvalidOperationException]::new('unexpected-listener-ownership')
            }
            if (-not $MarkerFile -or (Test-Path -LiteralPath $MarkerFile -PathType Leaf)) {
                $listenersProof.Add([pscustomobject]@{
                    name = $Owned.Name; address = '127.0.0.1'; port = $Port; pid = $Owned.Process.Id; accepted = $true
                })
                return
            }
        }
        Start-Sleep -Milliseconds 250
    } while ([DateTime]::UtcNow -lt $limit)
    throw [InvalidOperationException]::new($Owned.Name + '-listener-timeout')
}

function Assert-DemoHttp([string]$Origin) {
    $handler = [Net.Http.HttpClientHandler]::new()
    $handler.UseProxy = $false
    $handler.AllowAutoRedirect = $false
    $client = [Net.Http.HttpClient]::new($handler)
    $client.Timeout = [TimeSpan]::FromSeconds(5)
    try {
        $html = $client.GetAsync($Origin + '/').GetAwaiter().GetResult()
        $unauth = $client.GetAsync($Origin + '/api/v1/auth/me').GetAwaiter().GetResult()
        try {
            Require-Condition ([int]$html.StatusCode -eq 200 -and [int]$unauth.StatusCode -eq 401) 'gateway-readiness-http'
            $page = $html.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            $body = $unauth.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
            Require-Condition ($page -match 'id="root"' -and $body.code -ceq 'AUTHENTICATION_REQUIRED') 'gateway-readiness-contract'
        } finally {
            $html.Dispose()
            $unauth.Dispose()
        }
    } finally {
        $client.Dispose()
    }
}

try {
    Require-Condition ($ApplicationPort -ne $GatewayPort) 'application-and-gateway-port-must-differ'
    $source = (Resolve-Path -LiteralPath $SourceDir).Path
    $repository = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).Path
    Require-Condition (-not (Test-Within $source $repository)) 'independent-source-directory-required'
    $outputRoot = [IO.Path]::GetFullPath($OutputDir)
    Require-Condition (-not (Test-Within $outputRoot $repository) -and -not (Test-Within $outputRoot $source)) 'external-output-directory-required'
    for ($ancestor = $outputRoot; $ancestor; $ancestor = [IO.Path]::GetDirectoryName($ancestor)) {
        if (Test-Path -LiteralPath $ancestor) {
            $attrs = (Get-Item -LiteralPath $ancestor -Force).Attributes
            Require-Condition (-not ($attrs -band [IO.FileAttributes]::ReparsePoint)) 'output-directory-reparse-point'
        }
    }
    $edge = (Resolve-Path -LiteralPath $EdgePath).Path
    Require-Condition ((Test-Path -LiteralPath $edge -PathType Leaf) -and [IO.Path]::GetFileName($edge) -ieq 'msedge.exe') 'edge-executable-required'
    $javaLauncher = (Get-Command java.exe -CommandType Application).Source
    $node = (Get-Command node.exe -CommandType Application).Source
    $dist = Join-Path $source 'frontend/dist'
    Require-Condition (Test-Path -LiteralPath (Join-Path $dist 'index.html') -PathType Leaf) 'frontend-production-build-missing'
    if (-not $BackendJar) { $BackendJar = Join-Path $source 'target/cloudops-hub-0.0.1-SNAPSHOT.jar' }
    $jar = (Resolve-Path -LiteralPath $BackendJar).Path
    Require-Condition (Test-Within $jar $source) 'backend-jar-must-belong-to-source-copy'

    $database = @{}
    foreach ($key in 'URL', 'USER', 'PASSWORD', 'SERVER_UUID', 'DATADIR') {
        $name = 'CLOUDOPS_SMOKE_DB_' + $key
        $value = [Environment]::GetEnvironmentVariable($name, 'Process')
        Require-Condition (-not [string]::IsNullOrWhiteSpace($value)) ('missing-' + $name)
        $database[$name] = $value
    }
    $url = [regex]::Match($database.CLOUDOPS_SMOKE_DB_URL,
        '^jdbc:mysql://127\.0\.0\.1:([1-9][0-9]{0,4})/(cloudops_day21_e2e_[a-f0-9]{8,16})$')
    Require-Condition ($url.Success -and [int]$url.Groups[1].Value -le 65535) 'dedicated-loopback-database-url-required'
    $migration = @{}
    foreach ($key in 'USER', 'PASSWORD') {
        $name = 'CLOUDOPS_SMOKE_FLYWAY_' + $key
        $value = [Environment]::GetEnvironmentVariable($name, 'Process')
        Require-Condition (-not [string]::IsNullOrWhiteSpace($value)) ('missing-' + $name)
        $migration[$name] = $value
    }
    Require-Condition ($database.CLOUDOPS_SMOKE_DB_USER -cne $migration.CLOUDOPS_SMOKE_FLYWAY_USER) 'runtime-and-flyway-users-must-differ'
    Require-PortFree $ApplicationPort
    Require-PortFree $GatewayPort

    $runId = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(6)).ToLowerInvariant()
    $runDir = Join-Path $outputRoot ('smoke-' + $runId)
    New-Item -ItemType Directory -Path $runDir | Out-Null
    Write-Host ('Smoke report directory ' + $runDir)
    $phase = 'prepare-artifacts'
    $javaVersion = Start-Owned 'java-version' $javaLauncher @('-XshowSettings:properties', '-version')
    Wait-Child $javaVersion 10
    $javaInfo = $javaVersion.Err.GetAwaiter().GetResult()
    Require-Condition ($javaInfo -match '(?:java|openjdk) version "17[."]') 'jdk17-required'
    $jdkMatch = [regex]::Match($javaInfo, '(?m)^\s*java\.home\s*=\s*([^\r\n]+)')
    Require-Condition $jdkMatch.Success 'java-home-unavailable'
    # Windows javapath can spawn a second process. Bind service ownership to the actual JVM.
    $jdkHome = $jdkMatch.Groups[1].Value.Trim()
    $java = Join-Path $jdkHome 'bin/java.exe'
    $javac = Join-Path $jdkHome 'bin/javac.exe'
    Require-Condition ((Test-Path -LiteralPath $java -PathType Leaf) -and
        (Test-Path -LiteralPath $javac -PathType Leaf)) 'jdk-binaries-unavailable'
    $nodeVersion = Start-Owned 'node-version' $node @('--version')
    Wait-Child $nodeVersion 10
    $nodeText = $nodeVersion.Out.GetAwaiter().GetResult().Trim()
    Require-Condition ($nodeText -match '^v[0-9]+\.[0-9]+\.[0-9]+$' -and
        [version]($nodeText.Substring(1)) -ge [version]'22.12.0') 'node22-12-or-newer-required'
    $unpacked = Join-Path $runDir 'boot'
    $compiled = Join-Path $runDir 'fixture-classes'
    New-Item -ItemType Directory -Path $compiled | Out-Null
    [IO.Compression.ZipFile]::ExtractToDirectory($jar, $unpacked)
    $jarClasses = Join-Path $unpacked 'BOOT-INF/classes'
    $jarLibraries = Join-Path $unpacked 'BOOT-INF/lib'
    Require-Condition ((Test-Path -LiteralPath $jarClasses -PathType Container) -and
        (Test-Path -LiteralPath $jarLibraries -PathType Container)) 'spring-boot-executable-jar-required'
    $classPath = $jarClasses + [IO.Path]::PathSeparator + (Join-Path $jarLibraries '*')
    $javaPath = $compiled + [IO.Path]::PathSeparator + $classPath
    $compiler = Start-Owned 'javac' $javac @('--release', '17', '-encoding', 'UTF-8',
        '-cp', $classPath, '-d', $compiled, (Join-Path $PSScriptRoot 'SeedSmokeFixtures.java'))
    Wait-Child $compiler 45

    $login = @{}
    foreach ($letter in 'A', 'B') {
        $login['CLOUDOPS_SMOKE_LOGIN_' + $letter] =
            [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24)).ToLowerInvariant()
    }
    $fixture = Join-Path $runDir 'fixture.json'
    $ready = Join-Path $runDir 'server-ready.txt'
    $database.CLOUDOPS_SMOKE_RUN_ID = $runId
    $phase = 'seed'
    $seedEnv = $database + $migration + $login + @{ CLOUDOPS_SMOKE_FIXTURE_FILE = $fixture }
    $seed = Start-Owned 'seed' $java @('-Dfile.encoding=UTF-8', '-cp', $javaPath, 'SeedSmokeFixtures', 'seed') $seedEnv
    Wait-Child $seed 90
    Require-Condition (Test-Path -LiteralPath $fixture -PathType Leaf) 'fixture-manifest-missing'

    $phase = 'start-owned-services'
    Require-PortFree $ApplicationPort
    Require-PortFree $GatewayPort
    $applicationEnv = $database + @{ CLOUDOPS_SMOKE_APP_PORT = [string]$ApplicationPort; CLOUDOPS_SMOKE_READY_FILE = $ready }
    $app = Start-Owned 'application' $java @('-Dfile.encoding=UTF-8', '-cp', $javaPath, 'SeedSmokeFixtures', 'serve') $applicationEnv
    Wait-Listener $app $ApplicationPort $ready
    $gateway = Start-Owned 'gateway' $node @((Join-Path $PSScriptRoot 'acceptance-gateway.mjs'), $dist,
        [string]$ApplicationPort, [string]$GatewayPort)
    Wait-Listener $gateway $GatewayPort
    $origin = 'http://127.0.0.1:' + $GatewayPort
    Assert-DemoHttp $origin

    $phase = 'browser-scenarios'
    $browser = Start-Owned 'browser' $node @((Join-Path $PSScriptRoot 'browser-smoke.mjs'), $edge, $origin, $fixture, $runDir) $login
    Wait-Child $browser 600
    $smoke = Get-Content -LiteralPath (Join-Path $runDir 'smoke-result.json') -Raw | ConvertFrom-Json
    $ids = @(1..10 | ForEach-Object { 'A{0:00}' -f $_ })
    $scenarios = @($smoke.scenarios.PSObject.Properties)
    Require-Condition ($smoke.passed -eq $true -and $scenarios.Count -eq 10) 'incomplete-browser-report'
    foreach ($id in $ids) {
        Require-Condition ($smoke.scenarios.$id.status -ceq 'PASS') 'required-scenario-not-passed'
    }
    $phase = 'complete'
    $exitCode = 0
} catch {
    $failure = if ($_.Exception -is [InvalidOperationException] -and $_.Exception.Message -cmatch '^[a-zA-Z0-9-]+$') {
        $_.Exception.Message
    } else {
        $_.Exception.GetType().Name
    }
    [Console]::Error.WriteLine('Smoke failed during ' + $phase + ' (' + $failure + ')')
} finally {
    for ($index = $children.Count - 1; $index -ge 0; $index--) {
        $owned = $children[$index]
        $wasRunning = $null
        $processExit = $null
        $cleaned = $false
        try {
            $wasRunning = -not $owned.Process.HasExited
            if ($wasRunning) { $owned.Process.Kill($true) }
            Require-Condition ($owned.Process.WaitForExit(8000)) 'owned-process-did-not-exit'
            $processExit = $owned.Process.ExitCode
            $cleaned = $true
            Write-SafeChildStatus $owned
        } catch {
            $cleanupFailures.Add($owned.Name)
            $exitCode = 1
        } finally {
            $processProof.Add([pscustomobject]@{ name = $owned.Name; pid = $owned.Process.Id;
                stoppedByRunner = $wasRunning; exited = $cleaned; exitCode = $processExit })
            $owned.Process.Dispose()
        }
    }
    if ($runDir -and (Test-Path -LiteralPath $runDir -PathType Container)) {
        [pscustomobject]@{ passed = ($exitCode -eq 0); exitCode = $exitCode; phase = $phase;
            failure = $failure; elapsedMs = $clock.ElapsedMilliseconds; cleanupFailures = $cleanupFailures.ToArray();
            listeners = $listenersProof.ToArray(); ownedProcesses = $processProof.ToArray() } |
            ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $runDir 'run-result.json') -Encoding utf8NoBOM
    }
}
exit $exitCode
