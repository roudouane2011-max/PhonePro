@echo off
chcp 65001 >nul
setlocal

title PhonePro ERP ^& Repair Workshop Launcher

echo.
echo ========================================================
echo    PhonePro - Mobile Phone ERP ^& Repair Workshop
echo ========================================================
echo.

set "SCRIPT_DIR=%~dp0"
set "JAR_FILE=%SCRIPT_DIR%backend\target\phonepro-backend-1.0.0-SNAPSHOT-exec.jar"

REM 1. Locate Java 21 Runtime
set "JAVA_EXE="
where java.exe >nul 2>nul && set "JAVA_EXE=java"
if not defined JAVA_EXE if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
if not defined JAVA_EXE if exist "C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot\bin\java.exe" set "JAVA_EXE=C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot\bin\java.exe"
if not defined JAVA_EXE if exist "C:\Program Files\LibrairiePro\jre\bin\java.exe" set "JAVA_EXE=C:\Program Files\LibrairiePro\jre\bin\java.exe"
if not defined JAVA_EXE if exist "%SCRIPT_DIR%..\ElectroMeublePro\installer\package\jre\bin\java.exe" set "JAVA_EXE=%SCRIPT_DIR%..\ElectroMeublePro\installer\package\jre\bin\java.exe"
if not defined JAVA_EXE if exist "D:\App\DevAdminPanel\ElectroMeublePro\installer\package\jre\bin\java.exe" set "JAVA_EXE=D:\App\DevAdminPanel\ElectroMeublePro\installer\package\jre\bin\java.exe"
if not defined JAVA_EXE if exist "D:\android studio\jbr\bin\java.exe" set "JAVA_EXE=D:\android studio\jbr\bin\java.exe"

if not defined JAVA_EXE (
    echo [ERROR] Java 21 runtime not found!
    echo Please install OpenJDK 21 or set JAVA_HOME.
    pause
    exit /b 1
)

REM 2. Check if backend is already running on port 8095
powershell -NoProfile -Command "try { $r = Invoke-WebRequest 'http://localhost:8095/actuator/health' -UseBasicParsing -TimeoutSec 2; exit 0 } catch { exit 1 }"
if errorlevel 1 (
    echo [INFO] Starting PhonePro Server on port 8095...
    if exist "%JAR_FILE%" (
        start "PhonePro Server" /min "%JAVA_EXE%" -jar "%JAR_FILE%"
        echo [INFO] Waiting for server initialization...
        powershell -NoProfile -Command "$ok=$false; for ($i=0; $i -lt 40; $i++) { try { $r = Invoke-WebRequest 'http://localhost:8095/actuator/health' -UseBasicParsing -TimeoutSec 2; if ($r.StatusCode -eq 200) { $ok=$true; break } } catch {}; Start-Sleep -Seconds 1 }; if (-not $ok) { exit 1 }"
    ) else (
        echo [ERROR] JAR file not found at: %JAR_FILE%
        pause
        exit /b 1
    )
) else (
    echo [INFO] Server is already running on port 8095!
)

REM 3. Determine Launch Target (login.html vs index.html)
set "START_URL=http://localhost:8095/login.html"
for /f "delims=" %%I in ('powershell -NoProfile -Command "try { $s = Invoke-RestMethod 'http://localhost:8095/api/v1/auth/status' -TimeoutSec 2; if ($s.registered -and ($s.trialActive -or $s.plan -eq 'PRO_LIFETIME' -or $s.plan -eq 'PRO_365_DAYS')) { 'http://localhost:8095/index.html' } else { 'http://localhost:8095/login.html' } } catch { 'http://localhost:8095/login.html' }"') do set "START_URL=%%I"

REM 4. Launch Client UI in native window (MS Edge App Mode)
set "EDGE_EXE="
if exist "%ProgramFiles(x86)%\Microsoft\Edge\Application\msedge.exe" (
    set "EDGE_EXE=%ProgramFiles(x86)%\Microsoft\Edge\Application\msedge.exe"
) else if exist "%ProgramFiles%\Microsoft\Edge\Application\msedge.exe" (
    set "EDGE_EXE=%ProgramFiles%\Microsoft\Edge\Application\msedge.exe"
) else if exist "%ProgramFiles%\Google\Chrome\Application\chrome.exe" (
    set "EDGE_EXE=%ProgramFiles%\Google\Chrome\Application\chrome.exe"
) else if exist "%ProgramFiles(x86)%\Google\Chrome\Application\chrome.exe" (
    set "EDGE_EXE=%ProgramFiles(x86)%\Google\Chrome\Application\chrome.exe"
) else if exist "%LocalAppData%\Google\Chrome\Application\chrome.exe" (
    set "EDGE_EXE=%LocalAppData%\Google\Chrome\Application\chrome.exe"
)

if defined EDGE_EXE (
    echo [INFO] Launching PhonePro in App Mode: %START_URL%
    start "" "%EDGE_EXE%" --app="%START_URL%"
) else (
    echo [INFO] Launching PhonePro in default browser: %START_URL%
    start "" "%START_URL%"
)

exit /b 0
