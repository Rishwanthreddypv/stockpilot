
# StockPilot - Local Development Environment

# PostgreSQL test database
$env:STOCKPILOT_TEST_DB_PORT = "5433"
$env:STOCKPILOT_TEST_DB_USER = "postgres"

# Read the test database password securely
$secure = Read-Host "Enter PostgreSQL test DB password" -AsSecureString
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)

try {
    $env:STOCKPILOT_TEST_DB_PASSWORD =
        [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
}
finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
}

# Generate a temporary JWT secret for local testing
$key = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($key)
$rng.Dispose()

$env:STOCKPILOT_JWT_SECRET = [Convert]::ToBase64String($key)

Write-Host "StockPilot environment configured." -ForegroundColor Green
Write-Host "Test database port: $env:STOCKPILOT_TEST_DB_PORT"
Write-Host "Test database user: $env:STOCKPILOT_TEST_DB_USER"
Write-Host "Test DB password configured: $(-not [string]::IsNullOrEmpty($env:STOCKPILOT_TEST_DB_PASSWORD))"
Write-Host "JWT secret configured: $(-not [string]::IsNullOrEmpty($env:STOCKPILOT_JWT_SECRET))"
