# Turns the Windows zip the build makes into the one Turtle ships.
#
# 1. The launcher is Turtle.exe, not Metrolist.exe. The launcher finds its settings by its own name
#    (app\<name>.cfg), so the two are renamed together, and install-manifest.json is told the new name.
# 2. The launcher no longer asks Java to build its own class cache (AutoCreateSharedArchive). On
#    Windows that made the very first start, and the first start after every update, take about
#    30 seconds with no window. Measured on Windows 11 on 6 Dec 2026: 32 s with the options and
#    2.5 s without. Later starts were no faster with the cache (3.1 s against 3.0 s) and used about
#    150 MB more memory.
#
#   pwsh turtle/scripts/name-windows-launcher.ps1 <zip from the build> <zip to ship>
#
# Done here and not in the packaging build so no upstream file changes (turtle/HOOKS.md).
param(
    [Parameter(Mandatory = $true)][string]$Source,
    [Parameter(Mandatory = $true)][string]$Target
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$old = 'Metrolist'
$new = 'Turtle'
$classCache = 'AutoCreateSharedArchive|SharedArchiveFile=|VerifySharedSpaces'
$utf8 = New-Object Text.UTF8Encoding($false)
$work = Join-Path ([IO.Path]::GetTempPath()) ("turtle-launcher-" + [Guid]::NewGuid().ToString('N'))

try {
    [IO.Compression.ZipFile]::ExtractToDirectory((Resolve-Path $Source).Path, $work)

    $exe = Join-Path $work "$old.exe"
    $cfg = Join-Path $work "app\$old.cfg"
    $manifest = Join-Path $work 'install-manifest.json'
    foreach ($needed in @($exe, $cfg, $manifest)) {
        if (-not (Test-Path -LiteralPath $needed -PathType Leaf)) { throw "The zip has no $needed, so its layout changed. Read this script again before shipping." }
    }

    Rename-Item -LiteralPath $exe -NewName "$new.exe"
    Rename-Item -LiteralPath $cfg -NewName "$new.cfg"

    $cfg = Join-Path $work "app\$new.cfg"
    $lines = [IO.File]::ReadAllLines($cfg)
    $kept = @($lines | Where-Object { $_ -notmatch $classCache })
    [IO.File]::WriteAllLines($cfg, $kept, $utf8)
    Write-Host "Took $($lines.Count - $kept.Count) class cache options out of $new.cfg."

    $text = [IO.File]::ReadAllText($manifest)
    $renamed = $text.Replace("`"$old.exe`"", "`"$new.exe`"")
    if ($renamed -eq $text) { throw "install-manifest.json does not name $old.exe as its launcher." }
    [IO.File]::WriteAllText($manifest, $renamed, $utf8)

    $targetPath = [IO.Path]::GetFullPath($Target)
    if (Test-Path -LiteralPath $targetPath) { Remove-Item -LiteralPath $targetPath }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $targetPath) | Out-Null
    # The files sit at the top of the zip, with no folder around them: the updater expects that.
    [IO.Compression.ZipFile]::CreateFromDirectory($work, $targetPath, [IO.Compression.CompressionLevel]::Optimal, $false)
    Write-Host "Wrote $targetPath with $new.exe as its launcher."
}
finally {
    if (Test-Path -LiteralPath $work) { Remove-Item -LiteralPath $work -Recurse -Force }
}
