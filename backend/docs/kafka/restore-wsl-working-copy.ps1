# Machine-specific, copy-only recovery into a new Ubuntu directory.
# Never starts Kafka, formats storage, deletes files or overwrites an existing runtime.
[CmdletBinding()]
param([switch]$CheckOnly)

$ErrorActionPreference = 'Stop'
$backupRoot = 'D:\kafka-backups\before-wsl-20261016-101907-92f7027a'
$manifestPath = Join-Path $backupRoot 'manifest.json'
$expectedManifestHash = '9B6F28172565716E99FED0855828EAE39096BC0E40FEF53F0E963CE7FE1B6B33'
$templatePath = Join-Path $PSScriptRoot 'server-wsl.properties'
$runtime = '/home/unkrail/kafka-runtime'
$wsl = 'C:\Windows\System32\wsl.exe'
$utf8 = [Text.UTF8Encoding]::new($false)
$logDirectory = $null

function Assert-WindowsKafkaStopped {
    $brokers = @(Get-CimInstance Win32_Process | Where-Object {
        $_.Name -match '^java(w)?\.exe$' -and $_.CommandLine -match '(?:^|\s)kafka\.Kafka(?:\s|$)'
    })
    $listeners = @(Get-NetTCPConnection -State Listen | Where-Object LocalPort -in 9092,9093)
    if ($brokers.Count -or $listeners.Count) { throw 'Windows Kafka must remain stopped.' }
}

function Invoke-Linux([string]$Script) {
    & $wsl -d Ubuntu-24.04 -u unkrail --cd /home/unkrail --exec bash -lc $Script
    if ($LASTEXITCODE -ne 0) { throw "Linux check/copy failed with exit code $LASTEXITCODE. Existing files are retained for inspection." }
}

function Assert-OrdinaryTree([string]$Root) {
    $item = Get-Item -LiteralPath $Root -Force
    if (!$item.PSIsContainer -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Expected an ordinary directory: $Root"
    }
    $entries = @(Get-ChildItem -LiteralPath $Root -Recurse -Force)
    if (@($entries | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint }).Count) {
        throw "Links are not allowed in source tree: $Root"
    }
    return @($entries | Where-Object { !$_.PSIsContainer })
}

