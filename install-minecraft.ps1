param(
    [string]$JarPath = "",
    [string]$JsonPath = "",
    [string]$McDir = ""
)

$ErrorActionPreference = "Stop"

$Repo = "daavexyz/OpenAugi-VoiceChat"
$VersionId = "OpenAugi-1.8.9-VoiceChat"
$ProfileName = "OpenAugi 1.8.9 VoiceChat"
$JarUrl = "https://github.com/$Repo/releases/latest/download/OpenAugustus.jar"
$JsonUrl = "https://github.com/$Repo/releases/latest/download/OpenAugustus.json"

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

function Find-Java8([string]$TargetMcDir) {
    $candidates = @()
    if ($env:OPENAUGI_JDK8) {
        if (Test-Path $env:OPENAUGI_JDK8 -PathType Leaf) { $candidates += $env:OPENAUGI_JDK8 }
        elseif (Test-Path (Join-Path $env:OPENAUGI_JDK8 "bin\java.exe")) { $candidates += (Join-Path $env:OPENAUGI_JDK8 "bin\java.exe") }
    }
    $candidates += Join-Path $TargetMcDir "openaugi-jdk8\bin\java.exe"
    foreach ($base in @("C:\Program Files\Eclipse Adoptium", "C:\Program Files\Java", "C:\Program Files\Microsoft")) {
        if (Test-Path $base) {
            Get-ChildItem $base -Directory | ForEach-Object {
                $candidates += Join-Path $_.FullName "bin\java.exe"
            }
        }
    }
    foreach ($c in $candidates) {
        if ((Get-JavaMajor $c) -eq 8) { return (Resolve-Path $c).Path }
    }
    return $null
}

function Install-Temurin8([string]$TargetDir) {
    Write-Info "Lade Temurin JDK 8 nach $TargetDir ..."
    $apiUrl = "https://api.adoptium.net/v3/assets/latest/8/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse"
    $pkg = (Invoke-RestMethod -Uri $apiUrl)[0].binary.package
    $tempDir = [System.IO.Path]::GetTempPath()
    $tmpZip = [System.IO.Path]::Combine($tempDir, "openaugi-jdk8.zip")
    $tmpExtract = [System.IO.Path]::Combine($tempDir, "openaugi-jdk8-extract")
    Invoke-WebRequest -Uri $pkg.link -OutFile $tmpZip -UseBasicParsing
    $hash = (Get-FileHash -Path $tmpZip -Algorithm SHA256).Hash.ToLower()
    if ($hash -ne $pkg.checksum.ToLower()) {
        throw "SHA-256 Pruefsumme fuer JDK 8 stimmt nicht ueberein."
    }
    if (Test-Path $tmpExtract) { Remove-Item $tmpExtract -Recurse -Force }
    Expand-Archive -Path $tmpZip -DestinationPath $tmpExtract -Force
    $inner = Get-ChildItem $tmpExtract -Directory | Select-Object -First 1
    if (Test-Path $TargetDir) { Remove-Item $TargetDir -Recurse -Force }
    Move-Item $inner.FullName $TargetDir
    Remove-Item $tmpZip, $tmpExtract -Recurse -Force -ErrorAction SilentlyContinue
    return (Join-Path $TargetDir "bin\java.exe")
}

if (-not $McDir) {
    $McDir = Join-Path $env:APPDATA ".minecraft"
}
New-Item -ItemType Directory -Path (Join-Path $McDir "versions") -Force | Out-Null
Write-Info "Minecraft-Verzeichnis: $McDir"

