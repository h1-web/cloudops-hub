#requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Initialize','Start')][string]$Mode,
    [Parameter(Mandatory)][string]$StateDir,
    [ValidateRange(1024,65535)][int]$Port = 8080
)

$ErrorActionPreference = 'Stop'
$repository = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).Path
$statePath = [IO.Path]::GetFullPath($StateDir)
$repoPrefix = $repository.TrimEnd([char]92, [char]47) + [IO.Path]::DirectorySeparatorChar
if ($statePath.TrimEnd([char]92, [char]47) -ieq $repository -or
    $statePath.StartsWith($repoPrefix, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Choose a state directory outside the checkout.'
}
for ($ancestor = $statePath; $ancestor; $ancestor = [IO.Path]::GetDirectoryName($ancestor)) {
    if ((Test-Path -LiteralPath $ancestor) -and ((Get-Item -LiteralPath $ancestor -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw 'State directory must not traverse a reparse point.'
    }
}

$jar = Join-Path $repository 'target/cloudops-hub-0.0.1-SNAPSHOT.jar'
$dist = Join-Path $repository 'frontend/dist'
if (!(Test-Path -LiteralPath $jar -PathType Leaf)) { throw 'Build the executable JAR first.' }
if ($Mode -eq 'Start' -and !(Test-Path -LiteralPath (Join-Path $dist 'index.html') -PathType Leaf)) {
    throw 'Build the frontend production dist first.'
}

$fixtureEnv = @{}
foreach ($name in 'DB_URL', 'DB_SERVER_UUID', 'DB_DATADIR', 'DB_USER', 'DB_PASSWORD', 'RUN_ID') {
    $key = 'CLOUDOPS_SMOKE_' + $name
    $value = [Environment]::GetEnvironmentVariable($key, 'Process')
    if ([string]::IsNullOrWhiteSpace($value)) { throw "Missing environment variable $key." }
    $fixtureEnv[$key] = $value
}
if ($fixtureEnv.CLOUDOPS_SMOKE_DB_URL -cnotmatch '^jdbc:mysql://127\.0\.0\.1:[1-9][0-9]{0,4}/cloudops_demo_[a-f0-9]{8,16}$') {
    throw 'Use a dedicated loopback cloudops_demo database URL without query parameters.'
}

function Invoke-DemoJava([string]$Executable, [string[]]$Arguments, [hashtable]$Variables = @{}) {
    $saved = @{}
    foreach ($entry in Get-ChildItem Env:) {
        if ($entry.Name -match '^(SPRING_|CLOUDOPS_|SERVER_|MANAGEMENT_|LOGGING_|JAVA_TOOL_OPTIONS$|JDK_JAVA_OPTIONS$|_JAVA_OPTIONS$|CLASSPATH$)') {
            $saved[$entry.Name] = $entry.Value
            [Environment]::SetEnvironmentVariable($entry.Name, $null)
        }
    }
    try {
        foreach ($key in $Variables.Keys) { [Environment]::SetEnvironmentVariable($key, $Variables[$key]) }
        & $Executable @Arguments
        if ($LASTEXITCODE -ne 0) { throw "Java command exited with code $LASTEXITCODE." }
    } finally {
        foreach ($key in $Variables.Keys) { [Environment]::SetEnvironmentVariable($key, $null) }
        foreach ($key in $saved.Keys) { [Environment]::SetEnvironmentVariable($key, $saved[$key]) }
    }
}

$launcher = (Get-Command java.exe -CommandType Application).Source
$javaInfo = @(Invoke-DemoJava $launcher @('-XshowSettings:properties', '-version') 2>&1) -join [Environment]::NewLine
$jdk = [regex]::Match($javaInfo, '(?m)^\s*java\.home\s*=\s*([^\r\n]+)')
if (!$jdk.Success -or $javaInfo -notmatch '(?:java|openjdk) version "17[."]') { throw 'JDK 17 is required.' }
$java = Join-Path $jdk.Groups[1].Value.Trim() 'bin/java.exe'
$javac = Join-Path $jdk.Groups[1].Value.Trim() 'bin/javac.exe'
if (!(Test-Path -LiteralPath $java) -or !(Test-Path -LiteralPath $javac)) { throw 'JDK executables are missing.' }

$boot = Join-Path $statePath 'boot'
$classes = Join-Path $statePath 'fixture-classes'
$classPath = @($classes, (Join-Path $boot 'BOOT-INF/classes'), (Join-Path $boot 'BOOT-INF/lib/*')) -join [IO.Path]::PathSeparator
$digestFile = Join-Path $statePath 'jar.sha256'
$jarHash = (Get-FileHash -LiteralPath $jar).Hash
if ($Mode -eq 'Initialize') {
    foreach ($name in 'FLYWAY_USER', 'FLYWAY_PASSWORD', 'LOGIN_A', 'LOGIN_B') {
        $key = 'CLOUDOPS_SMOKE_' + $name
        $value = [Environment]::GetEnvironmentVariable($key, 'Process')
        if ([string]::IsNullOrWhiteSpace($value)) { throw "Missing environment variable $key." }
        $fixtureEnv[$key] = $value
    }
    if (Test-Path -LiteralPath $statePath) { throw 'Initialize requires a new state directory.' }
    New-Item -ItemType Directory -Path $statePath | Out-Null
    [IO.Compression.ZipFile]::ExtractToDirectory($jar, $boot)
    New-Item -ItemType Directory -Path $classes | Out-Null
    $seed = Join-Path $repository 'tools/acceptance/SeedSmokeFixtures.java'
    Invoke-DemoJava $javac @('--release', '17', '-encoding', 'UTF-8', '-cp', $classPath, '-d', $classes, $seed)
    $fixtureEnv.CLOUDOPS_SMOKE_FIXTURE_FILE = Join-Path $statePath 'fixture.json'
    Invoke-DemoJava $java @('-Dfile.encoding=UTF-8', '-cp', $classPath, 'SeedSmokeFixtures', 'seed') $fixtureEnv
    Set-Content -LiteralPath $digestFile -Value $jarHash -Encoding utf8NoBOM
    Write-Output "Demo initialized. Test usernames and tenant IDs are in the state directory's fixture.json."
    exit 0
}

if (!(Test-Path -LiteralPath $digestFile -PathType Leaf) -or
    (Get-Content -LiteralPath $digestFile -Raw).Trim() -cne $jarHash) {
    throw 'Use the JAR and state directory from the successful initialization.'
}
if (Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue) { throw 'The demo port is occupied.' }
Invoke-DemoJava $java @('-Dfile.encoding=UTF-8', '-cp', $classPath, 'SeedSmokeFixtures', 'verify-demo') $fixtureEnv

$assets = [Uri]::new($dist.TrimEnd([char]92, [char]47) + [IO.Path]::DirectorySeparatorChar)
$dbOptions = '?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectTimeout=5000&socketTimeout=15000'
$appEnv = @{
    SPRING_DATASOURCE_URL = $fixtureEnv.CLOUDOPS_SMOKE_DB_URL + $dbOptions
    SPRING_DATASOURCE_USERNAME = $fixtureEnv.CLOUDOPS_SMOKE_DB_USER
    SPRING_DATASOURCE_PASSWORD = $fixtureEnv.CLOUDOPS_SMOKE_DB_PASSWORD
}
Push-Location -LiteralPath $statePath
try {
    Invoke-DemoJava $java @('-Dfile.encoding=UTF-8', '-jar', $jar, '--spring.config.location=classpath:/',
        '--server.address=127.0.0.1', "--server.port=$Port", '--server.servlet.session.cookie.secure=false',
        "--spring.web.resources.static-locations=$($assets.AbsoluteUri)", '--spring.flyway.enabled=false',
        '--cloudops.sync.execution.enabled=true', '--management.endpoints.web.exposure.include=health') $appEnv
} finally {
    Pop-Location
}
