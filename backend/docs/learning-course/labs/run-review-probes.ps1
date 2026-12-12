param(
    [string]$RepoRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\..\..')).Path,
    [string]$JdkPath = 'D:\Program Files\Java\jdk1.8.0_503'
)
$ErrorActionPreference = 'Stop'
$reportPath = Join-Path $RepoRoot 'palm-bank-life-web\target\surefire-reports\TEST-com.life.bank.palm.web.sse.SseEmitterQuotaTest.xml'
if (!(Test-Path -LiteralPath $reportPath)) { throw '请先在后端根目录运行 Maven 常规测试，生成依赖 classpath。' }
$javaPath = Join-Path $JdkPath 'bin\java.exe'
$javacPath = Join-Path $JdkPath 'bin\javac.exe'
if (!(Test-Path -LiteralPath $javaPath) -or !(Test-Path -LiteralPath $javacPath)) { throw '请通过 -JdkPath 指定本机 JDK 目录。' }
[xml]$testReport = Get-Content -LiteralPath $reportPath -Raw -Encoding UTF8
$classpath = ($testReport.testsuite.properties.property | Where-Object { $_.name -eq 'java.class.path' }).value
if (!$classpath) { throw '测试报告中没有 java.class.path，无法运行诊断。' }
$outputDir = Join-Path $RepoRoot 'target\learning-audit\probes-20261016'
New-Item -ItemType Directory -Path $outputDir -Force | Out-Null
& $javacPath -encoding UTF-8 -cp $classpath -d $outputDir (Join-Path $PSScriptRoot 'ReviewBoundaryProbe.java')
if ($LASTEXITCODE -ne 0) { throw '诊断代码编译失败。' }
& $javaPath -cp "$outputDir;$classpath" ReviewBoundaryProbe
if ($LASTEXITCODE -ne 0) { throw '修复后的边界回归未通过；请检查错误与当前编译产物。' }
Write-Output 'REGRESSION_FIXED=true 仅表示这两个隔离实验通过，不代表全系统没有问题。'
