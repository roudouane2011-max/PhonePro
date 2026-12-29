# PhonePro client launcher (EL GOLEA DEV) - ASCII only, PS 5.1 safe.
param([switch]$NoBrowser)
# First run: generates a per-install secrets file at data\secrets.env.
# Upgrade rule: if a database already exists but no secrets file, the LEGACY
# values below (shipped publicly up to v1.2.0) are written instead, so data
# encrypted by older installs stays readable. Fresh installs never use them.
$ErrorActionPreference = 'SilentlyContinue'
$install = $PSScriptRoot
$dataDir = Join-Path $install 'data'
$secretsFile = Join-Path $dataDir 'secrets.env'
$RELAY_TOKEN = 'MIW5ymWCVPuVeXn49K1EnghyIQZEEAedI8lmQ2HsQkl7gLAg'
$UPDATE_TOKEN = '7tw21FRCoCKOfyZcpsxl7FONnmD8WPwwWovOsAHnyK1HdLO'
$dbFile = Join-Path $dataDir 'phonepro.db'
$LEGACY_ENC = 'ElGoleaDevSecureKey2026AlgeriaPhoneProStoreEncrypted!'
$LEGACY_JWT = 'PhoneProProductionSecretKeyForRetailStoresAlgeria2026ELGOLEADEV'
$LEGACY_SALT = 'SaltPinElGolea2026!'

function New-Secret([int]$len) {
  $bytes = New-Object byte[] 64
  ([Security.Cryptography.RandomNumberGenerator]::Create()).GetBytes($bytes)
  $s = [Convert]::ToBase64String($bytes) -replace '[^A-Za-z0-9]', ''
  return $s.Substring(0, [Math]::Min($len, $s.Length))
}

if (-not (Test-Path $dataDir)) { New-Item -ItemType Directory -Force -Path $dataDir | Out-Null }

if (-not (Test-Path $secretsFile)) {
  $pubKey = ''
  $pubFile = Join-Path $install 'assets\devcenter-public-key.txt'
  if (Test-Path $pubFile) { $pubKey = (Get-Content -LiteralPath $pubFile -Raw).Trim() }
  if (Test-Path $dbFile) {
    $enc = $LEGACY_ENC; $jwt = $LEGACY_JWT; $salt = $LEGACY_SALT
  } else {
    $enc = New-Secret 48; $jwt = New-Secret 64; $salt = New-Secret 32
  }
  $lines = @(
    ('JWT_SECRET=' + $jwt),
    ('DATA_ENCRYPTION_KEY=' + $enc),
    ('EMERGENCY_PIN_SALT=' + $salt),
    ('LICENSE_SIGNING_SALT=' + (New-Secret 44)),
    'ALLOW_OFFLINE_TRIAL=true',
    'DEVCENTER_URL=https://api.elgoleadevl.com',
    'PHONEPRO_MAIL_TRANSPORT=devcenter',
    ('DEVCENTER_MAIL_TOKEN=' + $RELAY_TOKEN),
    ('PHONEPRO_UPDATE_TOKEN=' + $UPDATE_TOKEN),
    ('DEVCENTER_PUBLIC_KEY=' + $pubKey)
  )
  [IO.File]::WriteAllText($secretsFile, ($lines -join "`r`n") + "`r`n", (New-Object System.Text.UTF8Encoding($false)))
}

# Central mail upgrade: installs created before the relay existed get the
# relay lines appended - unless they already chose a transport or run their
# own SMTP mailbox (those keep working untouched).
if (Test-Path $secretsFile) {
  $existing = Get-Content -LiteralPath $secretsFile -Raw
  if (($existing -notmatch 'PHONEPRO_MAIL_TRANSPORT') -and ($existing -notmatch 'MAIL_USERNAME')) {
    [IO.File]::AppendAllText($secretsFile, ('PHONEPRO_MAIL_TRANSPORT=devcenter' + "`r`n" + 'DEVCENTER_MAIL_TOKEN=' + $RELAY_TOKEN + "`r`n"), (New-Object System.Text.UTF8Encoding($false)))
  }
}

