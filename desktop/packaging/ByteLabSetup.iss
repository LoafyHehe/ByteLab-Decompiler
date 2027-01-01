; Inno Setup script for ByteLab Windows x64 Desktop GUI Installer
; Uses PrivilegesRequired=lowest for clean installation on standard Windows accounts and Winlator/Wine.

#ifndef AppVersion
  #define AppVersion "0.0.4"
#endif

#ifndef AppImageDir
  #define AppImageDir "..\build\jpackage-out\ByteLab"
#endif

#ifndef OutputDir
  #define OutputDir "..\build\installer"
#endif

[Setup]
AppId={{9B7C5E4D-6F34-4D28-9B4E-31D8B647A5E1}
AppName=ByteLab
AppVersion={#AppVersion}
AppPublisher=LoafyHehe / ByteLab Contributors
AppCopyright=Copyright (C) 2027 LoafyHehe
LicenseFile=..\..\LICENSE
DefaultDirName={localappdata}\Programs\ByteLab
DefaultGroupName=ByteLab
AllowNoIcons=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir={#OutputDir}
OutputBaseFilename=ByteLab-Windows-x64-Setup
Compression=lzma2/normal
SolidCompression=yes
WizardStyle=modern
UninstallDisplayIcon={app}\ByteLab.exe

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
Source: "{#AppImageDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\ByteLab"; Filename: "{app}\ByteLab.exe"; WorkingDir: "{app}"
Name: "{autodesktop}\ByteLab"; Filename: "{app}\ByteLab.exe"; WorkingDir: "{app}"; Tasks: desktopicon

[Run]
Filename: "{app}\ByteLab.exe"; WorkingDir: "{app}"; Description: "{cm:LaunchProgram,ByteLab}"; Flags: nowait postinstall skipifsilent
