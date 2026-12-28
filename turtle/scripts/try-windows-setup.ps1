# Installs, opens, updates and removes Turtle with the real installer, and stops at the first thing that is off.
#
#   pwsh turtle/scripts/try-windows-setup.ps1 <Turtle-windows-x64-setup.exe> <Turtle-windows-x64.zip>
#
# Only on GitHub's machines: it uses the real Start menu, "Installed apps" and data folder of whoever runs it.
param(
    [Parameter(Mandatory = $true)][string]$Setup,
    [Parameter(Mandatory = $true)][string]$Zip
)

$ErrorActionPreference = 'Stop'
if (-not $env:GITHUB_ACTIONS) { throw 'This would install and remove Turtle for real. It only runs on GitHub.' }
Add-Type -AssemblyName System.IO.Compression.FileSystem

$home_ = Join-Path $env:LOCALAPPDATA 'Programs\Turtle'
$exe = Join-Path $home_ 'Turtle.exe'
$data = Join-Path $env:LOCALAPPDATA 'TurtlePlayer'
$entry = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\Turtle.Desktop_is1'
$startMenu = Join-Path ([Environment]::GetFolderPath('Programs')) 'Turtle.lnk'
$desktop = Join-Path ([Environment]::GetFolderPath('Desktop')) 'Turtle.lnk'
$logs = Join-Path ([IO.Path]::GetTempPath()) 'turtle-setup-logs'
New-Item -ItemType Directory -Force -Path $logs | Out-Null

