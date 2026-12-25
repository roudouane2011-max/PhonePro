# ==============================================================================
# PhonePro -- Mobile Phone Sales & Repair Workshop ERP Launcher
# ==============================================================================
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
Set-Location $PSScriptRoot

$env:DB_NAME = "phonepro"
$devEnvLoader = Join-Path (Split-Path $PSScriptRoot -Parent) 'init-dev-env.ps1'
$sharedCommercialEnv = Join-Path (Split-Path $PSScriptRoot -Parent) 'QuincailleriePro\.env'
if (Test-Path $devEnvLoader) {
    if (Test-Path $sharedCommercialEnv) { . $devEnvLoader -EnvFile $sharedCommercialEnv }
    else { . $devEnvLoader }
}

Write-Host "========================================================" -ForegroundColor Cyan
Write-Host "   PHONEPRO -- SALES & WORKSHOP REPAIR ERP              " -ForegroundColor Cyan
Write-Host "========================================================" -ForegroundColor Cyan
Write-Host ""

# 1. Locate Java 21 Runtime
$javaCandidates = @(
    "java",
    "$env:JAVA_HOME\bin\java.exe",
    "C:\Program Files\LibrairiePro\jre\bin\java.exe",
    (Join-Path $PSScriptRoot "..\ElectroMeublePro\installer\package\jre\bin\java.exe"),
    "D:\App\DevAdminPanel\ElectroMeublePro\installer\package\jre\bin\java.exe",
    "D:\android studio\jbr\bin\java.exe"
)

$javaExe = $null
foreach ($cand in $javaCandidates) {
    if (-not $cand) { continue }
    if ($cand -eq "java") {
        $cmd = Get-Command java -ErrorAction SilentlyContinue
        if ($cmd) { $javaExe = "java"; break }
    } elseif (Test-Path $cand) {
        $javaExe = $cand
        break
    }
}

if (-not $javaExe) {
    # Scan standard JDK directories
    $found = Get-ChildItem "C:\Program Files\Eclipse Adoptium\jdk*", "C:\Program Files\Java\jdk*" -ErrorAction SilentlyContinue |
        ForEach-Object { Join-Path $_.FullName "bin\java.exe" } |
        Where-Object { Test-Path $_ } |
        Select-Object -First 1
    if ($found) { $javaExe = $found }
}

if (-not $javaExe) {
    Write-Host "[ERROR] Java 21 runtime not found! Please install OpenJDK 21 or set JAVA_HOME." -ForegroundColor Red
    exit 1
}

Write-Host "[INFO] Using Java: $javaExe" -ForegroundColor DarkGray

# 2. Check if Backend is already active on port 8095
$backendRunning = $false
try {
    $res = Invoke-RestMethod -Uri "http://localhost:8095/actuator/health" -TimeoutSec 2 -ErrorAction SilentlyContinue
    if ($res.status -eq "UP") { $backendRunning = $true }
} catch {}

if (-not $backendRunning) {
    Write-Host "[1/2] Starting PhonePro Server on port 8095..." -ForegroundColor Yellow
    $jarPath = Join-Path $PSScriptRoot "backend\target\phonepro-backend-1.0.0-SNAPSHOT-exec.jar"
    if (-not (Test-Path $jarPath)) {
        Write-Host "[ERROR] Executable JAR not found at: $jarPath" -ForegroundColor Red
        exit 1
    }

    $backendCmd = "/c title PhonePro Server & cd /d `"$PSScriptRoot\backend`" && `"$javaExe`" -jar `"$jarPath`""
    Start-Process -FilePath "cmd.exe" -ArgumentList $backendCmd -WindowStyle Minimized

    $attempts = 0
    while (-not $backendRunning -and $attempts -lt 40) {
        Start-Sleep -Seconds 1
        $attempts++
        Write-Host "." -NoNewline -ForegroundColor Yellow
        try {
            $check = Invoke-RestMethod -Uri "http://localhost:8095/actuator/health" -TimeoutSec 2 -ErrorAction SilentlyContinue
            if ($check.status -eq "UP") { $backendRunning = $true }
        } catch {}
    }
    Write-Host ""
}

if ($backendRunning) {
    Write-Host "[1/2] PhonePro Backend is UP and running on http://localhost:8095" -ForegroundColor Green
} else {
    Write-Host "[WARN] Backend taking longer than expected to start..." -ForegroundColor Yellow
}

# 3. Launch UI in App Mode (MS Edge) or default browser
Write-Host "[2/2] Launching PhonePro UI..." -ForegroundColor Cyan
$edgeCandidates = @(
    "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe",
    "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe"
)
$edgeExe = $edgeCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1

# Determine launch target (login.html if first run / unregistered, else index.html)
$launchUrl = "http://localhost:8095/login.html"
try {
    $authStatus = Invoke-RestMethod -Uri "http://localhost:8095/api/v1/auth/status" -TimeoutSec 2 -ErrorAction SilentlyContinue
    if ($authStatus.registered -and ($authStatus.trialActive -or $authStatus.plan -eq "PRO_LIFETIME" -or $authStatus.plan -eq "PRO_365_DAYS")) {
        $launchUrl = "http://localhost:8095/index.html"
    }
} catch {}

if ($edgeExe) {
    Start-Process -FilePath $edgeExe -ArgumentList "--app=$launchUrl"
} else {
    Start-Process $launchUrl
}

Write-Host "PhonePro launched successfully!" -ForegroundColor Green
