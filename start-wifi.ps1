# Runs the app so phones on the same Wi-Fi can open it. Local testing only (plain http).
#   Right-click > Run with PowerShell, or:  powershell -ExecutionPolicy Bypass -File start-wifi.ps1
# Reads backend\.env but never changes it. Close the two windows it opens to stop the app.

$root = $PSScriptRoot
$net = Get-NetIPConfiguration | Where-Object { $_.IPv4DefaultGateway } | Select-Object -First 1
if (-not $net) { Write-Host "Not connected to a network."; exit 1 }
$ip = $net.IPv4Address.IPAddress

# Settings from backend\.env become environment variables for the two windows started below.
Get-Content "$root\backend\.env" | ForEach-Object {
    if ($_ -match '^\s*(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$') {
        $name = $Matches[1]
        $value = $Matches[2] -replace '^"(.*)"$', '$1' -replace "^'(.*)'$", '$1'
        Set-Item -Path "Env:$name" -Value $value
    }
}

# Overrides for Wi-Fi testing: allow the phone's address, and let cookies work over http.
$env:CORS_ALLOWED_ORIGINS = "http://localhost:3000,http://${ip}:3000"
$env:AUTH_COOKIE_SECURE = "false"

Start-Process powershell -WorkingDirectory "$root\backend" -ArgumentList '-NoExit', '-Command', 'mvn spring-boot:run'
Start-Process powershell -WorkingDirectory "$root\frontend" -ArgumentList '-NoExit', '-Command', 'npm run dev'

Write-Host ""
Write-Host "Wait about a minute, then open this on your phone (same Wi-Fi):"
Write-Host "    http://${ip}:3000"
