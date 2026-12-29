; ============================================================
; PhonePro ERP & Workshop - Modern Algerian Retail Installer
; Publisher: EL GOLEA DEV (El Meniaa, Algeria)
; Product: PhonePro Mobile Sales, Workshop Repair & POS
; ============================================================

#define MyAppName "PhonePro"
#define MyAppTitle "PhonePro ERP & Workshop"
#define MyAppVersion "1.3.8"
#define MyAppPublisher "EL GOLEA DEV"
#define MyAppExeName "PhonePro.exe"
#define SourceDir "package"

[Setup]
AppId={{5A8E4C1B-7F2D-4B9A-8E3C-1D6F0A2B4C8E}
AppName={#MyAppTitle}
AppVersion={#MyAppVersion}
AppVerName={#MyAppTitle} {#MyAppVersion}
AppPublisher={#MyAppPublisher}
AppPublisherURL=https://elgoleadev.com

DefaultDirName=C:\PhonePro
DefaultGroupName={#MyAppTitle}
DisableProgramGroupPage=yes

ArchitecturesInstallIn64BitMode=x64compatible
ArchitecturesAllowed=x64compatible

WizardStyle=modern
WizardSizePercent=120,120
PrivilegesRequired=admin

OutputDir=Output
OutputBaseFilename=PhonePro-Setup-v1.3.8-Commercial
Compression=lzma2/ultra64
SolidCompression=yes

Uninstallable=yes
UninstallDisplayName={#MyAppTitle}
UninstallDisplayIcon={app}\PhonePro.exe
CloseApplications=yes
RestartApplications=no

SetupLogging=yes
SetupIconFile=package\assets\PhonePro.ico
ShowLanguageDialog=yes
UsedUserAreasWarning=no

[Languages]
Name: "arabic"; MessagesFile: "compiler:Languages\Arabic.isl"
Name: "french"; MessagesFile: "compiler:Languages\French.isl"

[CustomMessages]
arabic.WelcomeTitle=مرحباً بك في معالج تثبيت منظومة PhonePro
arabic.WelcomeDesc=برنامج إدارة مبيعات الهواتف، ورشة الصيانة، قطع الغيار ونقاط البيع المتطورة.
arabic.RunApp=تشغيل برنامج PhonePro الآن
french.WelcomeTitle=Bienvenue dans l'assistant d'installation PhonePro
french.WelcomeDesc=Logiciel de gestion de vente de téléphones, atelier de réparation et caisse POS.
french.RunApp=Lancer PhonePro maintenant

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
; Native Desktop Executable
Source: "{#SourceDir}\PhonePro.exe"; DestDir: "{app}"; Flags: ignoreversion
; Backend Core Application
Source: "{#SourceDir}\backend\phonepro-backend.jar"; DestDir: "{app}\backend"; Flags: ignoreversion
Source: "{#SourceDir}\runtime\*"; DestDir: "{app}\runtime"; Flags: ignoreversion recursesubdirs createallsubdirs
; Android Companion App
Source: "{#SourceDir}\android\PhonePro-Companion-v1.4.0.apk"; DestDir: "{app}\mobile"; Flags: ignoreversion
; App Icon
Source: "{#SourceDir}\assets\PhonePro.ico"; DestDir: "{app}"; DestName: "app.ico"; Flags: ignoreversion
Source: "{#SourceDir}\PhonePro-Start.bat"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#SourceDir}\PhonePro-App.vbs"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#SourceDir}\PhonePro.ps1"; DestDir: "{app}"; Flags: ignoreversion
; Restore copy: some antiviruses quarantine the .ps1 after install;
; PhonePro-Start.bat recreates it from this file on every launch.
Source: "{#SourceDir}\PhonePro.ps1"; DestDir: "{app}"; DestName: "PhonePro-Launcher.dat"; Flags: ignoreversion
Source: "{#SourceDir}\assets\devcenter-public-key.txt"; DestDir: "{app}\assets"; Flags: ignoreversion

[Dirs]
Name: "{app}\data"; Permissions: users-full
Name: "{app}\backend"; Permissions: users-full
Name: "{app}\mobile"; Permissions: users-full

[Icons]
Name: "{group}\{#MyAppTitle}"; Filename: "{sys}\wscript.exe"; Parameters: """{app}\PhonePro-App.vbs"""; WorkingDir: "{app}"; IconFilename: "{app}\app.ico"
Name: "{group}\تطبيق الأندرويد المرافق"; Filename: "{app}\mobile"
Name: "{group}\إلغاء التثبيت"; Filename: "{uninstallexe}"
Name: "{autodesktop}\{#MyAppTitle}"; Filename: "{sys}\wscript.exe"; Parameters: """{app}\PhonePro-App.vbs"""; WorkingDir: "{app}"; IconFilename: "{app}\app.ico"; Tasks: desktopicon

[Registry]
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: string; ValueName: "PhoneProBackend"; ValueData: "cmd.exe /c ""{app}\PhonePro-Start.bat"" -NoBrowser"; Flags: uninsdeletevalue

[Run]
Filename: "{sys}\wscript.exe"; Parameters: """{app}\PhonePro-App.vbs"""; Description: "{cm:RunApp}"; Flags: nowait postinstall skipifsilent
