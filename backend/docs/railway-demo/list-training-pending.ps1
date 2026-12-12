param(
    [Parameter(Mandatory)][long]$ActivityId,
    [ValidateRange(0,2880)][int]$Minutes = 5,
    [int]$RedisPort = 6379
)
$ErrorActionPreference = 'Stop'
if ($ActivityId -lt 1 -or !$env:RAIL_DB_PASSWORD) { throw '需要活动编号和 RAIL_DB_PASSWORD' }
$dbPort = if ($env:RAIL_DB_PORT) { [int]$env:RAIL_DB_PORT } else { 3306 }
$dbUser = if ($env:RAIL_DB_USERNAME) { $env:RAIL_DB_USERNAME } else { 'railway_app' }
function Read-Cache([string[]]$CommandArgs) {
    $lines = & redis-cli --raw -h 127.0.0.1 -p $RedisPort -n 14 @CommandArgs
    if ($LASTEXITCODE -ne 0 -or ($lines -match '^(NOAUTH|WRONGPASS|ERR|WRONGTYPE) ')) { throw '铁路 Redis 查询失败' }
    $lines
}
$oldPassword = $env:MYSQL_PWD
try {
    $env:MYSQL_PWD = $env:RAIL_DB_PASSWORD
    $dbArgs = @('--batch','--skip-column-names','-h','127.0.0.1','-P',"$dbPort",'-u',$dbUser,'railway_demo')
    $scope = & mysql @dbArgs -e "SELECT CONCAT(project_id,'/',section_id,' ',kind) FROM rail_activity WHERE activity_id=$ActivityId"
    if ($LASTEXITCODE -ne 0 -or !$scope) { throw '数据库查询失败或铁路活动不存在' }
    $cursor = '0'
    $seen = @{}
    $now = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    do {
        $page = @(Read-Cache @('HSCAN',"benefit:claim:event:$ActivityId",$cursor,'COUNT','100'))
        $cursor = $page[0]
        for ($i = 2; $i -lt $page.Count; $i += 2) {
            $eventId = $page[$i]
            if (!$eventId -or $seen[$eventId]) { continue }
            $seen[$eventId] = $true
            if ($eventId -notmatch '^[0-9]{1,20}$') { throw '索引中存在非铁路事件号' }
            $state = @(Read-Cache @('HMGET',"benefit:claim:status:$eventId",'status','requestedAtMillis'))
            if ($state[0] -and $state[0] -ne 'PROCESSING') { continue }
            $age = if ($state.Count -gt 1 -and $state[1]) { [math]::Floor(($now - [long]$state[1])/60000) }
            if ($null -ne $age -and $age -lt $Minutes) { continue }
            $dbStatus = & mysql @dbArgs -e "SELECT claim_status FROM ai_benefit_claim WHERE activity_id=$ActivityId AND event_id='$eventId'"
            if ($LASTEXITCODE -ne 0) { throw '数据库状态读取失败' }
            [pscustomobject]@{ Scope=$scope; Activity=$ActivityId; User=$page[$i-1]; Event=$eventId;
                AgeMinutes=$age; RedisStatus=$state[0]; DatabaseStatus=$dbStatus }
        }
    } while ($cursor -ne '0')
} finally { $env:MYSQL_PWD = $oldPassword }
