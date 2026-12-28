# Makes the Windows installer from the zip Turtle ships, so both hold the same files.
#
#   pwsh turtle/scripts/make-windows-setup.ps1 <Turtle-windows-x64.zip> <folder for the installer>
#
# Needs Inno Setup 6, which GitHub's Windows machines have. The installer itself is turtle/windows/Turtle.iss.
param(
    [Parameter(Mandatory = $true)][string]$Zip,
    [Parameter(Mandatory = $true)][string]$Output
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$compiler = @("${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe", "$env:ProgramFiles\Inno Setup 6\ISCC.exe", "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe") |
    Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
if (-not $compiler) { throw 'Inno Setup 6 is not installed (https://jrsoftware.org/isinfo.php).' }

$work = Join-Path ([IO.Path]::GetTempPath()) ('turtle-setup-' + [Guid]::NewGuid().ToString('N'))
try {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [IO.Compression.ZipFile]::ExtractToDirectory((Resolve-Path $Zip).Path, $work)
    foreach ($needed in 'Turtle.exe', 'install-manifest.json', 'app\Turtle.cfg') {
        if (-not (Test-Path -LiteralPath (Join-Path $work $needed) -PathType Leaf)) { throw "$Zip has no $needed." }
    }
    # A zip only keeps local time. These are the times the start-up cache was made with (TurtleStartCache.FILE_TIME_MS).
    $fileTime = [DateTime]::new(1980, 2, 1, 0, 0, 0, [DateTimeKind]::Utc)
    foreach ($file in @(Get-ChildItem -LiteralPath (Join-Path $work 'app') -Filter *.jar) + @(Get-Item -LiteralPath (Join-Path $work 'runtime\lib\modules'))) {
        $file.LastWriteTimeUtc = $fileTime
    }

    New-Item -ItemType Directory -Force -Path $Output | Out-Null
    $folder = (Resolve-Path $Output).Path
    $version = (Get-Item -LiteralPath (Join-Path $work 'Turtle.exe')).VersionInfo.FileVersion
    & $compiler /Qp "/DAppVersion=$version" "/DSource=$work" "/DOutput=$folder" "/DIcon=$root\desktopApp\src\desktopMain\resources\logo.ico" "$root\turtle\windows\Turtle.iss"
    if ($LASTEXITCODE -ne 0) { throw "Inno Setup stopped with $LASTEXITCODE." }
    $setup = Get-Item -LiteralPath (Join-Path $folder 'Turtle-windows-x64-setup.exe')
    Write-Host "Wrote $($setup.FullName) for $version ($([math]::Round($setup.Length / 1MB)) MB)."
}
finally {
    if (Test-Path -LiteralPath $work) { Remove-Item -LiteralPath $work -Recurse -Force }
}
