# Run from the backend root with the railway profile, RAIL_DB_PASSWORD and
# RAIL_LEGACY_AES_KEY (same 16-byte demo key supplied to the running application).
$ErrorActionPreference = 'Stop'
$base = 'http://127.0.0.1:18086/palm/bank'
$port = if ($env:RAIL_DB_PORT) { [int]$env:RAIL_DB_PORT } else { 3306 }
$dbUser = if ($env:RAIL_DB_USERNAME) { $env:RAIL_DB_USERNAME } else { 'railway_app' }
if (!$env:RAIL_DB_PASSWORD -or [Text.Encoding]::UTF8.GetByteCount([string]$env:RAIL_LEGACY_AES_KEY) -ne 16) {
    throw 'Set the railway database password and the 16-byte demo compatibility key.'
}

function Invoke-DemoSql([string]$sql) {
    $saved = $env:MYSQL_PWD
    try {
        $env:MYSQL_PWD = $env:RAIL_DB_PASSWORD
        $output = $sql | mysql --host=127.0.0.1 --port=$port --user=$dbUser --batch --skip-column-names railway_demo
        if ($LASTEXITCODE -ne 0) { throw 'Demo database command failed.' }
        return $output
    } finally { $env:MYSQL_PWD = $saved }
}

function Invoke-Identity([string]$path, [hashtable]$body, $session) {
    $json = [Text.Encoding]::UTF8.GetBytes(($body | ConvertTo-Json -Compress))
    $result = Invoke-RestMethod "$base/user/$path" -Method Post -WebSession $session -ContentType 'application/json' -Body $json
    if ($result.code -ne 0) { throw "$path failed with code $($result.code)" }
    return $result.data
}

function ConvertTo-LegacyFixture([string]$password) {
    $aes = [Security.Cryptography.Aes]::Create()
    try {
        $aes.Mode = 'ECB'
        $aes.Padding = 'PKCS7'
        $aes.Key = [Text.Encoding]::UTF8.GetBytes($env:RAIL_LEGACY_AES_KEY)
        $encryptor = $aes.CreateEncryptor()
        try {
            $bytes = [Text.Encoding]::UTF8.GetBytes($password)
            return [Convert]::ToBase64String($encryptor.TransformFinalBlock($bytes, 0, $bytes.Length))
        } finally { $encryptor.Dispose() }
    } finally { $aes.Dispose() }
}

foreach ($kind in 'short-aes','long-aes','legacy-bcrypt') {
    $session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    $phone = '139' + (Get-Random -Minimum 10000000 -Maximum 100000000)
    $prefix = 'a' * 72
    $created = Invoke-Identity 'register' @{phone=$phone; password=$prefix} $session
    if (!$session.Cookies.GetCookies([uri]$base)['railway-demo-token']) { throw 'Expected railway demo cookie.' }
    $id = [int]$created.id
    $password = if ($kind -eq 'short-aes') { 'legacy-demo-login' } else { $prefix + 'z' }
    if ($kind -ne 'legacy-bcrypt') {
        $encoded = ConvertTo-LegacyFixture $password
        Invoke-DemoSql "UPDATE user SET password='$encoded' WHERE id=$id AND phone='$phone';"
    }
    $before = Invoke-DemoSql "SELECT password FROM user WHERE id=$id AND phone='$phone';"
    $loggedIn = Invoke-Identity 'login' @{phone=$phone; password=$password} $session
    if ($loggedIn.id -ne $id) { throw 'Unexpected login identity.' }
    $after = Invoke-DemoSql "SELECT password FROM user WHERE id=$id AND phone='$phone';"
    if ($kind -eq 'short-aes') {
        if ($before -cne $encoded -or !$after.StartsWith('$2')) { throw 'Expected AES migration to BCrypt.' }
    } elseif ($after -cne $before) { throw 'Expected original stored password after login.' }
    if ($kind -eq 'long-aes' -and $before -cne $encoded) { throw 'Legacy fixture truncated.' }
    $newPassword = [guid]::NewGuid().ToString('N')
    $null = Invoke-Identity 'update/password' @{currentPassword=$password; newPassword=$newPassword} $session
    $null = Invoke-Identity 'login' @{phone=$phone; password=$newPassword} $session
    $null = Invoke-Identity 'logout' @{} $session
    Write-Output "PASS $kind login, persisted credential and password change"
}