# Remote-update channel: installs created before it existed get the
# update token line appended - only when the key is absent, never
# overwritten (same discipline as the mail relay upgrade above).
if (Test-Path $secretsFile) {
  $existingUpd = Get-Content -LiteralPath $secretsFile -Raw
  if ($existingUpd -notmatch 'PHONEPRO_UPDATE_TOKEN') {
    [IO.File]::AppendAllText($secretsFile, ('PHONEPRO_UPDATE_TOKEN=' + $UPDATE_TOKEN + "`r`n"), (New-Object System.Text.UTF8Encoding($false)))
  }
}

# Desktop auto-login secret: the hardened local-desktop-token endpoint
# requires a per-install secret header. Installs created before it existed
# get one generated and appended - only when the key is absent, never
# overwritten (same discipline as above). The env load loop below picks it
# up for the backend process, and the launch URL hands it to the page once
# as a #ds= fragment (fragments are never sent to any server).
if (Test-Path $secretsFile) {
  $existingDs = Get-Content -LiteralPath $secretsFile -Raw
  if ($existingDs -notmatch 'DESKTOP_LOCAL_SECRET') {
    [IO.File]::AppendAllText($secretsFile, ('DESKTOP_LOCAL_SECRET=' + (New-Secret 48) + "`r`n"), (New-Object System.Text.UTF8Encoding($false)))
  }
}

# Key rotation upgrade: sync DEVCENTER_PUBLIC_KEY from shipped assets\devcenter-public-key.txt (dc-C)
if (Test-Path $secretsFile) {
  $pubFileUpd = Join-Path $install 'assets\devcenter-public-key.txt'
  if (Test-Path $pubFileUpd) {
    $latestPub = (Get-Content -LiteralPath $pubFileUpd -Raw).Trim()
    if ($latestPub) {
      $secText = Get-Content -LiteralPath $secretsFile -Raw
      if ($secText -match '(?m)^DEVCENTER_PUBLIC_KEY=.*$') {
        $secText = [regex]::Replace($secText, '(?m)^DEVCENTER_PUBLIC_KEY=.*$', ('DEVCENTER_PUBLIC_KEY=' + $latestPub))
      } else {
        $secText = $secText.TrimEnd("`r", "`n") + "`r`nDEVCENTER_PUBLIC_KEY=" + $latestPub + "`r`n"
      }
      [IO.File]::WriteAllText($secretsFile, $secText, (New-Object System.Text.UTF8Encoding($false)))
    }
  }
}

Get-Content -LiteralPath $secretsFile | ForEach-Object {
  if ($_ -match '^\s*([^#=\s]+)\s*=\s*(.*)\s*$') { [Environment]::SetEnvironmentVariable($matches[1], $matches[2].Trim('"'), 'Process') }
}
$env:DB_PATH = $dbFile

$base = 'http://127.0.0.1:8095'
function Test-Up { try { $r = Invoke-WebRequest -Uri "$base/actuator/health" -UseBasicParsing -TimeoutSec 1; return ($r.StatusCode -eq 200) } catch { return $false } }

$logsDir = Join-Path $dataDir 'logs'
if (-not (Test-Path $logsDir)) { New-Item -ItemType Directory -Force -Path $logsDir | Out-Null }
$outLog = Join-Path $logsDir 'backend.log'
$errLog = Join-Path $logsDir 'backend-error.log'

