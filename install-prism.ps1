param(
    [string]$JarPath = "",
    [string]$PrismRoot = "",
    [switch]$Update
)

$ErrorActionPreference = "Stop"

$Repo = "daavexyz/OpenAugi-VoiceChat"
$ProfileId = "OpenAugi-1.8.9-VoiceChat"
$ProfileName = "OpenAugi 1.8.9 VoiceChat"
$InstallerUrl = "https://raw.githubusercontent.com/$Repo/main/install-prism.ps1"
$ReleaseUrl = "https://github.com/$Repo/releases/latest/download/OpenAugustus.jar"

function Write-Info([string]$Message) {
    Write-Host "==> $Message"
}

function Get-JavaMajor([string]$JavaExe) {
    if (-not (Test-Path $JavaExe)) { return 0 }
    try {
        $out = & cmd /c "`"$JavaExe`" -version 2>&1" | Out-String
        if ($out -match 'version "1\.8\.') { return 8 }
        if ($out -match 'version "(\d+)') { return [int]$Matches[1] }
    } catch {}
    return 0
}

function Find-Java([int]$TargetMajor, [string]$PrismDir, [string]$EnvOverride) {
    $candidates = @()
    if ($EnvOverride) {
        if (Test-Path $EnvOverride -PathType Leaf) { $candidates += $EnvOverride }
        elseif (Test-Path (Join-Path $EnvOverride "bin\java.exe")) { $candidates += (Join-Path $EnvOverride "bin\java.exe") }
    }
    $candidates += Join-Path $PrismDir "openaugi-jdk$TargetMajor\bin\java.exe"
    $prismJavaDir = Join-Path $PrismDir "java"
    if (Test-Path $prismJavaDir) {
        Get-ChildItem $prismJavaDir -Directory | ForEach-Object {
            $candidates += Join-Path $_.FullName "bin\java.exe"
        }
    }
    foreach ($base in @("C:\Program Files\Eclipse Adoptium", "C:\Program Files\Java", "C:\Program Files\Microsoft")) {
        if (Test-Path $base) {
            Get-ChildItem $base -Directory | ForEach-Object {
                $candidates += Join-Path $_.FullName "bin\java.exe"
            }
        }
    }
    foreach ($c in $candidates) {
        if ((Get-JavaMajor $c) -eq $TargetMajor) {
            return (Resolve-Path $c).Path
        }
    }
    return $null
}

function Install-Temurin([int]$Major, [string]$TargetDir) {
    Write-Info "Lade Temurin JDK $Major nach $TargetDir ..."
    $apiUrl = "https://api.adoptium.net/v3/assets/latest/$Major/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse"
    $pkg = (Invoke-RestMethod -Uri $apiUrl)[0].binary.package
    $tempDir = [System.IO.Path]::GetTempPath()
    $tmpZip = [System.IO.Path]::Combine($tempDir, "openaugi-jdk$Major.zip")
    $tmpExtract = [System.IO.Path]::Combine($tempDir, "openaugi-jdk$Major-extract")
    Invoke-WebRequest -Uri $pkg.link -OutFile $tmpZip -UseBasicParsing
    $hash = (Get-FileHash -Path $tmpZip -Algorithm SHA256).Hash.ToLower()
    if ($hash -ne $pkg.checksum.ToLower()) {
        throw "SHA-256 Pruefsumme fuer JDK $Major stimmt nicht ueberein."
    }
    if (Test-Path $tmpExtract) { Remove-Item $tmpExtract -Recurse -Force }
    Expand-Archive -Path $tmpZip -DestinationPath $tmpExtract -Force
    $inner = Get-ChildItem $tmpExtract -Directory | Select-Object -First 1
    if (Test-Path $TargetDir) { Remove-Item $TargetDir -Recurse -Force }
    Move-Item $inner.FullName $TargetDir
    Remove-Item $tmpZip, $tmpExtract -Recurse -Force -ErrorAction SilentlyContinue
    return (Join-Path $TargetDir "bin\java.exe")
}

if (-not $PrismRoot) {
    if ($env:PRISM_ROOT) { $PrismRoot = $env:PRISM_ROOT }
    else { $PrismRoot = Join-Path $env:APPDATA "PrismLauncher" }
}
if (-not (Test-Path $PrismRoot)) {
    throw "PrismLauncher nicht gefunden unter: $PrismRoot"
}
Write-Info "PrismLauncher-Verzeichnis: $PrismRoot"

$instancesDir = Join-Path $PrismRoot "instances"
$profileDir = Join-Path $instancesDir $ProfileId
if ((Test-Path -LiteralPath $profileDir) -and (-not $Update)) {
    if ($PSCommandPath) {
        $scriptPath = $PSCommandPath.Replace("'", "''")
        $updateCommand = "& '$scriptPath' -Update"
    } else {
        $updateCommand = "& ([scriptblock]::Create((irm '$InstallerUrl' -UseBasicParsing))) -Update"
    }
    if ($JarPath) {
        $updateCommand += " -JarPath '" + $JarPath.Replace("'", "''") + "'"
    }
    if ($PSBoundParameters.ContainsKey("PrismRoot")) {
        $updateCommand += " -PrismRoot '" + $PrismRoot.Replace("'", "''") + "'"
    }
    Write-Info "Die Instanz existiert bereits: $profileDir"
    Write-Info "Zum Aktualisieren diese ganze Zeile in PowerShell ausfuehren:"
    Write-Host $updateCommand
    throw "Installation abgebrochen, weil bereits eine Instanz vorhanden ist."
}

$tempDir = [System.IO.Path]::GetTempPath()
$tmpJar = $null
try {
    if (-not $JarPath) {
        $localJar = $null
        if (-not [string]::IsNullOrWhiteSpace($PSScriptRoot)) {
            $candidateJar = [System.IO.Path]::Combine($PSScriptRoot, "OpenAugustus.jar")
            if (Test-Path -LiteralPath $candidateJar) { $localJar = $candidateJar }
        }
        if ($localJar) {
            $JarPath = $localJar
            Write-Info "Verwende lokale Datei: $JarPath"
        } else {
            $tmpJar = [System.IO.Path]::Combine($tempDir, "OpenAugustus-$PID.jar")
            Write-Info "Lade OpenAugustus.jar vom GitHub Release ..."
            Invoke-WebRequest -Uri $ReleaseUrl -OutFile $tmpJar -UseBasicParsing
            $JarPath = $tmpJar
        }
    }
    if (-not (Test-Path $JarPath)) {
        throw "JAR-Datei nicht gefunden: $JarPath"
    }

    $java8 = Find-Java 8 $PrismRoot $env:OPENAUGI_JDK8
    if (-not $java8) { $java8 = Install-Temurin 8 (Join-Path $PrismRoot "openaugi-jdk8") }
    Write-Info "Java 8: $java8"

    $java25 = Find-Java 25 $PrismRoot $env:OPENAUGI_JAVA25
    if (-not $java25) { $java25 = Install-Temurin 25 (Join-Path $PrismRoot "openaugi-jdk25") }
    Write-Info "Java 25: $java25"

    $metaPath = Join-Path $PrismRoot "meta\net.minecraft\1.8.9.json"
    if (Test-Path $metaPath) {
        $minecraft = Get-Content $metaPath -Raw | ConvertFrom-Json
    } else {
        $minecraft = Invoke-RestMethod -Uri "https://meta.prismlauncher.org/v1/net.minecraft/1.8.9.json"
    }
    $minecraft.mainJar = @{ name = "custom:customjar:1"; "MMC-hint" = "local"; "MMC-displayname" = "OpenAugi" }
    $minecraft.libraries = @()
    $minecraft.PSObject.Properties.Remove("logging")

    $pack = @{
        components = @(
            @{ cachedName = "LWJGL 2"; cachedVersion = "2.9.4-nightly-20150209"; cachedVolatile = $true; dependencyOnly = $true; uid = "org.lwjgl"; version = "2.9.4-nightly-20150209" },
            @{ cachedName = "Minecraft"; cachedRequires = @(@{ suggests = "2.9.4-nightly-20150209"; uid = "org.lwjgl" }); cachedVersion = "1.8.9"; important = $true; uid = "net.minecraft"; version = "1.8.9" }
        )
        formatVersion = 1
    }

    $patchesDir = Join-Path $profileDir "patches"
    $libsDir = Join-Path $profileDir "libraries"
    $mcDir = Join-Path $profileDir "minecraft"
    if (-not $Update) {
        New-Item -ItemType Directory -Path $instancesDir -Force | Out-Null
        New-Item -ItemType Directory -Path $profileDir | Out-Null
    }
    New-Item -ItemType Directory -Path $patchesDir, $libsDir, $mcDir -Force | Out-Null

    $pack | ConvertTo-Json -Depth 10 | Set-Content (Join-Path $profileDir "mmc-pack.json") -Encoding UTF8
    $minecraft | ConvertTo-Json -Depth 10 | Set-Content (Join-Path $patchesDir "net.minecraft.json") -Encoding UTF8
    Copy-Item $JarPath (Join-Path $libsDir "customjar-1.jar") -Force

    $envJson = (@{ OPENAUGI_JAVA25 = $java25 } | ConvertTo-Json -Compress).Replace('\', '\\').Replace('"', '\"')
    $java8Esc = $java8.Replace('\', '\\').Replace('"', '\"')
    $cfg = @"
[General]
ConfigVersion=1.3
InstanceType=OneSix
name=$ProfileName
iconKey=default
OverrideJavaLocation=true
AutomaticJava=false
JavaPath="$java8Esc"
OverrideJavaArgs=true
JvmArgs=
OverrideEnv=true
Env="$envJson"
"@
    Set-Content (Join-Path $profileDir "instance.cfg") $cfg -Encoding UTF8
    Write-Info "Fertig! PrismLauncher neu oeffnen und '$ProfileName' starten."
} finally {
    if ($tmpJar -and (Test-Path $tmpJar)) { Remove-Item $tmpJar -Force -ErrorAction SilentlyContinue }
}
