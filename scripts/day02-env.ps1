# Dot-source from the ExceptionDesk root so the values remain in this PowerShell session.
param(
    [switch]$TestOnly,
    [switch]$NoDemo,
    [int]$PostgresPort = 5432
)
function Read-ExceptionDeskSecret([string]$Prompt) {
    $secure = Read-Host $Prompt -AsSecureString
    return ([System.Management.Automation.PSCredential]::new('local', $secure)).GetNetworkCredential().Password
}
if ($TestOnly) {
    $env:TEST_DB_URL = "jdbc:postgresql://localhost:${PostgresPort}/exceptiondesk_test"
    $env:TEST_DB_USERNAME = 'exceptiondesk_test_app'
    $env:TEST_DB_PASSWORD = Read-ExceptionDeskSecret 'Password for exceptiondesk_test_app'
    Write-Host 'Test database configuration set for this PowerShell session.'
    return
}
$env:DB_URL = "jdbc:postgresql://localhost:${PostgresPort}/exceptiondesk"
$env:DB_USERNAME = 'exceptiondesk_app'
$env:DB_PASSWORD = Read-ExceptionDeskSecret 'Password for exceptiondesk_app'
# Generate a fresh random key for this terminal session unless one is already configured.
if ([string]::IsNullOrWhiteSpace($env:JWT_SECRET)) {
    $bytes = New-Object byte[] 48
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    $env:JWT_SECRET = [Convert]::ToBase64String($bytes)
}
$env:ALLOWED_ORIGINS = 'http://localhost:5173'
$env:SWAGGER_ENABLED = 'true'
if ($NoDemo) {
    $env:DEMO_ACCOUNTS_ENABLED = 'false'
    foreach ($name in 'DEMO_ADMIN_PASSWORD','DEMO_ANALYST_PASSWORD','DEMO_MANAGER_PASSWORD') {
        Remove-Item "Env:$name" -ErrorAction SilentlyContinue
    }
} else {
    $env:DEMO_ACCOUNTS_ENABLED = 'true'
    $env:DEMO_ADMIN_PASSWORD = Read-ExceptionDeskSecret 'Demo admin password (12–72 UTF-8 bytes)'
    $env:DEMO_ANALYST_PASSWORD = Read-ExceptionDeskSecret 'Demo analyst password (distinct)'
    $env:DEMO_MANAGER_PASSWORD = Read-ExceptionDeskSecret 'Demo manager password (distinct)'
}
Write-Host 'Application configuration set. Run Maven from backend in this same terminal.'
