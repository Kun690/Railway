# Offline, copy-only backup for this machine. Never formats, moves or deletes broker data.
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$dataRoot = 'D:\kafka-data'
$configRoot = 'D:\kafka\config'
$backupParent = 'D:\kafka-backups'
$backupDirectory = $null

function Assert-KafkaStopped {
    $brokers = @(Get-CimInstance Win32_Process -Filter "name='java.exe'" -ErrorAction Stop |
        Where-Object { $_.CommandLine -match '(?i)(?:^|\s)kafka\.Kafka(?:\s|$)' })
    $listeners = @(Get-NetTCPConnection -State Listen -ErrorAction Stop |
        Where-Object LocalPort -in 9092,9093)
    if ($brokers.Count -gt 0 -or $listeners.Count -gt 0) {
        throw 'Kafka process or listener detected. Stop Kafka before taking an offline backup.'
    }
}

function Get-SourceSnapshot {
    $snapshot = @()
    foreach ($source in @(@{ Root = $dataRoot; Label = 'data' }, @{ Root = $configRoot; Label = 'config' })) {
        $rootItem = Get-Item -LiteralPath $source.Root -Force
        if (!$rootItem.PSIsContainer -or ($rootItem.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw "Expected an ordinary source directory: $($source.Root)"
        }
        $entries = @(Get-ChildItem -LiteralPath $source.Root -Recurse -Force)
        if (@($entries | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint }).Count -gt 0) {
            throw 'Source contains a reparse point. Review it before copying.'
        }
        foreach ($file in @($entries | Where-Object { !$_.PSIsContainer } | Sort-Object FullName)) {
            $relative = $file.FullName.Substring($rootItem.FullName.TrimEnd('\').Length + 1)
            $snapshot += [pscustomobject]@{
                Source = $file.FullName
                RelativePath = "$($source.Label)/$($relative.Replace('\','/'))"
                Length = $file.Length
                LastWriteTimeUtc = $file.LastWriteTimeUtc.ToString('o')
                Sha256 = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash
            }
        }
    }
    return $snapshot
}

try {
    Assert-KafkaStopped
    if (!(Test-Path -LiteralPath "$dataRoot\meta.properties" -PathType Leaf) -or
        !(Test-Path -LiteralPath "$dataRoot\__cluster_metadata-0" -PathType Container)) {
        throw 'Expected existing KRaft metadata is missing; refusing to back up the wrong directory.'
    }
    if (Test-Path -LiteralPath $backupParent) {
        $parentItem = Get-Item -LiteralPath $backupParent -Force
        if (!$parentItem.PSIsContainer -or ($parentItem.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw 'Backup parent must be an ordinary directory.'
        }
    }
    Write-Output 'PHASE=HASH_SOURCE_BEFORE_COPY'
    $before = @(Get-SourceSnapshot)
    $totalBytes = [long](($before | Measure-Object Length -Sum).Sum)
    if ((Get-PSDrive -Name D).Free -lt ($totalBytes + 512MB)) { throw 'Insufficient free space on D:.' }
    Assert-KafkaStopped
    if (!(Test-Path -LiteralPath $backupParent)) { New-Item -ItemType Directory -Path $backupParent | Out-Null }
    $backupName = 'before-wsl-{0}-{1}' -f (Get-Date -Format 'yyyyMMdd-HHmmss'), ([guid]::NewGuid().ToString('N').Substring(0, 8))
    $backupDirectory = Join-Path $backupParent $backupName
    if (Test-Path -LiteralPath $backupDirectory) { throw 'Backup destination already exists; refusing overwrite.' }
    New-Item -ItemType Directory -Path $backupDirectory | Out-Null
    Write-Output "BACKUP_DIRECTORY=$backupDirectory"
    Write-Output 'PHASE=COPY_DATA_AND_CONFIG'
    Copy-Item -LiteralPath $dataRoot -Destination (Join-Path $backupDirectory 'data') -Recurse -Force
    Copy-Item -LiteralPath $configRoot -Destination (Join-Path $backupDirectory 'config') -Recurse -Force
    Assert-KafkaStopped

    Write-Output 'PHASE=VERIFY_DESTINATION_HASHES'
    $copiedCount = @(
        Get-ChildItem -LiteralPath (Join-Path $backupDirectory 'data') -Recurse -File -Force
        Get-ChildItem -LiteralPath (Join-Path $backupDirectory 'config') -Recurse -File -Force
    ).Count
    if ($copiedCount -ne $before.Count) { throw 'Backup file count does not match source.' }
    foreach ($file in $before) {
        $destination = Join-Path $backupDirectory $file.RelativePath
        $copiedFile = Get-Item -LiteralPath $destination -Force
        if ($copiedFile.Length -ne $file.Length -or
            (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash -ne $file.Sha256) {
            throw "Backup verification failed: $($file.RelativePath)"
        }
    }

    Write-Output 'PHASE=VERIFY_SOURCE_UNCHANGED'
    $after = @(Get-SourceSnapshot)
    if ($after.Count -ne $before.Count -or
        @(Compare-Object $before $after -Property RelativePath,Length,LastWriteTimeUtc,Sha256).Count -gt 0) {
        throw 'Source changed during backup; do not treat this copy as a verified offline backup.'
    }
    Assert-KafkaStopped
    $manifest = [ordered]@{
        Status = 'VERIFIED_OFFLINE_FILE_COPY'
        VerifiedAtUtc = [DateTime]::UtcNow.ToString('o')
        DataSource = $dataRoot
        ConfigSource = $configRoot
        BackupDirectory = $backupDirectory
        FileCount = $before.Count
        DataFileCount = @($before | Where-Object RelativePath -Like 'data/*').Count
        ConfigFileCount = @($before | Where-Object RelativePath -Like 'config/*').Count
        TotalBytes = $totalBytes
        SourceUnchanged = $true
        KafkaStoppedBeforeAndAfter = $true
        KafkaRecoveryTested = $false
        Files = @($before | Select-Object RelativePath,Length,LastWriteTimeUtc,Sha256)
    }
    $manifestPath = Join-Path $backupDirectory 'manifest.json'
    [IO.File]::WriteAllText($manifestPath, ($manifest | ConvertTo-Json -Depth 5), [Text.UTF8Encoding]::new($false))
    Write-Output 'BACKUP_VERIFIED=true'
    Write-Output "DATA_FILES=$($manifest.DataFileCount) CONFIG_FILES=$($manifest.ConfigFileCount) TOTAL_BYTES=$totalBytes"
    Write-Output 'SOURCE_UNCHANGED=true'
    Write-Output "MANIFEST_SHA256=$((Get-FileHash -LiteralPath $manifestPath -Algorithm SHA256).Hash)"
} catch {
    if ($backupDirectory) { Write-Warning "Incomplete copy retained for inspection: $backupDirectory" }
    throw
}
