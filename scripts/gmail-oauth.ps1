param(
    [int]$Port = 8765
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$envFile = Join-Path $root 'backend-qph\.env'
if (-not (Test-Path $envFile)) {
    throw "No existe $envFile"
}

$cfg = @{}
foreach ($line in Get-Content $envFile -Encoding UTF8) {
    if ($line -match '^\s*#' -or $line -notmatch '=') { continue }
    $k, $v = $line.Split('=', 2)
    $cfg[$k.Trim()] = $v.Trim().Trim('"')
}

$clientId = $cfg['GMAIL_CLIENT_ID']
$clientSecret = $cfg['GMAIL_CLIENT_SECRET']
if (-not $clientId -or -not $clientSecret) {
    throw 'Faltan GMAIL_CLIENT_ID / GMAIL_CLIENT_SECRET en backend-qph/.env'
}

$redirect = "http://localhost:$Port/"
$scope = 'https://www.googleapis.com/auth/gmail.modify'
$params = @{
    client_id = $clientId
    redirect_uri = $redirect
    response_type = 'code'
    scope = $scope
    access_type = 'offline'
    prompt = 'consent'
}
$pairs = $params.GetEnumerator() | ForEach-Object {
    "$([Uri]::EscapeDataString($_.Key))=$([Uri]::EscapeDataString($_.Value))"
}
$authUrl = 'https://accounts.google.com/o/oauth2/v2/auth?' + ($pairs -join '&')

Write-Host 'Abriendo consentimiento de Google...'
Write-Host $authUrl
try {
    Start-Process $authUrl | Out-Null
} catch {
    Write-Host 'No se pudo abrir el navegador automáticamente. Abre esta URL a mano:'
    Write-Host $authUrl
}

# Escucha en IPv6 dual-stack para que "localhost" funcione tanto en ::1 como en 127.0.0.1.
$listener = $null
try {
    $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::IPv6Any, $Port)
    $listener.Server.DualMode = $true
    $listener.Start()
} catch {
    if ($listener) { $listener.Stop() }
    $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, $Port)
    $listener.Start()
}
Write-Host "Esperando callback en $redirect ..."

$client = $listener.AcceptTcpClient()
$stream = $client.GetStream()
$reader = [System.IO.StreamReader]::new($stream)
$requestLine = $reader.ReadLine()
# Consumir cabeceras hasta línea vacía
while ($true) {
    $line = $reader.ReadLine()
    if ([string]::IsNullOrEmpty($line)) { break }
}

$target = ($requestLine -split ' ')[1]
$uri = [Uri]("http://localhost:$Port$target")
$query = @{}
foreach ($part in $uri.Query.TrimStart('?').Split('&')) {
    if ($part -match '=') {
        $k, $v = $part.Split('=', 2)
        $query[[Uri]::UnescapeDataString($k)] = [Uri]::UnescapeDataString($v)
    }
}

$message = 'No se recibió el código de autorización.'
$ok = $false
if ($query['error']) {
    $message = "Google devolvió: $($query['error'])"
} elseif ($query['code']) {
    $ok = $true
    $message = 'Autorización recibida. Puedes cerrar esta pestaña.'
}

$html = "<html><body style='font-family:sans-serif;background:#1a1e24;color:#f5f0e8;display:flex;align-items:center;justify-content:center;height:100vh'><h2>$message</h2></body></html>"
$bytes = [System.Text.Encoding]::UTF8.GetBytes($html)
$header = "HTTP/1.1 200 OK`r`nContent-Type: text/html; charset=utf-8`r`nContent-Length: $($bytes.Length)`r`nConnection: close`r`n`r`n"
$stream.Write([System.Text.Encoding]::ASCII.GetBytes($header), 0, $header.Length)
$stream.Write($bytes, 0, $bytes.Length)
$stream.Flush()
$client.Close()
$listener.Stop()

if (-not $ok) {
    throw $message
}

$token = Invoke-RestMethod -Method Post -Uri 'https://oauth2.googleapis.com/token' `
    -ContentType 'application/x-www-form-urlencoded' `
    -Body @{
        client_id = $clientId
        client_secret = $clientSecret
        code = $query['code']
        redirect_uri = $redirect
        grant_type = 'authorization_code'
    }

if (-not $token.refresh_token) {
    throw 'Google no devolvió refresh_token. Revoca el acceso de la app y vuelve a intentar.'
}

$lines = Get-Content $envFile -Encoding UTF8
$output = New-Object System.Collections.Generic.List[string]
$seen = @{}
foreach ($line in $lines) {
    if ($line -match '^\s*GMAIL_REFRESH_TOKEN=') {
        $output.Add("GMAIL_REFRESH_TOKEN=$($token.refresh_token)")
        $seen['refresh'] = $true
    } elseif ($line -match '^\s*EMAIL_MODE=') {
        $output.Add('EMAIL_MODE=gmail')
        $seen['mode'] = $true
    } else {
        $output.Add($line)
    }
}
if (-not $seen['refresh']) { $output.Add("GMAIL_REFRESH_TOKEN=$($token.refresh_token)") }
if (-not $seen['mode']) { $output.Add('EMAIL_MODE=gmail') }

# UTF-8 sin BOM: Spring no debe recibir un BOM delante de EMAIL_MODE.
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllLines($envFile, $output.ToArray(), $utf8NoBom)

Write-Host "Refresh token actualizado en $envFile"
Write-Host 'Reinicia Spring para cargarlo.'
