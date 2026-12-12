[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$JtlPath
)

$ErrorActionPreference = 'Stop'
$resolvedPath = (Resolve-Path -LiteralPath $JtlPath).Path
Add-Type -AssemblyName Microsoft.VisualBasic
$parser = [Microsoft.VisualBasic.FileIO.TextFieldParser]::new($resolvedPath)
$parser.TextFieldType = [Microsoft.VisualBasic.FileIO.FieldType]::Delimited
$parser.SetDelimiters(',')
$parser.HasFieldsEnclosedInQuotes = $true

$headers = $parser.ReadFields()
$indexes = @{}
for ($index = 0; $index -lt $headers.Length; $index++) {
    $indexes[$headers[$index].Trim('"')] = $index
}
foreach ($required in @('timeStamp', 'elapsed', 'success')) {
    if (-not $indexes.ContainsKey($required)) {
        throw "JTL file is missing required column '$required': $resolvedPath"
    }
}

$elapsed = [System.Collections.Generic.List[long]]::new()
$businessCodeCounts = @{}
[long]$firstTimestamp = [long]::MaxValue
[long]$lastFinish = 0
[long]$totalElapsed = 0
[long]$errors = 0
try {
    while (-not $parser.EndOfData) {
        $fields = $parser.ReadFields()
        if ($null -eq $fields -or $fields.Length -eq 0) {
            continue
        }
        $timestamp = [long]$fields[$indexes['timeStamp']]
        $sampleElapsed = [long]$fields[$indexes['elapsed']]
        $elapsed.Add($sampleElapsed)
        $totalElapsed += $sampleElapsed
        if ($timestamp -lt $firstTimestamp) { $firstTimestamp = $timestamp }
        $finish = $timestamp + $sampleElapsed
        if ($finish -gt $lastFinish) { $lastFinish = $finish }
        if ($fields[$indexes['success']] -ne 'true') { $errors++ }

        $businessCode = 'N/A'
        if ($indexes.ContainsKey('business_code')) {
            $candidate = $fields[$indexes['business_code']]
            if (-not [string]::IsNullOrWhiteSpace($candidate)) { $businessCode = $candidate }
        }
        if (-not $businessCodeCounts.ContainsKey($businessCode)) { $businessCodeCounts[$businessCode] = 0 }
        $businessCodeCounts[$businessCode]++
    }
}
finally {
    $parser.Close()
}

if ($elapsed.Count -eq 0) {
    throw "JTL file has no samples: $resolvedPath"
}

$elapsedArray = $elapsed.ToArray()
[Array]::Sort($elapsedArray)
function Get-Percentile {
    param([long[]]$SortedValues, [double]$Percentile)
    $index = [Math]::Max(0, [Math]::Ceiling($Percentile * $SortedValues.Length) - 1)
    return $SortedValues[$index]
}

$wallSeconds = [Math]::Max(0.001, ([double]$lastFinish - [double]$firstTimestamp) / 1000.0)
$businessCodes = $businessCodeCounts.GetEnumerator() | Sort-Object Name | ForEach-Object {
    [ordered]@{ code = $_.Name; count = $_.Value }
}

$summary = [ordered]@{
    resultFile = $resolvedPath
    samples = $elapsedArray.Length
    wallSeconds = [Math]::Round($wallSeconds, 3)
    throughputPerSecond = [Math]::Round($elapsedArray.Length / $wallSeconds, 2)
    averageMs = [Math]::Round($totalElapsed / [double]$elapsedArray.Length, 2)
    p95Ms = Get-Percentile -SortedValues $elapsedArray -Percentile 0.95
    p99Ms = Get-Percentile -SortedValues $elapsedArray -Percentile 0.99
    systemErrors = $errors
    systemErrorRatePercent = [Math]::Round(100.0 * $errors / $elapsedArray.Length, 4)
    businessCodes = @($businessCodes)
}

$summary | ConvertTo-Json -Depth 4