function Confirm-That([bool]$fine, [string]$what) {
    if (-not $fine) { throw "Not right: $what" }
    Write-Host "ok  $what"
}
function Wait-Until([scriptblock]$test, [int]$seconds) {
    $until = [DateTime]::UtcNow.AddSeconds($seconds)
    while ([DateTime]::UtcNow -lt $until) { if (& $test) { return $true }; Start-Sleep -Milliseconds 500 }
    [bool](& $test)
}
function Invoke-Quietly([string]$file, [string]$name, [string[]]$more) {
    $process = Start-Process -FilePath $file -PassThru -ArgumentList (@('/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', "/LOG=`"$logs\$name.log`"") + $more)
    $null = $process.Handle
    if (-not $process.WaitForExit(300000)) { $process.Kill(); throw "$name did not finish in five minutes." }
    $process.ExitCode
}
function Get-Turtle { @(Get-Process -Name Turtle -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $exe }) }
function Open-Turtle {
    Start-Process -FilePath $exe -WorkingDirectory $home_
    Confirm-That (Wait-Until { (Get-Turtle | Where-Object { $_.MainWindowHandle -ne 0 }).Count -gt 0 } 90) 'Turtle opens and shows a window'
}

try {
    $setupPath = (Resolve-Path $Setup).Path
    $version = (Get-Content (Join-Path $PSScriptRoot '..\branding.properties') | Where-Object { $_ -like 'version=*' }).Substring(8).Trim()

    # A listener past the first-run screens, with a file of their own that has to survive all of this.
    New-Item -ItemType Directory -Force -Path "$data\config\metrolist", "$data\data" | Out-Null
    [IO.File]::WriteAllLines("$data\config\metrolist\settings.properties", [string[]]@('desktopOnboardingComplete=true', 'checkForUpdates=false'))
    Set-Content -LiteralPath "$data\data\mine.txt" 'mine'

    # A folder with someone's files in it is refused and left alone.
    $other = Join-Path $logs 'not-turtle'
    New-Item -ItemType Directory -Force -Path "$other\app" | Out-Null
    Set-Content -LiteralPath "$other\app\holiday.txt" 'keep'
    $code = Invoke-Quietly $setupPath 'refuse' @("/DIR=`"$other`"")
    Confirm-That ($code -ne 0 -and (Test-Path -LiteralPath "$other\app\holiday.txt") -and -not (Test-Path -LiteralPath "$other\Turtle.exe")) 'a folder with other files in it is refused'

    Confirm-That ((Invoke-Quietly $setupPath 'install' @()) -eq 0) 'it installs'
    Confirm-That ((Get-Item -LiteralPath $exe).VersionInfo.FileVersion -eq $version) "Turtle.exe is $version"
    Confirm-That ((Test-Path -LiteralPath $startMenu) -and (Test-Path -LiteralPath $desktop)) 'it is in the Start menu and on the desktop'
    $listed = Get-ItemProperty -LiteralPath $entry
    Confirm-That ($listed.DisplayName -eq 'Turtle' -and $listed.DisplayVersion -eq $version -and $listed.Publisher -eq 'Turtle') 'Installed apps lists Turtle'

    # The same files as the zip, and the times Java wants.
    $zipFolder = Join-Path $logs 'zip'
    [IO.Compression.ZipFile]::ExtractToDirectory((Resolve-Path $Zip).Path, $zipFolder)
    $shipped = @(Get-ChildItem -LiteralPath $zipFolder -Recurse -File -Force)
    $wrong = @($shipped | Where-Object {
        $installed = Join-Path $home_ $_.FullName.Substring($zipFolder.Length + 1)
        -not (Test-Path -LiteralPath $installed) -or (Get-FileHash -LiteralPath $installed).Hash -ne (Get-FileHash -LiteralPath $_.FullName).Hash
    })
    Confirm-That ($shipped.Count -gt 50 -and $wrong.Count -eq 0) "all $($shipped.Count) files are the zip's"
    $fileTime = [DateTime]::new(1980, 2, 1, 0, 0, 0, [DateTimeKind]::Utc)
    Confirm-That (@(Get-ChildItem -LiteralPath "$home_\app" -Filter *.jar | Where-Object { $_.LastWriteTimeUtc -ne $fileTime }).Count -eq 0) 'the start-up cache will be accepted'

    # Turtle updating itself in there, as it does in an unzipped folder: a waiting update goes in when it closes.
    New-Item -ItemType Directory -Force -Path "$home_\.turtle-update" | Out-Null
    Copy-Item -LiteralPath $zipFolder -Destination "$home_\.turtle-update\new" -Recurse
    Set-Content -LiteralPath "$home_\.turtle-update\new\app\from-the-update.txt" 'new'
    [IO.File]::WriteAllText("$home_\.turtle-update\staged-version", '99.0.0')
    Set-ItemProperty -LiteralPath $entry -Name DisplayVersion -Value '0.0.1'
    Open-Turtle
    Confirm-That (Wait-Until { (Get-ItemProperty -LiteralPath $entry).DisplayVersion -eq $version } 60) 'Installed apps shows the version that runs'
    Start-Sleep -Seconds 10
    Get-Turtle | ForEach-Object { $null = $_.CloseMainWindow() }
    Confirm-That (Wait-Until { (Get-Turtle).Count -eq 0 } 60) 'Turtle closes'
    Confirm-That (Wait-Until { Test-Path -LiteralPath "$home_\app\from-the-update.txt" } 60) 'its own update goes in'
    Confirm-That (Wait-Until { -not (Test-Path -LiteralPath "$home_\.turtle-update\staged-version") } 60) 'and finishes'

    # Setup run again over an open Turtle that has another update waiting.
    Start-Sleep -Seconds 3
    New-Item -ItemType Directory -Force -Path "$home_\.turtle-update\new" | Out-Null
    [IO.File]::WriteAllText("$home_\.turtle-update\staged-version", '99.0.0')
    Open-Turtle
    Start-Sleep -Seconds 5
    Confirm-That ((Invoke-Quietly $setupPath 'again' @()) -eq 0) 'it installs over an open Turtle'
    Confirm-That (-not (Test-Path -LiteralPath "$home_\app\from-the-update.txt") -and -not (Test-Path -LiteralPath "$home_\.turtle-update\staged-version")) 'nothing old is left behind'
    Open-Turtle

    # Removed while it is open.
    Confirm-That (Wait-Until { (Test-Path 'HKCU:\Software\Classes\metrolist') -and (Test-Path 'HKCU:\Software\Classes\AppUserModelId\Turtle.Desktop') } 30) 'Turtle told Windows about itself'
    Confirm-That ((Invoke-Quietly "$home_\unins000.exe" 'uninstall' @()) -eq 0) 'it uninstalls while Turtle is open'
    Confirm-That (Wait-Until { -not (Test-Path -LiteralPath $home_) } 60) 'its folder is gone'
    Confirm-That (-not (Test-Path -LiteralPath $startMenu) -and -not (Test-Path -LiteralPath $desktop) -and -not (Test-Path -LiteralPath $entry)) 'so are the shortcuts and the Installed apps entry'
    Confirm-That (-not (Test-Path 'HKCU:\Software\Classes\metrolist') -and -not (Test-Path 'HKCU:\Software\Classes\AppUserModelId\Turtle.Desktop')) 'and what Turtle told Windows about itself'
    Confirm-That ((Get-Content -LiteralPath "$data\data\mine.txt") -eq 'mine') "the listener's own data is still there"
    Write-Host 'The installer works.'
}
catch {
    Get-ChildItem -LiteralPath $logs -Filter *.log | ForEach-Object { Write-Host "--- $($_.Name)"; Get-Content -LiteralPath $_.FullName -Tail 40 }
    if (Test-Path -LiteralPath $home_) { Write-Host '--- left in the folder'; Get-ChildItem -LiteralPath $home_ -Force | ForEach-Object Name; Get-Content -LiteralPath "$home_\.turtle-update\update.log" -ErrorAction SilentlyContinue }
    throw
}
