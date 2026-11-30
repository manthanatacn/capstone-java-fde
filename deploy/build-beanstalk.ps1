# Windows (PowerShell) version of build-beanstalk.sh. Builds one Elastic Beanstalk source bundle:
# the React app packaged inside the Spring Boot jar, plus the Procfile and .ebextensions.
# Output: backend\target\healthdekho-beanstalk.zip
#
# Run from anywhere:  powershell -ExecutionPolicy Bypass -File deploy\build-beanstalk.ps1
# Needs JDK 21, Maven and Node 20+ on PATH. Tests are not run here; run `mvn test` before releasing.
$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$target = Join-Path $root 'backend\target'
$out = Join-Path $target 'beanstalk'
$zip = Join-Path $target 'healthdekho-beanstalk.zip'

function Invoke-Step([string]$dir, [string]$command) {
    Push-Location $dir
    try {
        & cmd /c $command
        if ($LASTEXITCODE -ne 0) { throw "'$command' failed in $dir (exit code $LASTEXITCODE)" }
    } finally {
        Pop-Location
    }
}

# Sub-path the app is served under; must match APP_BASE_PATH in .ebextensions\01-app.config.
$basePath = if ($env:APP_BASE_PATH) { $env:APP_BASE_PATH } else { '/c4' }

Write-Host "Building the web app for $basePath/"
$env:VITE_BASE_PATH = "$basePath/"
try {
    Invoke-Step (Join-Path $root 'frontend') 'npm ci && npm run build'
} finally {
    Remove-Item Env:VITE_BASE_PATH -ErrorAction SilentlyContinue
}

Write-Host 'Building the API jar with the web app inside'
Invoke-Step (Join-Path $root 'backend') 'mvn -q -Pbundle-frontend -Dmaven.test.skip=true clean package'

if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Path $out | Out-Null
$jar = Get-ChildItem -Path $target -Filter 'insurance-backend-*.jar' |
        Where-Object { $_.Name -notlike '*.original' } | Select-Object -First 1
if (-not $jar) { throw 'No insurance-backend-*.jar in backend\target' }
Copy-Item $jar.FullName (Join-Path $out 'healthdekho.jar')
Copy-Item (Join-Path $root 'deploy\beanstalk\Procfile') $out
Copy-Item -Recurse (Join-Path $root 'deploy\beanstalk\.ebextensions') $out

# Compress-Archive on Windows PowerShell 5.1 writes "\" into entry names, which Beanstalk on Linux
# does not read as folders (.ebextensions would be ignored). tar (built into Windows 10+) writes "/".
if (Test-Path $zip) { Remove-Item -Force $zip }
Push-Location $out
try {
    & tar.exe -a -c -f $zip 'healthdekho.jar' 'Procfile' '.ebextensions'
    if ($LASTEXITCODE -ne 0) { throw 'Creating the zip failed' }
} finally {
    Pop-Location
}

Write-Host 'Bundle contents:'
& tar.exe -t -f $zip
Write-Host "Done: $zip"
