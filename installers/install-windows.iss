; =============================================================================
; Mini-SWG v1.0.0 - Inno Setup Script (autocontenido)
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

[Files]
; Instalador (interno)
Source: "install-windows-simple.ps1"; DestDir: "{app}"; Flags: ignoreversion
; Código fuente (autocontenido, no depende de GitHub)
Source: "..\mini-swg\*"; DestDir: "{app}\mini-swg"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "..\local-dns-proxy\*"; DestDir: "{app}\local-dns-proxy"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\install-windows-simple.ps1"
Name: "{group}\{cm:UninstallProgram,{#MyAppName}}"; Filename: "{uninstallexe}"

[Run]
Filename: "powershell.exe"; Parameters: "-ExecutionPolicy Bypass -NoExit -File ""{app}\install-windows-simple.ps1"""; Description: "Instalar y ejecutar Mini-SWG"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
Type: filesandordirs; Name: "{app}"

[Code]
function InitializeSetup(): Boolean;
begin
  Result := True;
end;
