; =============================================================================
; Mini-SWG v1.0.0 - Inno Setup Script
; Genera un instalador .exe profesional para Windows (sin Docker)
; Compilar con: iscc install-windows.iss
; =============================================================================

#define MyAppName "Mini-SWG"
#define MyAppVersion "1.0.0"
#define MyAppPublisher "DevMaker-face"
#define MyAppURL "https://github.com/DevMaker-face/anti-phish"
#define MyAppExeName "mini-swg-installer.exe"

[Setup]
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
AppPublisherURL={#MyAppURL}
AppSupportURL={#MyAppURL}
AppUpdatesURL={#MyAppURL}
DefaultDirName={autopf}\{#MyAppName}
DefaultGroupName={#MyAppName}
AllowNoIcons=yes
LicenseFile=../LICENSE
OutputDir=installers/dist
OutputBaseFilename=mini-swg-setup-v{#MyAppVersion}-windows
Compression=lzma
SolidCompression=yes
WizardStyle=modern
PrivilegesRequired=admin

[Languages]
Name: "spanish"; MessagesFile: "compiler:Languages\Spanish.isl"
Name: "english"; MessagesFile: "compiler:default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked
Name: "quicklaunchicon"; Description: "{cm:CreateQuickLaunchIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
; Instalador PowerShell simple (recomendado)
Source: "install-windows-simple.ps1"; DestDir: "{app}"; Flags: ignoreversion

; Instalador PowerShell GUI (avanzado, puede tener problemas en PowerShell 5.1)
Source: "install-windows-gui.ps1"; DestDir: "{app}"; Flags: ignoreversion

; Script de verificación
Source: "verify-install.ps1"; DestDir: "{app}"; Flags: ignoreversion skipifsourcedoesntexist
; (verificar si existe, si no se omite)

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\install-windows-gui.ps1"
Name: "{group}\{cm:UninstallProgram,{#MyAppName}}"; Filename: "{uninstallexe}"

[Run]
Filename: "powershell.exe"; Parameters: "-ExecutionPolicy Bypass -NoExit -File ""{app}\install-windows-simple.ps1"""; Description: "Lanzar Mini-SWG Instalador (Simple)"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
Type: filesandordirs; Name: "{app}"

[Code]
function InitializeSetup(): Boolean;
begin
  Result := True;
end;
