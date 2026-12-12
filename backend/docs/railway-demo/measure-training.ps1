param([Parameter(Mandatory)][string]$JMeterJar,[int]$ApiPort=18086,[int]$Threads=32,[int]$Duration=20)
$ErrorActionPreference='Stop'
if ($Threads -lt 1 -or $Duration -lt 1) { throw 'Threads and duration must be positive' }
$dir=New-Item -ItemType Directory -Path (Join-Path 'target' ('rail-load-'+[guid]::NewGuid().ToString('N')))
$previousMysqlPassword=$env:MYSQL_PWD
$previousLoadCookie=$env:RAIL_LOAD_COOKIE
$env:MYSQL_PWD=$env:RAIL_DB_PASSWORD
function Read-Facts {
    $sql=@'
SELECT (SELECT GROUP_CONCAT(quantity ORDER BY id) FROM rail_stock WHERE project_id=1 AND spec_id=1),
 (SELECT COUNT(*) FROM rail_movement WHERE project_id=1 AND kind='TRANSFER'),
 (SELECT available_stock FROM ai_benefit_activity WHERE id=301),
 (SELECT COUNT(*) FROM ai_benefit_claim WHERE activity_id=301 AND claim_status=1),
 (SELECT COUNT(*) FROM rail_training_attendance WHERE activity_id=301),
 (SELECT COALESCE(SUM(total_quota-used_quota),0) FROM user_ai_entitlement WHERE user_id=504 AND activity_id=302);
'@
    $facts=$sql | mysql -h 127.0.0.1 -P $env:RAIL_DB_PORT -u railway_app -N -B railway_demo
    if ($LASTEXITCODE -ne 0) { throw 'SQL verification failed' }
    return $facts
}
try {
    $before=Read-Facts
    $reply=Invoke-WebRequest -UseBasicParsing -Method Post -Uri "http://127.0.0.1:$ApiPort/palm/bank/user/login" -ContentType 'application/json' -Body '{"phone":"13900000504","password":"RailDemo2026!"}'
    if (($reply.Content | ConvertFrom-Json).code -ne 0) { throw 'Login failed' }
    $env:RAIL_LOAD_COOKIE=([string]$reply.Headers['Set-Cookie']).Split(';')[0]
    $plan='docs/jmeter/src/test/jmeter/rail-training-detail.jmx'
    $jtl=Join-Path $dir.FullName 'samples.csv'
    $java=(Get-Command java.exe).Source
    $jmeterArgs=@('-Xms32m','-Xmx192m','-jar',$JMeterJar,'-n','-t',$plan,'-l',$jtl,'-j',(Join-Path $dir.FullName 'jmeter.log'),"-Jport=$ApiPort","-Jthreads=$Threads","-Jduration=$Duration",'-Jsample_variables=business_code')
    & $java @jmeterArgs 2>&1 | Tee-Object -FilePath (Join-Path $dir.FullName 'launcher.log')
    if ($LASTEXITCODE -ne 0) { throw "JMeter exit $LASTEXITCODE; see $($dir.FullName)" }
    $after=Read-Facts
    if ($before -ne $after) { throw "SQL facts changed: $before / $after" }
    $rows=@(Import-Csv $jtl)
    if (!$rows.Count) { throw 'No samples' }
    $elapsed=@($rows | ForEach-Object {[int]$_.elapsed} | Sort-Object)
    function Percentile([double]$p) { $elapsed[[int][math]::Ceiling($rows.Count*$p)-1] }
    $start=($rows | ForEach-Object {[long]$_.timeStamp} | Measure-Object -Minimum).Minimum
    $end=($rows | ForEach-Object {([long]$_.timeStamp)+([long]$_.elapsed)} | Measure-Object -Maximum).Maximum
    $groups=$rows | Group-Object responseCode,business_code,success | Select-Object Name,Count
    [ordered]@{samples=$rows.Count; threads=$Threads; throughput=[math]::Round(1000*$rows.Count/($end-$start),2); p50_ms=Percentile 0.5; p95_ms=Percentile 0.95; p99_ms=Percentile 0.99; max_ms=$elapsed[-1]; responses=@($groups); sqlBefore=$before; sqlAfter=$after} | ConvertTo-Json -Depth 4 | Tee-Object -FilePath (Join-Path $dir.FullName 'summary.json')
    if (@($rows | Where-Object {$_.success -ne 'true' -or $_.business_code -ne '0'}).Count) { throw 'Sample failures' }
} finally {
    $env:RAIL_LOAD_COOKIE=$previousLoadCookie
    $env:MYSQL_PWD=$previousMysqlPassword
}
