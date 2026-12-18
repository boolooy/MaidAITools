# Build maid_ai_tools against the modpack's own NeoForge / Minecraft jars (no Gradle needed).
# Run from anywhere:  powershell -File build.ps1 [-Version 1.9.0] [-Deploy]
param(
    # Empty: keep the version already written in neoforge.mods.toml. Pass a value to bump it.
    [string]$Version = '',
    # Also copy the jar into the modpack's mods/ folder and disable older maid_ai_tools jars.
    [switch]$Deploy,
    # Default to the independent development instance, never the baseline pack.
    [string]$PackName = '*V1.8*AI*-DEV02'
)
$ErrorActionPreference = 'Stop'

$jdk     = "C:\Users\Administrator\AppData\Roaming\.minecraft\runtime\java-runtime-delta\bin"
$proj    = Split-Path -Parent $MyInvocation.MyCommand.Path     # this script lives in 源码/
$gameDir = "F:\pcl2\.minecraft"

if (-not (Test-Path (Join-Path $jdk 'javac.exe'))) { throw "JDK 21 not found at $jdk" }

$matchesForPack = @(Get-ChildItem -LiteralPath (Join-Path $gameDir 'versions') -Directory |
                    Where-Object { $_.Name -like $PackName })
if ($matchesForPack.Count -ne 1) { throw "expected exactly one version folder for pattern $PackName" }
$verDir = $matchesForPack[0].FullName
Write-Host "Pack: $verDir"

$tlmJar = Get-ChildItem -LiteralPath (Join-Path $verDir 'mods') -Filter '*touhoulittlemaid*.jar' |
          Select-Object -First 1 -ExpandProperty FullName
if (-not $tlmJar) { throw "Touhou Little Maid jar not found" }

$mcJar = Get-ChildItem -LiteralPath (Join-Path $gameDir 'libraries\net\minecraft\client') -Recurse -Filter 'client-1.21.1-*-srg.jar' |
         Select-Object -First 1 -ExpandProperty FullName
if (-not $mcJar) { throw "patched Minecraft jar not found" }

# Use a stable work dir so re-runs are cheap, and keep the two key jars under plain ASCII names.
$workLibs = Join-Path $proj 'build\libs'
New-Item -ItemType Directory -Force -Path $workLibs | Out-Null
Copy-Item -LiteralPath $tlmJar -Destination (Join-Path $workLibs 'tlm.jar') -Force
Copy-Item -LiteralPath $mcJar  -Destination (Join-Path $workLibs 'mc.jar')  -Force

$libJars = Get-ChildItem -LiteralPath (Join-Path $gameDir 'libraries') -Recurse -Filter *.jar -ErrorAction SilentlyContinue |
           Where-Object { $_.Name -notlike 'datafixerupper-*.jar' -or $_.Name -eq 'datafixerupper-8.0.16.jar' } |
           Select-Object -ExpandProperty FullName
$cp = (@((Join-Path $workLibs 'mc.jar'), (Join-Path $workLibs 'tlm.jar')) + $libJars | Sort-Object -Unique) -join ';'

$srcRoot = Join-Path $proj 'src\main\java'
$sources = Get-ChildItem -LiteralPath $srcRoot -Recurse -Filter *.java | Select-Object -ExpandProperty FullName

$outDir  = Join-Path $proj 'build\classes'
$resDir  = Join-Path $proj 'src\main\resources'