function Show-StartError {
  $msg = -join (@(0x62A,0x639,0x630,0x631,0x20,0x62A,0x634,0x63A,0x64A,0x644,0x20,0x62E,0x627,0x62F,0x645,0x20,0x50,0x68,0x6F,0x6E,0x65,0x50,0x72,0x6F,0x2E,0x20,0x644,0x645,0x20,0x64A,0x633,0x62A,0x62C,0x628,0x20,0x627,0x644,0x62E,0x627,0x62F,0x645,0x20,0x628,0x639,0x62F,0x20,0x627,0x644,0x627,0x646,0x62A,0x638,0x627,0x631,0x2E,0x20,0x631,0x627,0x62C,0x639,0x20,0x645,0x644,0x641,0x627,0x62A,0x20,0x627,0x644,0x633,0x62C,0x644,0x20,0x641,0x64A,0x20,0x645,0x62C,0x644,0x62F,0x20,0x6C,0x6F,0x67,0x73,0x20,0x62F,0x627,0x62E,0x644,0x20,0x645,0x62C,0x644,0x62F,0x20,0x627,0x644,0x628,0x64A,0x627,0x646,0x627,0x62A,0x60C,0x20,0x623,0x648,0x20,0x62A,0x648,0x627,0x635,0x644,0x20,0x645,0x639,0x20,0x627,0x644,0x62F,0x639,0x645,0x20,0x627,0x644,0x641,0x646,0x64A,0x20,0x45,0x4C,0x20,0x47,0x4F,0x4C,0x45,0x41,0x20,0x44,0x45,0x56,0x2E) | ForEach-Object { [char]$_ })
  try {
    Add-Type -AssemblyName System.Windows.Forms
    [System.Windows.Forms.MessageBox]::Show($msg, 'PhonePro', 'OK', 'Error') | Out-Null
  } catch {}
}

$up = Test-Up
if (-not $up) {
  $java = $null
  $bundledW = Join-Path $install 'runtime\bin\javaw.exe'
  $bundled = Join-Path $install 'runtime\bin\java.exe'
  if (Test-Path $bundledW) { $java = $bundledW }
  elseif (Test-Path $bundled) { $java = $bundled }
  if (-not $java) { $jc = Get-Command javaw -ErrorAction SilentlyContinue; if ($jc) { $java = $jc.Source } }
  if (-not $java) { $jc = Get-Command java -ErrorAction SilentlyContinue; if ($jc) { $java = $jc.Source } }
  if (-not $java) { foreach ($p in 'C:\Program Files\Java\jdk-21.0.12.1\bin\javaw.exe','C:\Program Files\Java\jdk-21.0.12.1\bin\java.exe') { if (Test-Path $p) { $java = $p; break } } }
  if (-not $java) { $d = Get-ChildItem 'C:\Program Files\Java','C:\Program Files\Eclipse Adoptium' -Directory -ErrorAction SilentlyContinue | Select-Object -First 1; if ($d) { $cand = Join-Path $d.FullName 'bin\javaw.exe'; if (-not (Test-Path $cand)) { $cand = Join-Path $d.FullName 'bin\java.exe' }; if (Test-Path $cand) { $java = $cand } } }
  $jar = Join-Path $install 'backend\phonepro-backend.jar'
  $proc = $null
  if ($java -and (Test-Path $jar)) {
    $proc = Start-Process -FilePath $java -ArgumentList '-Dfile.encoding=UTF-8', '-jar', $jar -WorkingDirectory $install -WindowStyle Hidden -RedirectStandardOutput $outLog -RedirectStandardError $errLog -PassThru
  } else {
    Add-Content -LiteralPath $errLog -Value ('[' + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss') + '] Launcher: Java runtime or backend jar not found (java=' + $java + ', jar exists=' + (Test-Path $jar) + ')')
  }
  if ($proc) {
    for ($i = 0; $i -lt 480; $i++) {
      if (Test-Up) { $up = $true; break }
      if ($proc.HasExited) { break }
      Start-Sleep -Milliseconds 250
    }
    if (-not $up) { $up = Test-Up }
  }
}

if ($up -and -not $NoBrowser) {
  $url = "$base/index.html"
  if ($env:DESKTOP_LOCAL_SECRET) { $url = $url + '#ds=' + $env:DESKTOP_LOCAL_SECRET }
  $edge = $null
  foreach ($p in "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe", "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe") { if (Test-Path $p) { $edge = $p; break } }
  if ($edge) { Start-Process -FilePath $edge -ArgumentList "--app=$url" } else { Start-Process $url }
} elseif (-not $up) {
  Show-StartError
}
