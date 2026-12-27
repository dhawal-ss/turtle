# Turns the Windows zip the build makes into the one Turtle ships.
#
# 1. The launcher is Turtle.exe, not Metrolist.exe. The launcher finds its settings by its own name
#    (app\<name>.cfg), so the two are renamed together, and install-manifest.json is told the new name and Turtle's own id.
#    The details inside the file say Turtle too. Windows shows those, not the file's name, in Task
#    Manager, the volume mixer, the taskbar's menu, "Open with" and the file's Properties.
# 2. The launcher no longer asks Java to build its own class cache (AutoCreateSharedArchive). On
#    Windows that made the very first start, and the first start after every update, take about
#    30 seconds with no window. Measured on Windows 11 on 6 Dec 2026: 32 s with the options and
#    2.5 s without. Later starts were no faster with the cache (3.1 s against 3.0 s) and used about
#    150 MB more memory.
# 3. Java is told to keep its error logs where Turtle does (TurtleDesktopPaths), not where Metrolist
#    does. Upstream checks this at every start, and when the two differ it starts itself again:
#    every start ran Java twice.
# 4. A ready-made start-up cache (app\turtle.aot) goes in. The app is opened here once, on an empty
#    profile, while Java records what it loads. With 3 it takes the first usable screen from 2.8 s
#    to 1.4 s (Windows 11, 22 Dec 2026), for about 32 MB more to download. Nothing is built on the
#    listener's computer. Java only accepts the cache with the exact files it was made with, times
#    included, so every jar gets one fixed time and TurtleStartCache.kt puts it back after an unzip.
#    When the cache can't be made here, the zip ships without it and the app starts as it did.
#
#   pwsh turtle/scripts/name-windows-launcher.ps1 <zip from the build> <zip to ship> [-Jdk <folder>]
#
# -Jdk is the JDK the build packed (JAVA_HOME by default). -NoStartCache skips step 4.
#
# Done here and not in the packaging build so no upstream file changes (turtle/HOOKS.md).
param(
    [Parameter(Mandatory = $true)][string]$Source,
    [Parameter(Mandatory = $true)][string]$Target,
    [string]$Jdk = $env:JAVA_HOME,
    [switch]$NoStartCache
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$old = 'Metrolist'
$new = 'Turtle'
$classCache = 'AutoCreateSharedArchive|SharedArchiveFile=|VerifySharedSpaces'
$errorFile = '-XX:ErrorFile=$LOCALAPPDATA/TurtlePlayer/state/metrolist/logs/hs_err_pid%p.log'
# TurtleStartCache.FILE_TIME_MS is the same moment.
$fileTime = [DateTime]::new(1980, 2, 1, 0, 0, 0, [DateTimeKind]::Utc)
$utf8 = New-Object Text.UTF8Encoding($false)

function Stop-Tree([Diagnostics.Process]$process) {
    if (-not $process.HasExited) { $process.Kill() }
    if (-not $process.WaitForExit(20000)) { throw 'The recording run would not stop.' }
}

# Opens the unpacked app once with Java recording, and writes app\turtle.aot from it. Throws when it can't.
#
# It works on a throwaway drive letter that stands for the folder. Java keeps the paths the cache was made
# with and looks there for every class it takes from it, 2,700 times. A missing folder answers slowly
# (measured: six seconds a start), a missing drive at once. B: because next to nobody has one.
function New-StartCache([string]$folder, [string]$launcher, [string]$jdk) {
    $drive = 'B:'
    $root = "$drive\"
    if (Test-Path -LiteralPath $root) { throw "$drive is in use here." }
    subst.exe $drive $folder
    if ($LASTEXITCODE -ne 0) { throw "Could not make $drive." }
    try { Write-StartCache $root $folder $launcher $jdk }
    finally { if (Test-Path -LiteralPath $root) { subst.exe $drive /D } }
}

function Write-StartCache([string]$root, [string]$folder, [string]$launcher, [string]$jdk) {
    $drive = $root.TrimEnd('\')
    $app = Join-Path $root 'app'
    $jvm = 'bin\server\jvm.dll'
    if (-not $jdk -or -not (Test-Path -LiteralPath (Join-Path $jdk 'bin\jcmd.exe'))) { throw 'No JDK: pass -Jdk or set JAVA_HOME.' }
    if ((Get-FileHash -LiteralPath (Join-Path $jdk $jvm)).Hash -ne (Get-FileHash -LiteralPath (Join-Path $root "runtime\$jvm")).Hash) {
        throw "$jdk is not the JDK this package was built with."
    }
    foreach ($file in @(Get-ChildItem -LiteralPath $app -Filter *.jar) + @(Get-Item -LiteralPath (Join-Path $root 'runtime\lib\modules'))) {
        $file.LastWriteTimeUtc = $fileTime
    }

    # An empty profile of its own, past onboarding, so Home is recorded too (an existing library means onboarding is done).
    $scratch = Join-Path ([IO.Path]::GetTempPath()) ("turtle-start-cache-" + [Guid]::NewGuid().ToString('N'))
    $local = Join-Path $scratch 'local'
    $library = Join-Path $local 'TurtlePlayer\data\metrolist'
    New-Item -ItemType Directory -Force -Path $library, (Join-Path $scratch 'tmp') | Out-Null
    New-Item -ItemType File -Path (Join-Path $library 'metrolist.db') | Out-Null

    # The launcher's own settings, in its order. Backslashes, as the launcher writes them: Java finds the
    # folder part of each path by them, and without it the cache would only work in this folder.
    $settings = [IO.File]::ReadAllLines((Join-Path $app "$launcher.cfg"))
    $expand = { param($text) $text.Replace('$APPDIR', $app).Replace('$LOCALAPPDATA', $local).Replace('$USERPROFILE', $scratch) }
    $quote = { param($text) '"' + $text.Replace('\', '\\') + '"' }
    $options = @($settings | Where-Object { $_ -like 'java-options=*' -and $_ -notlike 'java-options=-Xshare*' } | ForEach-Object { & $expand $_.Substring(13) })
    $classPath = @($settings | Where-Object { $_ -like 'app.classpath=*' } | ForEach-Object { & $expand $_.Substring(14) }) -join ';'
    $main = @($settings | Where-Object { $_ -like 'app.mainclass=*' })[0].Substring(14)
    $arguments = Join-Path $scratch 'java.args'
    [IO.File]::WriteAllLines($arguments, [string[]](@($options | ForEach-Object { & $quote $_ }) + '-cp' + (& $quote $classPath)), $utf8)

    # The packed runtime has no java.exe (Compose takes it out), so it borrows the JDK's while recording.
    $java = Join-Path $root 'runtime\bin\java.exe'
    $recording = Join-Path $scratch 'turtle.aotconf'
    $cache = Join-Path $app 'turtle.aot'
    $log = Join-Path $scratch 'app.log'
    $kept = @{}
    $process = $null
    Copy-Item -LiteralPath (Join-Path $jdk 'bin\java.exe') -Destination $java
    try {
        foreach ($pair in @{ LOCALAPPDATA = $local; APPDATA = $scratch; USERPROFILE = $scratch; TEMP = (Join-Path $scratch 'tmp'); TMP = (Join-Path $scratch 'tmp'); METROLIST_STARTUP_TRACE = '1'; _JAVA_OPTIONS = $null }.GetEnumerator()) {
            $kept[$pair.Key] = [Environment]::GetEnvironmentVariable($pair.Key)
            [Environment]::SetEnvironmentVariable($pair.Key, $pair.Value)
        }
        $process = Start-Process -FilePath $java -PassThru -WorkingDirectory $root -RedirectStandardOutput $log -RedirectStandardError "$log.err" -ArgumentList @(
            '-XX:AOTMode=record', "`"-XX:AOTConfiguration=$recording`"", "`"@$arguments`"", $main)
        $null = $process.Handle # keeps the exit code readable
        $deadline = [DateTime]::UtcNow.AddMinutes(4)
        while (-not (Select-String -LiteralPath $log -SimpleMatch 'stage=app-frame' -Quiet)) {
            if ($process.HasExited) { throw 'The app closed before its first screen.' }
            if ([DateTime]::UtcNow -gt $deadline) { throw 'The app showed no screen in 4 minutes.' }
            Start-Sleep -Milliseconds 500
        }
        Start-Sleep -Seconds 8 # Home fills in
        $answer = & (Join-Path $jdk 'bin\jcmd.exe') $process.Id AOT.end_recording | Out-String
        if ($answer -notmatch 'ended successfully') { throw "Java did not end the recording: $answer" }
        Stop-Tree $process

        $run = Start-Process -FilePath $java -PassThru -Wait -NoNewWindow -RedirectStandardOutput "$log.create" -RedirectStandardError "$log.create.err" -ArgumentList @(
            '-XX:AOTMode=create', "`"-XX:AOTConfiguration=$recording`"", "`"-XX:AOTCache=$cache`"", "`"@$arguments`"")
        if ($run.ExitCode -ne 0 -or -not (Test-Path -LiteralPath $cache)) { throw "Java made no cache: $(Get-Content -LiteralPath "$log.create.err" -Tail 3)" }

        # Ask Java whether it takes the cache, from the real folder and with the drive gone, as on a
        # listener's computer. Taking it is not enough: one made in an ordinary folder is taken and then
        # costs six seconds.
        subst.exe $drive /D
        $real = @([IO.File]::ReadAllLines($arguments) | ForEach-Object { $_.Replace((& $quote $app).Trim('"'), (& $quote (Join-Path $folder 'app')).Trim('"')) })
        [IO.File]::WriteAllLines("$arguments.real", [string[]]$real, $utf8)
        $run = Start-Process -FilePath (Join-Path $folder 'runtime\bin\java.exe') -PassThru -Wait -NoNewWindow -RedirectStandardOutput "$log.check" -RedirectStandardError "$log.check.err" -ArgumentList @(
            "`"-XX:AOTCache=$(Join-Path $folder 'app\turtle.aot')`"", '-Xlog:aot', "`"@$arguments.real`"", '-version')
        if (-not (Select-String -LiteralPath "$log.check" -SimpleMatch 'Using AOT-linked classes: true' -Quiet)) { throw 'Java refuses the cache it just made.' }
        $took = [int]($run.ExitTime - $run.StartTime).TotalMilliseconds
        if ($took -gt 2000) { throw "Java takes the cache but needs $took ms to start with it." }
        Write-Host "Java starts in $took ms with the cache."
    }
    catch {
        $made = Join-Path $folder 'app\turtle.aot'
        if (Test-Path -LiteralPath $made) { Remove-Item -LiteralPath $made }
        throw
    }
    finally {
        if ($process) { Stop-Tree $process }
        foreach ($name in $kept.Keys) { [Environment]::SetEnvironmentVariable($name, $kept[$name]) }
        Start-Sleep -Milliseconds 500
        Remove-Item -LiteralPath (Join-Path $folder 'runtime\bin\java.exe') -Force
        Remove-Item -LiteralPath $scratch -Recurse -Force -ErrorAction SilentlyContinue
    }
}
# Replaces the version details of an .exe with Turtle's, keeping its version number.
function Set-ExeDetails([string]$path) {
    if (-not ('TurtleExeDetails' -as [type])) {
        Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;

public static class TurtleExeDetails
{
    private static readonly IntPtr VersionType = (IntPtr)16, First = (IntPtr)1;
    private delegate bool LanguageFound(IntPtr module, IntPtr type, IntPtr name, ushort language, IntPtr extra);

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)] private static extern IntPtr LoadLibraryExW(string path, IntPtr file, uint flags);
    [DllImport("kernel32.dll")] private static extern bool FreeLibrary(IntPtr module);
    [DllImport("kernel32.dll", SetLastError = true)] private static extern bool EnumResourceLanguagesW(IntPtr module, IntPtr type, IntPtr name, LanguageFound found, IntPtr extra);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)] private static extern IntPtr BeginUpdateResourceW(string path, bool deleteAll);
    [DllImport("kernel32.dll", SetLastError = true)] private static extern bool UpdateResourceW(IntPtr update, IntPtr type, IntPtr name, ushort language, byte[] data, uint size);
    [DllImport("kernel32.dll", SetLastError = true)] private static extern bool EndUpdateResourceW(IntPtr update, bool discard);

    private static void Check(bool ok) { if (!ok) throw new Win32Exception(Marshal.GetLastWin32Error()); }

    // One VERSIONINFO block: length, value length, kind, name, value, children, each on a 4-byte edge.
    private static byte[] Block(string name, byte[] value, int valueLength, bool text, params byte[][] children)
    {
        var body = new MemoryStream();
        var w = new BinaryWriter(body);
        w.Write((ushort)0); w.Write((ushort)valueLength); w.Write((ushort)(text ? 1 : 0));
        w.Write(Encoding.Unicode.GetBytes(name + "\0"));
        Pad(body); w.Write(value);
        foreach (var child in children) { Pad(body); w.Write(child); }
        w.Flush();
        var bytes = body.ToArray();
        BitConverter.GetBytes((ushort)bytes.Length).CopyTo(bytes, 0);
        return bytes;
    }

    private static void Pad(Stream s) { while (s.Length % 4 != 0) s.WriteByte(0); }

    public static void Write(string path, Version version, string[] details)
    {
        var languages = new List<ushort>();
        var module = LoadLibraryExW(path, IntPtr.Zero, 2); // as data, nothing runs
        Check(module != IntPtr.Zero);
        try { EnumResourceLanguagesW(module, VersionType, First, (m, t, n, language, x) => { languages.Add(language); return true; }, IntPtr.Zero); }
        finally { FreeLibrary(module); }
        if (languages.Count == 0) throw new InvalidDataException("The file has no version details to replace.");

        uint high = (uint)(version.Major << 16 | version.Minor), low = (uint)(version.Build << 16 | Math.Max(version.Revision, 0));
        var numbers = new MemoryStream();
        var w = new BinaryWriter(numbers);
        foreach (var n in new uint[] { 0xFEEF04BD, 0x10000, high, low, high, low, 0x3F, 0, 0x40004, 1, 0, 0, 0 }) w.Write(n);
        w.Flush();
        var strings = new List<byte[]>();
        for (var i = 0; i < details.Length; i += 2) strings.Add(Block(details[i], Encoding.Unicode.GetBytes(details[i + 1] + "\0"), details[i + 1].Length + 1, true));
        var none = new byte[0];
        var info = Block("VS_VERSION_INFO", numbers.ToArray(), (int)numbers.Length, false,
            Block("StringFileInfo", none, 0, true, Block("040904B0", none, 0, true, strings.ToArray())),
            Block("VarFileInfo", none, 0, true, Block("Translation", new byte[] { 9, 4, 0xB0, 4 }, 4, false)));

        var update = BeginUpdateResourceW(path, false);
        Check(update != IntPtr.Zero);
        var done = false;
        try
        {
            foreach (var language in languages) Check(UpdateResourceW(update, VersionType, First, language, null, 0));
            Check(UpdateResourceW(update, VersionType, First, 1033, info, (uint)info.Length));
            done = true;
        }
        finally { if (!EndUpdateResourceW(update, !done) && done) throw new Win32Exception(Marshal.GetLastWin32Error()); }
    }
}
'@
    }
    $file = Get-Item -LiteralPath $path
    $file.IsReadOnly = $false # the packaged launcher is
    $version = $file.VersionInfo.FileVersion
    [TurtleExeDetails]::Write($path, [Version]$version, @(
        'CompanyName', 'Turtle', 'FileDescription', 'Turtle', 'FileVersion', $version, 'InternalName', 'Turtle', 'LegalCopyright', "$([char]0xA9) 2026 Turtle Player contributors, GPL-3.0",
        'OriginalFilename', 'Turtle.exe', 'ProductName', 'Turtle', 'ProductVersion', $version))
    $shown = [Diagnostics.FileVersionInfo]::GetVersionInfo($path)
    if ($shown.FileDescription -ne 'Turtle' -or $shown.ProductName -ne 'Turtle' -or $shown.FileVersion -ne $version) { throw "The details of $path did not change." }
}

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
    Set-ExeDetails (Join-Path $work "$new.exe")

    $cfg = Join-Path $work "app\$new.cfg"
    $lines = [IO.File]::ReadAllLines($cfg)
    $kept = @($lines | Where-Object { $_ -notmatch $classCache })
    Write-Host "Took $($lines.Count - $kept.Count) class cache options out of $new.cfg."
    $logs = @($kept | Where-Object { $_ -like 'java-options=-XX:ErrorFile=*' })
    if ($logs.Count -ne 1) { throw "$new.cfg names $($logs.Count) error logs, not one. Read this script again before shipping." }
    $kept = @($kept | ForEach-Object { if ($_ -like 'java-options=-XX:ErrorFile=*') { "java-options=$errorFile" } else { $_ } })
    [IO.File]::WriteAllLines($cfg, [string[]]$kept, $utf8)

    $text = [IO.File]::ReadAllText($manifest)
    $renamed = $text.Replace("`"$old.exe`"", "`"$new.exe`"")
    if ($renamed -eq $text) { throw "install-manifest.json does not name $old.exe as its launcher." }
    $text = $renamed
    $renamed = $text.Replace('"com.metrolist.desktop"', '"app.turtleplayer.desktop"')
    if ($renamed -eq $text) { throw 'install-manifest.json does not have the app id this script replaces.' }
    [IO.File]::WriteAllText($manifest, $renamed, $utf8)

    if (-not $NoStartCache) {
        try {
            New-StartCache $work $new $Jdk
            # Java won't take -Xshare next to a cache, and looks for the cache by itself (no file, no harm).
            # ArchiveRelocationMode=0 loads it at its own address, so Windows reads it from the file as needed.
            # By default Java moves it at every start, which copies all of it into memory: 107 MB more in use.
            $cacheOptions = 'java-options=-XX:AOTCache=$APPDIR\turtle.aot', 'java-options=-XX:+UnlockDiagnosticVMOptions', 'java-options=-XX:ArchiveRelocationMode=0'
            $kept = @($kept | ForEach-Object { if ($_ -like 'java-options=-Xshare*') { $cacheOptions } else { $_ } })
            if (-not ($kept -like 'java-options=-XX:AOTCache=*')) { throw "$new.cfg has no -Xshare line to replace." }
            [IO.File]::WriteAllLines($cfg, [string[]]$kept, $utf8)
            Write-Host "Added the start-up cache ($([math]::Round((Get-Item -LiteralPath (Join-Path $work 'app\turtle.aot')).Length / 1MB)) MB unpacked)."
        }
        catch {
            $note = "No start-up cache in this zip, so Turtle opens about a second slower: $_"
            if ($env:GITHUB_ACTIONS) { Write-Host "::warning::$note" } else { Write-Warning $note }
        }
    }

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