$tempDir = [System.IO.Path]::GetTempPath()
$tmpJar = $null
$tmpJson = $null
try {
    if (-not $JarPath) {
        $localJar = $null
        if (-not [string]::IsNullOrWhiteSpace($PSScriptRoot)) {
            $candidateJar = [System.IO.Path]::Combine($PSScriptRoot, "OpenAugustus.jar")
            if (Test-Path -LiteralPath $candidateJar) { $localJar = $candidateJar }
        }
        if ($localJar) {
            $JarPath = $localJar
            Write-Info "Verwende lokale JAR: $JarPath"
        } else {
            $tmpJar = [System.IO.Path]::Combine($tempDir, "OpenAugustus-$PID.jar")
            Write-Info "Lade OpenAugustus.jar vom GitHub Release ..."
            Invoke-WebRequest -Uri $JarUrl -OutFile $tmpJar -UseBasicParsing
            $JarPath = $tmpJar
        }
    }
    if (-not $JsonPath) {
        $localJson = $null
        if (-not [string]::IsNullOrWhiteSpace($PSScriptRoot)) {
            $candidateJson = [System.IO.Path]::Combine($PSScriptRoot, "OpenAugustus.json")
            if (Test-Path -LiteralPath $candidateJson) { $localJson = $candidateJson }
        }
        if ($localJson) {
            $JsonPath = $localJson
            Write-Info "Verwende lokale JSON: $JsonPath"
        } else {
            $tmpJson = [System.IO.Path]::Combine($tempDir, "OpenAugustus-$PID.json")
            Write-Info "Lade OpenAugustus.json vom GitHub Release ..."
            Invoke-WebRequest -Uri $JsonUrl -OutFile $tmpJson -UseBasicParsing
            $JsonPath = $tmpJson
        }
    }

    $java8 = Find-Java8 $McDir
    if (-not $java8) { $java8 = Install-Temurin8 (Join-Path $McDir "openaugi-jdk8") }
    Write-Info "Java 8: $java8"

    $versionDir = Join-Path $McDir "versions\$VersionId"
    New-Item -ItemType Directory -Path $versionDir -Force | Out-Null
    Copy-Item $JarPath (Join-Path $versionDir "$VersionId.jar") -Force

    $verJson = Get-Content $JsonPath -Raw | ConvertFrom-Json
    $verJson.id = $VersionId
    $verJson | ConvertTo-Json -Depth 20 | Set-Content (Join-Path $versionDir "$VersionId.json") -Encoding UTF8

    $profilesPath = Join-Path $McDir "launcher_profiles.json"
    if (Test-Path $profilesPath) {
        $data = Get-Content $profilesPath -Raw | ConvertFrom-Json
    } else {
        $data = [PSCustomObject]@{ profiles = [PSCustomObject]@{}; settings = [PSCustomObject]@{}; version = 3 }
    }

    $now = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ss.000Z")
    $profileKey = "openaugi_1_8_9_voicechat"
    $created = $now
    $icon = "Enchanting_Table"
    if ($data.profiles.PSObject.Properties[$profileKey]) {
        $existing = $data.profiles.$profileKey
        if ($existing.created) { $created = $existing.created }
        if ($existing.icon) { $icon = $existing.icon }
    }

    $newProfile = [PSCustomObject]@{
        created = $created
        icon = $icon
        javaDir = $java8
        lastUsed = $now
        lastVersionId = $VersionId
        name = $ProfileName
        type = "custom"
    }
    $data.profiles | Add-Member -NotePropertyName $profileKey -NotePropertyValue $newProfile -Force
    $data | ConvertTo-Json -Depth 20 | Set-Content $profilesPath -Encoding UTF8

    Write-Info "Version installiert: $versionDir"
    Write-Info "Launcher-Profil aktualisiert: $profilesPath ($ProfileName)"
    Write-Info "Hinweis fuer LabyMod VoiceChat: Java 25 muss im PATH oder ueber OPENAUGI_JAVA25 verfuegbar sein."
    Write-Info "Fertig! Minecraft Launcher neu starten und Profil '$ProfileName' auswaehlen."
} finally {
    if ($tmpJar -and (Test-Path $tmpJar)) { Remove-Item $tmpJar -Force -ErrorAction SilentlyContinue }
    if ($tmpJson -and (Test-Path $tmpJson)) { Remove-Item $tmpJson -Force -ErrorAction SilentlyContinue }
}
