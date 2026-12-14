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
AppId={{{E4F2A1B3-C5D6-4E7F-8A9B-0C1D2E3F4A5B}}}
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
OutputBaseFilename=mini-swg-installer-v{#MyAppVersion}-windows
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
; Instalador PowerShell GUI
Source: "install-windows-gui.ps1"; DestDir: "{app}"; Flags: ignoreversion

; Código fuente de Mini-SWG (descargado también durante la instalación, pero incluyemos lo esencial)
Source: "..\mini-swg\*"; DestDir: "{app}\mini-swg"; Flags: ignoreversion recursesubdirs createsubdirs

; Scripts de utilidad
Source: "verify-install.ps1"; DestDir: "{app}"; Flags: ignoreversion
; (verificar si existe, si no se omite)

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\install-windows-gui.ps1"
Name: "{group}\{cm:UninstallProgram,{#MyAppName}}"; Filename: "{uninstallexe}"
Name: "{desktop}\{#MyAppName}"; Filename: "{app}\install-windows-gui.ps1"; Tasks: desktopicon

[Run]
Filename: "{app}\install-windows-gui.ps1"; Description: "{cm:LaunchProgram,{#StringChange(MyAppName, '&', '&&')}}"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
Type: filesandordirs; Name: "{app}"

[Code]
function InitializeSetup(): Boolean;
begin
  Result := True;
end;
