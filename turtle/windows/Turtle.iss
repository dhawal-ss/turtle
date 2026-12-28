; Turtle's Windows installer (Inno Setup 6). Built by turtle/scripts/make-windows-setup.ps1 from the
; same files as Turtle-windows-x64.zip; how it behaves is in turtle/docs/release.md, "The Windows installer".
;
; It installs for one person, without admin rights, into a folder Turtle can write to, so Turtle's own
; updater (TurtleSelfUpdate.kt) works there as it does in an unzipped folder. That updater replaces
; "app" and "runtime" behind this installer's back, which is why both are removed as whole folders here.

#ifndef AppVersion
  #error Pass /DAppVersion, /DSource, /DOutput and /DIcon (turtle/scripts/make-windows-setup.ps1 does)
#endif

[Setup]
; Never change AppId: Windows would list a second Turtle. TurtleWindowsInstall.kt knows it too.
AppId=Turtle.Desktop
AppName=Turtle
AppVersion={#AppVersion}
AppPublisher=Turtle
AppPublisherURL=https://github.com/dhawal-ss/turtle
AppSupportURL=https://github.com/dhawal-ss/turtle/issues
AppUpdatesURL=https://github.com/dhawal-ss/turtle/releases
UninstallDisplayName=Turtle
UninstallDisplayIcon={app}\Turtle.exe
VersionInfoVersion={#AppVersion}
VersionInfoCompany=Turtle
VersionInfoDescription=Turtle Setup
VersionInfoProductName=Turtle

PrivilegesRequired=lowest
DefaultDirName={autopf}\Turtle
DisableProgramGroupPage=yes
MinVersion=10.0
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible

; A Turtle that is open, or left behind without a window, is closed first: its files are in use.
CloseApplications=force
RestartApplications=no

; The start-up cache needs the files' exact times (TurtleStartCache.kt), in every time zone.
TimeStampsInUTC=yes
Compression=lzma2/max
SolidCompression=yes
LZMAUseSeparateProcess=yes
WizardStyle=modern
SetupIconFile={#Icon}
OutputDir={#Output}
OutputBaseFilename=Turtle-windows-x64-setup

[Tasks]
Name: desktopicon; Description: "Put Turtle on the desktop"

[InstallDelete]
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"

[Files]
Source: "{#Source}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
; The id is the running app's own (nucleus-app.properties), so a pinned Turtle and an open one are one button.
Name: "{autoprograms}\Turtle"; Filename: "{app}\Turtle.exe"; WorkingDir: "{app}"; AppUserModelID: "Turtle.Desktop"
Name: "{autodesktop}\Turtle"; Filename: "{app}\Turtle.exe"; WorkingDir: "{app}"; AppUserModelID: "Turtle.Desktop"; Tasks: desktopicon

[Run]
Filename: "{app}\Turtle.exe"; WorkingDir: "{app}"; Description: "Open Turtle"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; Only what Turtle ships and its updater's work folder. A portable copy's own data (.metrolist) stays.
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"
Type: filesandordirs; Name: "{app}\.turtle-update"

[Code]
// "app" and "runtime" are removed whole, so Turtle never goes into a folder that holds something else.
function FolderProblem(const Dir: String): String;
var
  Found: TFindRec;
begin
  Result := '';
  if FileExists(AddBackslash(Dir) + 'install-manifest.json') or FileExists(AddBackslash(Dir) + 'unins000.exe') then
    Exit;
  if FindFirst(AddBackslash(Dir) + '*', Found) then
  try
    repeat
      if (Found.Name <> '.') and (Found.Name <> '..') then
      begin
        Result := 'There are other files in ' + Dir + '. Please pick an empty folder, or a new one.';
        Exit;
      end;
    until not FindNext(Found);
  finally
    FindClose(Found);
  end;
end;

function NextButtonClick(CurPageID: Integer): Boolean;
var
  Problem: String;
begin
  Result := True;
  if CurPageID = wpSelectDir then
  begin
    Problem := FolderProblem(WizardDirValue);
    if Problem <> '' then
    begin
      SuppressibleMsgBox(Problem, mbError, MB_OK, IDOK);
      Result := False;
    end;
  end;
end;

// Runs before Setup closes an open Turtle.
function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  Result := FolderProblem(ExpandConstant('{app}'));
  if Result = '' then
  begin
    // An update waiting for Turtle to close would otherwise go in while Setup writes the same files.
    DeleteFile(ExpandConstant('{app}\.turtle-update\staged-version'));
    DelTree(ExpandConstant('{app}\.turtle-update\new'), True, True, True);
  end;
end;

// Ends the Turtle that runs from this folder, if there is one. Returns how many there were.
function EndTurtle(): Integer;
var
  Locator, Service, Found, Item: Variant;
  I: Integer;
  Path: String;
begin
  Result := 0;
  Locator := CreateOleObject('WbemScripting.SWbemLocator');
  Service := Locator.ConnectServer('.', 'root\CIMV2');
  Found := Service.ExecQuery('SELECT * FROM Win32_Process WHERE Name = "Turtle.exe"');
  for I := 0 to Found.Count - 1 do
  begin
    Item := Found.ItemIndex(I);
    if not VarIsNull(Item.ExecutablePath) then
    begin
      Path := Item.ExecutablePath;
      if CompareText(Path, ExpandConstant('{app}\Turtle.exe')) = 0 then
      begin
        Result := Result + 1;
        Item.Terminate();
      end;
    end;
  end;
end;

// Turtle takes over these link types and its notification name at every start. Another copy's are left alone.
procedure ForgetLinks(const Scheme: String);
var
  Command: String;
begin
  if RegQueryStringValue(HKCU, 'Software\Classes\' + Scheme + '\shell\open\command', '', Command) then
    if Pos(Lowercase(ExpandConstant('{app}\Turtle.exe')), Lowercase(Command)) > 0 then
      RegDeleteKeyIncludingSubkeys(HKCU, 'Software\Classes\' + Scheme);
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
var
  Tries: Integer;
  Icon: String;
begin
  if CurUninstallStep <> usUninstall then
    Exit;
  try
    Tries := 0;
    while (EndTurtle() > 0) and (Tries < 20) do
    begin
      Sleep(500);
      Tries := Tries + 1;
    end;
  except
    // Windows wouldn't say what is running. Files in use are then left, and the uninstaller says so.
    Log('Could not look for a running Turtle: ' + GetExceptionMessage);
  end;
  ForgetLinks('metrolist');
  ForgetLinks('metrolist-auth');
  if RegQueryStringValue(HKCU, 'Software\Classes\AppUserModelId\Turtle.Desktop', 'IconUri', Icon) then
    if Pos(Lowercase(ExpandConstant('{app}\')), Lowercase(Icon)) = 1 then
      RegDeleteKeyIncludingSubkeys(HKCU, 'Software\Classes\AppUserModelId\Turtle.Desktop');
end;