# The toml is the source of truth for the version; only an explicit -Version rewrites it.
$meta = Join-Path $resDir 'META-INF\neoforge.mods.toml'
$toml = [System.IO.File]::ReadAllText($meta)
$current = [System.Text.RegularExpressions.Regex]::Match($toml, 'version = "([0-9.]+)"')
if (-not $current.Success) { throw "no version found in $meta" }
if (-not $Version) {
    $Version = $current.Groups[1].Value
} elseif ($Version -ne $current.Groups[1].Value) {
    $toml = [System.Text.RegularExpressions.Regex]::Replace($toml, 'version = "[0-9.]+"', "version = `"$Version`"", 1)
    [System.IO.File]::WriteAllText($meta, $toml, (New-Object System.Text.UTF8Encoding($false)))
}
Write-Host "Version: $Version"

$jarOut  = Join-Path $proj ("build\maid_ai_tools-$Version.jar")
$jarRoot = Join-Path $proj 'build\jarroot'
Remove-Item -Recurse -Force $outDir  -ErrorAction SilentlyContinue
Remove-Item -Recurse -Force $jarRoot -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$argsFile = Join-Path $proj 'build\javac.args'
$q = [char]34
$lines = @('-proc:none', '-encoding', 'UTF-8', '-nowarn', '-d', ($q + $outDir.Replace('\', '/') + $q), '-classpath', ($q + $cp.Replace('\', '/') + $q))
$lines += ($sources | ForEach-Object { $q + $_.Replace('\', '/') + $q })
[System.IO.File]::WriteAllLines($argsFile, $lines, (New-Object System.Text.UTF8Encoding($false)))

Write-Host "javac: $($sources.Count) sources"
$prev = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
& (Join-Path $jdk 'javac.exe') "@$argsFile"
$code = $LASTEXITCODE
$ErrorActionPreference = $prev
if ($code -ne 0) { throw "javac failed with exit code $code" }

New-Item -ItemType Directory -Force -Path $jarRoot | Out-Null
Copy-Item -Recurse -Force (Join-Path $outDir '*') $jarRoot
Copy-Item -Recurse -Force (Join-Path $resDir '*') $jarRoot
# Ship the project-level license and attribution notices inside the jar.
foreach ($extra in @('LICENSE', 'NOTICE')) {
    $extraPath = Join-Path $proj $extra
    if (-not (Test-Path -LiteralPath $extraPath)) { throw "missing $extra in project root" }
    Copy-Item -LiteralPath $extraPath -Destination (Join-Path $jarRoot $extra) -Force
}
# Manifest carries the author as vendor so every jar viewer shows who built it.
$manifestDir = Join-Path $jarRoot 'META-INF'
New-Item -ItemType Directory -Force -Path $manifestDir | Out-Null
$manifestText = "Manifest-Version: 1.0`r`nImplementation-Title: Maid AI Tools`r`nImplementation-Version: $Version`r`nImplementation-Vendor: b00l00y`r`nCreated-By: Maid AI Tools build.ps1`r`n`r`n"
[System.IO.File]::WriteAllText((Join-Path $manifestDir 'MANIFEST.MF'), $manifestText, (New-Object System.Text.UTF8Encoding($false)))
& (Join-Path $jdk 'jar.exe') --create --file $jarOut --manifest (Join-Path $manifestDir 'MANIFEST.MF') -C $jarRoot .
if ($LASTEXITCODE -ne 0) { throw "jar packaging failed" }

Get-Item $jarOut | Select-Object FullName, @{n = 'KB'; e = { [math]::Round($_.Length / 1KB, 1) } } | Format-Table -AutoSize

if ($Deploy) {
    # The game process hides its command line (it shows only "net.caffeinemc.sodium / ...Main"), so
    # looking for the pack path in java processes finds nothing. The log file it keeps open does not lie.
    $held = @((Join-Path $verDir 'logs\latest.log')) + @(Get-ChildItem -LiteralPath (Join-Path $verDir 'saves') -Recurse -Depth 1 -Filter 'session.lock' -ErrorAction SilentlyContinue | ForEach-Object FullName)
    foreach ($file in $held) {
        if (-not (Test-Path -LiteralPath $file)) { continue }
        try { ([System.IO.File]::Open($file, 'Open', 'ReadWrite', 'None')).Close() }
        catch [System.IO.IOException] { throw "The game is running ($file is in use). Quit it completely, then deploy again." }
    }
    $modsDir = Join-Path $verDir 'mods'
    $target  = Join-Path $modsDir "maid_ai_tools-$Version.jar"
    Get-ChildItem -LiteralPath $modsDir -Filter 'maid_ai_tools-*.jar' |
        Where-Object { $_.Name -ne "maid_ai_tools-$Version.jar" } |
        ForEach-Object { Move-Item $_.FullName ($_.FullName + '.bak') -Force; Write-Host "disabled $($_.Name)" }
    $newHash = (Get-FileHash -LiteralPath $jarOut -Algorithm SHA256).Hash
    $stage = "$target.$([guid]::NewGuid().ToString('N')).pending"
    Copy-Item -LiteralPath $jarOut -Destination $stage
    if ((Get-FileHash -LiteralPath $stage -Algorithm SHA256).Hash -ne $newHash) { Remove-Item -LiteralPath $stage; throw 'staged copy does not match the build' }
    if (Test-Path -LiteralPath $target) {
        [System.IO.File]::Replace($stage, $target, "$target.$(Get-Date -Format 'yyyyMMdd-HHmmss').bak")
    } else {
        Move-Item -LiteralPath $stage -Destination $target
    }
    if ((Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash -ne $newHash) { throw 'deployed jar does not match the build' }
    Write-Host "Deployed $newHash to mods/. Start the game to load it."
}