function Assert-Snapshot([string]$DataRoot, [string]$ConfigRoot, $Files) {
    $count = @(Assert-OrdinaryTree $DataRoot).Count + @(Assert-OrdinaryTree $ConfigRoot).Count
    if ($count -ne $Files.Count) { throw 'Source file count differs from the verified backup manifest.' }
    foreach ($file in $Files) {
        $root = if ($file.RelativePath.StartsWith('data/')) { $DataRoot } else { $ConfigRoot }
        $relative = ($file.RelativePath -split '/', 2)[1]
        $path = Join-Path $root $relative
        $item = Get-Item -LiteralPath $path -Force
        if ($item.Length -ne $file.Length -or (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ne $file.Sha256) {
            throw "Source size/hash mismatch: $($file.RelativePath)"
        }
    }
}

# These local properties files have simple key=value lines; reject unsupported forms.
function Read-SimpleProperties([string]$Path) {
    $properties = @{}
    foreach ($line in Get-Content -LiteralPath $Path) {
        $trimmed = $line.Trim()
        if (!$trimmed -or $trimmed.StartsWith('#')) { continue }
        if ($trimmed -notmatch '^([A-Za-z0-9._-]+)=(.*)$' -or $properties.ContainsKey($Matches[1])) {
            throw "Unsupported or duplicate property in $Path"
        }
        $properties[$Matches[1]] = $Matches[2]
    }
    return $properties
}

try {
    Assert-WindowsKafkaStopped
    if ((Get-FileHash -LiteralPath $manifestPath -Algorithm SHA256).Hash -ne $expectedManifestHash) { throw 'Backup manifest fingerprint mismatch.' }
    $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    if ($manifest.Status -ne 'VERIFIED_OFFLINE_FILE_COPY' -or $manifest.Files.Count -ne 393 -or
        $manifest.DataFileCount -ne 373 -or $manifest.ConfigFileCount -ne 20) { throw 'Unexpected backup manifest.' }
    foreach ($file in $manifest.Files) {
        if ($file.RelativePath -notmatch '^(data|config)/[A-Za-z0-9_./-]+$' -or
            $file.RelativePath -match '(^|/)\.\.?(/|$)' -or $file.Sha256 -notmatch '^[A-Fa-f0-9]{64}$') {
            throw 'Invalid manifest path or hash.'
        }
    }
    if (@($manifest.Files.RelativePath | Sort-Object -Unique).Count -ne $manifest.Files.Count) { throw 'Duplicate manifest paths.' }
    if ((Get-PSDrive D).Free -lt ([long]$manifest.TotalBytes + 1GB)) { throw 'Insufficient physical D: free space.' }
    $oldConfig = Read-SimpleProperties (Join-Path $backupRoot 'config\kraft\server-local.properties')
    $newConfig = Read-SimpleProperties $templatePath
    if ($oldConfig.Count -ne $newConfig.Count) { throw 'Unexpected added/removed broker settings.' }
    $expectedChanges = @{
        'listeners' = 'PLAINTEXT://127.0.0.1:9092,CONTROLLER://127.0.0.1:9093'
        'log.dirs' = '/home/unkrail/kafka-runtime/data'
    }
    foreach ($key in $oldConfig.Keys) {
        $expectedValue = if ($expectedChanges.ContainsKey($key)) { $expectedChanges[$key] } else { $oldConfig[$key] }
        if (!$newConfig.ContainsKey($key) -or $newConfig[$key] -cne $expectedValue) { throw "Unexpected broker config change: $key" }
    }

    $linuxChecks = @'
set -euo pipefail
[ "$(id -un)" = unkrail ] || { echo 'Expected ordinary Linux user'; exit 1; }
[ "$(findmnt -n -o FSTYPE -T /home/unkrail)" = ext4 ] || { echo 'Runtime must use Linux ext4'; exit 1; }
[ ! -L /home/unkrail ] || { echo 'Home directory must not be a symlink'; exit 1; }
assert_stopped() {
  [ -z "$(ss -H -ltn '( sport = :9092 or sport = :9093 )')" ] || { echo 'Kafka listener found'; exit 1; }
  [ -z "$(ps -eo comm=,args= | awk '$1 ~ /^java$/ && $0 ~ /(^|[[:space:]])kafka\.Kafka([[:space:]]|$)/ {print}')" ] || { echo 'Kafka process found'; exit 1; }
}
assert_stopped
'@
    Invoke-Linux ($linuxChecks + "`n" + @'
if [ -e /home/unkrail/kafka-runtime ] || [ -L /home/unkrail/kafka-runtime ]; then echo 'Runtime already exists; refusing overwrite'; exit 1; fi
printf 'LINUX_PREFLIGHT_OK=true\n'
'@)
    Write-Output 'PHASE=VERIFY_BACKUP_AND_ORIGINAL_BEFORE_COPY'
    Assert-Snapshot (Join-Path $backupRoot 'data') (Join-Path $backupRoot 'config') $manifest.Files
    Assert-Snapshot 'D:\kafka-data' 'D:\kafka\config' $manifest.Files
    if ($CheckOnly) { Write-Output 'RESTORE_PREFLIGHT_OK=true'; return }

    Assert-WindowsKafkaStopped
    $logRoot = 'D:\WSL\installation-logs'
    foreach ($directory in @('D:\WSL', $logRoot)) {
        $item = Get-Item -LiteralPath $directory -Force
        if (!$item.PSIsContainer -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'Unsafe log directory.' }
    }
    $logName = 'restore-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + ([guid]::NewGuid().ToString('N').Substring(0,8))
    $logDirectory = Join-Path $logRoot $logName
    New-Item -ItemType Directory -Path $logDirectory -ErrorAction Stop | Out-Null
    $lines = @($manifest.Files | ForEach-Object { $_.Sha256.ToLowerInvariant() + '  ' + ($_.RelativePath -replace '^config/', 'source-config/') })
    [IO.File]::WriteAllText((Join-Path $logDirectory 'copied-files.sha256'), (($lines -join "`n") + "`n"), $utf8)
    $linuxLog = '/mnt/d/WSL/installation-logs/' + $logName
    # Resolve the checked-in configuration for this machine, without editing source or backup.
    $linuxTemplate = '/mnt/c/Users/unkrail/IdeaProjects/bank-post-project-backend/docs/kafka/server-wsl.properties'
    $copyScript = @'
runtime=/home/unkrail/kafka-runtime
backup=/mnt/d/kafka-backups/before-wsl-20261016-101907-92f7027a
if [ -e "$runtime" ] || [ -L "$runtime" ]; then echo 'Runtime exists; refusing overwrite'; exit 1; fi
umask 077
mkdir -m 0700 "$runtime"
mkdir -m 0700 "$runtime/data" "$runtime/source-config" "$runtime/config" "$runtime/logs" "$runtime/verification"
rsync -rpt --chmod=D700,F600 -- "$backup/data/" "$runtime/data/"
rsync -rpt --chmod=D700,F600 -- "$backup/config/" "$runtime/source-config/"
install -m 0600 "$stage/copied-files.sha256" "$runtime/verification/copied-files.sha256"
install -m 0600 "$backup/manifest.json" "$runtime/verification/source-manifest.json"
install -m 0600 "$template" "$runtime/config/server.properties"
cd "$runtime"
[ "$(find data -type f | wc -l)" -eq 373 ]
[ "$(find source-config -type f | wc -l)" -eq 20 ]
[ -z "$(find data source-config -type l -print)" ]
sha256sum --check --strict --quiet verification/copied-files.sha256
cmp --silent "$template" config/server.properties
cmp --silent "$backup/data/meta.properties" data/meta.properties
printf 'COPIED_FILES_SHA256_OK=true\n'
assert_stopped
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export LOG_DIR="$runtime/logs"
/home/unkrail/apps/kafka_2.13-3.9.1/bin/kafka-storage.sh info --config "$runtime/config/server.properties" | tee "$runtime/verification/storage-info.txt"
sha256sum --check --strict --quiet verification/copied-files.sha256
assert_stopped
printf 'OFFLINE_STORAGE_CHECK_OK=true\n'
'@
    Write-Output "RESTORE_LOG_DIRECTORY=$logDirectory"
    Invoke-Linux ($linuxChecks + "`nstage='$linuxLog'`ntemplate='$linuxTemplate'`n" + $copyScript)
    Write-Output 'PHASE=VERIFY_BACKUP_AND_ORIGINAL_UNCHANGED'
    Assert-Snapshot (Join-Path $backupRoot 'data') (Join-Path $backupRoot 'config') $manifest.Files
    Assert-Snapshot 'D:\kafka-data' 'D:\kafka\config' $manifest.Files
    if ((Get-FileHash -LiteralPath $manifestPath -Algorithm SHA256).Hash -ne $expectedManifestHash) { throw 'Backup manifest changed.' }
    Assert-WindowsKafkaStopped
    $result = [ordered]@{
        Status = 'VERIFIED_LINUX_WORKING_COPY_NOT_STARTED'
        VerifiedAtUtc = [DateTime]::UtcNow.ToString('o')
        BackupDirectory = $backupRoot
        BackupManifestSha256 = $expectedManifestHash
        LinuxRuntime = $runtime
        DataFileCount = 373
        SourceConfigFileCount = 20
        TotalCopiedSourceBytes = $manifest.TotalBytes
        RuntimeConfigSha256 = (Get-FileHash -LiteralPath $templatePath -Algorithm SHA256).Hash
        ChangedBrokerProperties = $expectedChanges
        BackupAndWindowsOriginalUnchanged = $true
        OfflineStorageInfoPassed = $true
        KafkaStarted = $false
        StorageFormatted = $false
        BrokerRecoveryTested = $false
    }
    [IO.File]::WriteAllText((Join-Path $logDirectory 'result.json'), ($result | ConvertTo-Json -Depth 5), $utf8)
    Invoke-Linux ("set -euo pipefail`ninstall -m 0600 '$linuxLog/result.json' '$runtime/verification/restore-result.json'")
    Write-Output 'LINUX_WORKING_COPY_VERIFIED=true'
    Write-Output 'ORIGINAL_AND_BACKUP_UNCHANGED=true'
    Write-Output 'KAFKA_STARTED=false STORAGE_FORMATTED=false'
} catch {
    if ($logDirectory) { Write-Warning "Inspection logs/partial copy are retained; do not blindly repeat: $logDirectory" }
    throw
}
