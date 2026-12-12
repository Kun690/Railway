[CmdletBinding()]
param(
    [ValidateSet('01-activity-cache-hit', '02-distinct-users-claim', '03-same-user-claim', '04-cache-miss-stampede')]
    [string]$Scenario = '01-activity-cache-hit',
    [string]$Protocol = 'http',
    [string]$HostName = '127.0.0.1',
    [ValidateRange(1, 65535)]
    [int]$Port = 8080,
    [long]$ActivityId = 95000,
    [ValidateRange(1, 100000)]
    [int]$Threads = 500,
    [ValidateRange(0, 3600)]
    [int]$RampUp = 10,
    [ValidateRange(1, 86400)]
    [int]$Duration = 60,
    [string]$TokenPrefix = 'p5-user-',
    [string]$Token = 'p5-same-user',
    [string]$Maven = 'mvn',
    [string]$JavaHome = ''
)

$ErrorActionPreference = 'Stop'
$projectDirectory = Split-Path -Parent $MyInvocation.MyCommand.Path
$pom = Join-Path $projectDirectory 'pom.xml'

$arguments = @(
    '-f', $pom,
    'clean', 'verify',
    "-Dscenario=$Scenario",
    "-Dprotocol=$Protocol",
    "-Dhost=$HostName",
    "-Dport=$Port",
    "-DactivityId=$ActivityId",
    "-Dthreads=$Threads",
    "-DrampUp=$RampUp",
    "-Dduration=$Duration",
    "-DtokenPrefix=$TokenPrefix",
    "-Dtoken=$Token"
)

Write-Host "Running $Scenario against ${Protocol}://${HostName}:${Port}, activityId=$ActivityId"
$previousJavaHome = $env:JAVA_HOME
$previousPath = $env:Path
try {
    if (-not [string]::IsNullOrWhiteSpace($JavaHome)) {
        $resolvedJavaHome = (Resolve-Path -LiteralPath $JavaHome).Path
        $javaExecutable = Join-Path $resolvedJavaHome 'bin\java.exe'
        if (-not (Test-Path -LiteralPath $javaExecutable)) {
            throw "Java executable does not exist: $javaExecutable"
        }
        $env:JAVA_HOME = $resolvedJavaHome
        $env:Path = (Join-Path $resolvedJavaHome 'bin') + [IO.Path]::PathSeparator + $previousPath
    }

    & $Maven @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "JMeter Maven execution failed with exit code $LASTEXITCODE"
    }
}
finally {
    $env:JAVA_HOME = $previousJavaHome
    $env:Path = $previousPath
}

$resultDirectory = Join-Path $projectDirectory 'target\jmeter\results'
$result = Get-ChildItem -LiteralPath $resultDirectory -File |
    Where-Object { $_.Extension -in @('.csv', '.jtl') } |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1
if ($null -eq $result) {
    throw "No JMeter result file was found in $resultDirectory"
}

& (Join-Path $projectDirectory 'summarize-jtl.ps1') -JtlPath $result.FullName
