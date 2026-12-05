param(
    [string]$JarPath = "",
    [string]$JsonPath = "",
    [string]$McDir = ""
)

& {
    param([string]$JarPath, [string]$JsonPath, [string]$McDir, [string]$ScriptDir)

    $ErrorActionPreference = "Stop"
    $ProgressPreference = "SilentlyContinue"
    $repo = "daavexyz/OpenAugi-VoiceChat"
    $versionId = "OpenAugi-1.8.9-VoiceChat"
    $profileName = "OpenAugi 1.8.9 VoiceChat"
    $profileKey = "openaugi_1_8_9_voicechat"

    function Get-JavaMajor([string]$JavaExe) {
        # Java writes its version to stderr, including on a successful run.
        $ErrorActionPreference = "Continue"
        $version = & $JavaExe -version 2>&1 | Out-String
        if ($LASTEXITCODE -ne 0) { return 0 }
        if ($version -match 'version "1\.8\.') { return 8 }
        if ($version -match 'version "(\d+)') { return [int]$Matches[1] }
        return 0
    }

    function Find-Java([int]$Major, [string]$TargetDir, [string[]]$Overrides) {
        $candidates = foreach ($override in $Overrides) {
            if ([string]::IsNullOrWhiteSpace($override)) { continue }
            if (Test-Path -LiteralPath $override -PathType Container) {
                Join-Path $override "bin\java.exe"
            } else {
                $override
            }
        }
        $candidates = @($candidates) + (Join-Path $TargetDir "bin\java.exe")
        if ($env:JAVA_HOME) { $candidates += Join-Path $env:JAVA_HOME "bin\java.exe" }
        $candidates += Get-Command java.exe -CommandType Application -All -ErrorAction SilentlyContinue |
            ForEach-Object { $_.Source }
        foreach ($programFiles in @($env:ProgramW6432, $env:ProgramFiles) | Where-Object { $_ } | Select-Object -Unique) {
            foreach ($vendor in @("Eclipse Adoptium", "Java", "Microsoft")) {
                $vendorDir = Join-Path $programFiles $vendor
                if (Test-Path -LiteralPath $vendorDir -PathType Container) {
                    $candidates += Get-ChildItem -LiteralPath $vendorDir -Directory | ForEach-Object {
                        Join-Path $_.FullName "bin\java.exe"
                    }
                }
            }
        }
        foreach ($candidate in $candidates) {
            if ($candidate -and (Test-Path -LiteralPath $candidate -PathType Leaf)) {
                $javaExe = (Resolve-Path -LiteralPath $candidate).ProviderPath
                if ((Get-JavaMajor $javaExe) -eq $Major) { return $javaExe }
            }
        }
    }

    function Save-Download([string]$Url, [string]$Path) {
        try {
            Invoke-WebRequest -Uri $Url -OutFile $Path -UseBasicParsing -TimeoutSec 300
        } catch {
            throw "Download fehlgeschlagen ($Url). $($_.Exception.Message)"
        }
    }

    function Get-InstallerAsset([string]$Name, [string]$LocalPath) {
        if ([string]::IsNullOrWhiteSpace($LocalPath) -and -not [string]::IsNullOrWhiteSpace($ScriptDir)) {
            $sibling = Join-Path $ScriptDir $Name
            if (Test-Path -LiteralPath $sibling -PathType Leaf) { $LocalPath = $sibling }
        }
        $destination = Join-Path $workDir $Name
        if ([string]::IsNullOrWhiteSpace($LocalPath)) {
            Write-Host "==> Lade $Name vom GitHub Release ..."
            Save-Download "https://github.com/$repo/releases/latest/download/$Name" $destination
        } else {
            if (-not (Test-Path -LiteralPath $LocalPath -PathType Leaf)) {
                throw "Datei fuer $Name nicht gefunden ($LocalPath)."
            }
            Write-Host "==> Verwende $LocalPath"
            Copy-Item -LiteralPath $LocalPath -Destination $destination
        }
        return $destination
    }

    function Install-Temurin([int]$Major, [string]$TargetDir) {
        Write-Host "==> Lade Temurin JDK $Major ..."
        $apiUrl = "https://api.adoptium.net/v3/assets/latest/$Major/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse"
        $assets = Invoke-RestMethod -Uri $apiUrl -UseBasicParsing -TimeoutSec 60
        $package = $assets[0].binary.package
        if ($package.link -notlike "https://github.com/adoptium/*" -or $package.checksum -notmatch '^[a-fA-F0-9]{64}$') {
            throw "Adoptium hat keine gueltigen Download-Daten fuer JDK $Major geliefert."
        }

        $zip = Join-Path $workDir "jdk$Major.zip"
        $extract = Join-Path $workDir "jdk$Major"
        Save-Download $package.link $zip
        if ((Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash -ne $package.checksum) {
            throw "Die SHA-256-Pruefsumme fuer JDK $Major stimmt nicht ueberein."
        }

        [IO.Compression.ZipFile]::ExtractToDirectory($zip, $extract)
        $jdk = Get-ChildItem -LiteralPath $extract -Directory | Where-Object {
            Test-Path -LiteralPath (Join-Path $_.FullName "bin\java.exe") -PathType Leaf
        } | Select-Object -First 1
        if (-not $jdk -or (Get-JavaMajor (Join-Path $jdk.FullName "bin\java.exe")) -ne $Major) {
            throw "Das heruntergeladene JDK $Major kann auf diesem System nicht ausgefuehrt werden."
        }

        $previous = "$TargetDir.previous-" + [Guid]::NewGuid().ToString("N")
        if ([IO.Directory]::Exists($TargetDir)) { [IO.Directory]::Move($TargetDir, $previous) }
        try {
            [IO.Directory]::Move($jdk.FullName, $TargetDir)
        } catch {
            if ([IO.Directory]::Exists($previous)) { [IO.Directory]::Move($previous, $TargetDir) }
            throw
        }
        if ([IO.Directory]::Exists($previous)) {
            Remove-Item -LiteralPath $previous -Recurse -Force -ErrorAction SilentlyContinue
        }
        return (Join-Path $TargetDir "bin\java.exe")
    }

    function Read-Json([string]$Path) {
        try {
            $data = Get-Content -LiteralPath $Path -Raw -Encoding UTF8 | ConvertFrom-Json
            if ($data -isnot [PSCustomObject]) { throw "JSON-Objekt erwartet." }
            return $data
        } catch {
            throw "Ungueltige JSON-Datei ($Path). $($_.Exception.Message)"
        }
    }

    function Write-Json([string]$Path, [PSCustomObject]$Data) {
        $json = $Data | ConvertTo-Json -Depth 100
        [IO.File]::WriteAllText($Path, $json + [Environment]::NewLine)
    }

    function Publish-File([string]$Source, [string]$Destination) {
        if ([IO.File]::Exists($Destination)) {
            [IO.File]::Replace($Source, $Destination, [NullString]::Value)
        } else {
            [IO.File]::Move($Source, $Destination)
        }
    }

    if ([string]::IsNullOrWhiteSpace($McDir)) {
        $appData = $env:APPDATA
        if ([string]::IsNullOrWhiteSpace($appData)) {
            $appData = [Environment]::GetFolderPath("ApplicationData")
        }
        if ([string]::IsNullOrWhiteSpace($appData)) {
            throw "Windows-AppData wurde nicht gefunden. Gib den Minecraft-Ordner mit -McDir an."
        }
        $McDir = Join-Path $appData ".minecraft"
    }
    $McDir = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($McDir)
    [IO.Directory]::CreateDirectory($McDir) | Out-Null
    Write-Host "==> Minecraft-Verzeichnis $McDir"

    $workDir = Join-Path $McDir (".openaugi-install-" + [Guid]::NewGuid().ToString("N"))
    $lockPath = Join-Path $McDir ".openaugi-install.lock"
    $tls = [Net.ServicePointManager]::SecurityProtocol
    try {
        $installLock = [IO.FileStream]::new($lockPath, [IO.FileMode]::OpenOrCreate, [IO.FileAccess]::ReadWrite,
            [IO.FileShare]::None, 4096, [IO.FileOptions]::DeleteOnClose)
    } catch {
        throw "Das Minecraft-Verzeichnis konnte fuer die Installation nicht gesperrt werden ($McDir). $($_.Exception.Message)"
    }

    try {
        if ($PSVersionTable.PSEdition -eq "Desktop") {
            [Net.ServicePointManager]::SecurityProtocol = $tls -bor [Net.SecurityProtocolType]::Tls12
        }
        [IO.Directory]::CreateDirectory($workDir) | Out-Null
        Add-Type -AssemblyName System.IO.Compression.FileSystem

        $stagedJson = Get-InstallerAsset "OpenAugustus.json" $JsonPath
        $version = Read-Json $stagedJson
        if (-not $version.mainClass -and -not $version.inheritsFrom) {
            throw "OpenAugustus.json enthaelt weder eine Minecraft-Hauptklasse noch eine Basisversion."
        }
        $version | Add-Member -NotePropertyName id -NotePropertyValue $versionId -Force
        Write-Json $stagedJson $version

        $stagedJar = Get-InstallerAsset "OpenAugustus.jar" $JarPath
        $archive = [IO.Compression.ZipFile]::OpenRead($stagedJar)
        try {
            if (-not $archive.GetEntry("net/minecraft/client/main/Main.class") -or
                -not $archive.GetEntry("openaugi-laby-voice-bridge.jar")) {
                throw "OpenAugustus.jar enthaelt Minecraft oder die LabyMod-VoiceChat-Bridge nicht."
            }
        } finally {
            $archive.Dispose()
        }

        $java8Dir = Join-Path $McDir "openaugi-jdk8"
        $java8 = Find-Java 8 $java8Dir @($env:OPENAUGI_JDK8)
        if (-not $java8) { $java8 = Install-Temurin 8 $java8Dir }
        Write-Host "==> Java 8 $java8"

        $java25Dir = Join-Path $McDir "openaugi-jdk25"
        $userJava25 = [Environment]::GetEnvironmentVariable("OPENAUGI_JAVA25", "User")
        $java25 = Find-Java 25 $java25Dir @($userJava25, $env:OPENAUGI_JAVA25)
        if (-not $java25) { $java25 = Install-Temurin 25 $java25Dir }
        Write-Host "==> Java 25 $java25"

        $profileFiles = @("launcher_profiles.json", "launcher_profiles_microsoft_store.json")
        $existingFiles = @($profileFiles | Where-Object {
            Test-Path -LiteralPath (Join-Path $McDir $_) -PathType Leaf
        })
        if ($existingFiles.Count -gt 0) { $profileFiles = $existingFiles }
        else { $profileFiles = @("launcher_profiles.json") }

        $now = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ss.000Z")
        foreach ($file in $profileFiles) {
            $path = Join-Path $McDir $file
            if ([IO.File]::Exists($path)) {
                $data = Read-Json $path
            } else {
                $data = [PSCustomObject]@{ profiles = [PSCustomObject]@{}; settings = [PSCustomObject]@{}; version = 3 }
            }

            if ($null -eq $data.profiles) {
                $data | Add-Member -NotePropertyName profiles -NotePropertyValue ([PSCustomObject]@{}) -Force
            }
            if ($data.profiles -isnot [PSCustomObject]) { throw "Ungueltige Profildaten in $path." }
            $profile = $data.profiles.$profileKey
            if ($profile -isnot [PSCustomObject]) { $profile = [PSCustomObject]@{} }
            if (-not $profile.created) { $profile | Add-Member -NotePropertyName created -NotePropertyValue $now -Force }
            if (-not $profile.icon) { $profile | Add-Member -NotePropertyName icon -NotePropertyValue "Enchanting_Table" -Force }
            $fields = @{
                javaDir = $java8
                lastUsed = $now
                lastVersionId = $versionId
                name = $profileName
                type = "custom"
            }
            foreach ($field in $fields.Keys) {
                $profile | Add-Member -NotePropertyName $field -NotePropertyValue $fields[$field] -Force
            }
            $data.profiles | Add-Member -NotePropertyName $profileKey -NotePropertyValue $profile -Force
            Write-Json (Join-Path $workDir $file) $data
        }

        if ($userJava25 -ne $java25) {
            [Environment]::SetEnvironmentVariable("OPENAUGI_JAVA25", $java25, "User")
        }
        $env:OPENAUGI_JAVA25 = $java25

        $versionDir = Join-Path $McDir "versions\$versionId"
        [IO.Directory]::CreateDirectory($versionDir) | Out-Null
        Publish-File $stagedJar (Join-Path $versionDir "$versionId.jar")
        Publish-File $stagedJson (Join-Path $versionDir "$versionId.json")
        foreach ($file in $profileFiles) {
            Publish-File (Join-Path $workDir $file) (Join-Path $McDir $file)
            Write-Host "==> Launcher-Profil in $file aktualisiert."
        }
        Write-Host "==> Fertig! Minecraft Launcher neu starten und '$profileName' auswaehlen."
    } finally {
        $installLock.Dispose()
        [Net.ServicePointManager]::SecurityProtocol = $tls
        Remove-Item -LiteralPath $workDir -Recurse -Force -ErrorAction SilentlyContinue
    }
} $JarPath $JsonPath $McDir $PSScriptRoot
