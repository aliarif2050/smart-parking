$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path

Write-Host "1/3 Building React frontend..."
Push-Location (Join-Path $root "frontend")
npm run build
if ($LASTEXITCODE -ne 0) { throw "Frontend build failed" }
Pop-Location

Write-Host "2/3 Copying frontend/dist to backend/src/main/resources/static..."
$staticDir = Join-Path $root "backend\src\main\resources\static"
if (Test-Path $staticDir) { Remove-Item -Recurse -Force $staticDir }
New-Item -ItemType Directory -Force -Path $staticDir | Out-Null
Copy-Item -Recurse -Force (Join-Path $root "frontend\dist\*") $staticDir

Write-Host "3/3 Building & verifying unified Spring Boot JAR (-ea enabled)..."
Push-Location (Join-Path $root "backend")
.\mvnw.cmd -B clean verify
if ($LASTEXITCODE -ne 0) { throw "Backend verify failed" }
Pop-Location

Write-Host "Done! Run: java -ea -jar backend\target\smart-parking-0.0.1-SNAPSHOT.jar --spring.profiles.active=demo"
