$ErrorActionPreference = 'Stop'
# Progress records would reach the game as CLIXML noise.
$ProgressPreference = 'SilentlyContinue'
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$managerType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType=WindowsRuntime]
$mediaType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties, Windows.Media.Control, ContentType=WindowsRuntime]
$streamType = [Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType=WindowsRuntime]
$readerType = [Windows.Storage.Streams.DataReader, Windows.Storage.Streams, ContentType=WindowsRuntime]
$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.IsGenericMethodDefinition -and
    $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
} | Select-Object -First 1

function Await($operation, [Type] $type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($operation))
    return $task.GetAwaiter().GetResult()
}

function Read-Cover($media) {
    if ($null -eq $media.Thumbnail) { return '' }
    $stream = Await ($media.Thumbnail.OpenReadAsync()) $streamType
    try {
        if ($stream.Size -gt 1048576) { return '' }
        $reader = $readerType::new($stream.GetInputStreamAt(0))
        try {
            $count = Await ($reader.LoadAsync([uint32] $stream.Size)) ([uint32])
            $bytes = [byte[]]::new($count)
            $reader.ReadBytes($bytes)
            return [Convert]::ToBase64String($bytes)
        } finally {
            $reader.Dispose()
        }
    } finally {
        $stream.Dispose()
    }
}

# One long-running process: the game reads one JSON line per second from stdout.
$wantCover = $env:OPENAUGI_MUSIC_COVER -eq '1'
$parent = 0
[void] [int]::TryParse([string] $env:OPENAUGI_MUSIC_PARENT, [ref] $parent)
if ($parent -le 0) {
    try { $parent = [int] (Get-CimInstance Win32_Process -Filter "ProcessId = $PID").ParentProcessId } catch { $parent = 0 }
}
$manager = Await ($managerType::RequestAsync()) $managerType
$out = [Console]::Out
$coverSent = $null
$coverTrack = $null
$coverTries = 0

while ($true) {
    # Stop with the game, even if it was killed.
    if ($parent -gt 0 -and $null -eq (Get-Process -Id $parent -ErrorAction SilentlyContinue)) { break }
    try {
        $session = $manager.GetSessions() | Where-Object {
            $_.SourceAppUserModelId -match '(^|[\\.!])Spotify(\.exe|Music(_|!|$)|$)'
        } | Select-Object -First 1
        if ($null -eq $session) {
            $coverSent = $null
            $line = '{}'
        } else {
            $media = Await ($session.TryGetMediaPropertiesAsync()) $mediaType
            $playback = $session.GetPlaybackInfo()
            $timeline = $session.GetTimelineProperties()
            $status = [string] $playback.PlaybackStatus
            $id = [string]::Join([string][char]31, @($media.Title, $media.Artist, $media.AlbumTitle))
            $position = ($timeline.Position - $timeline.StartTime).TotalMilliseconds
            $duration = ($timeline.EndTime - $timeline.StartTime).TotalMilliseconds
            if ($status -eq 'Playing' -and ($position -gt 0 -or $duration -gt 0)) {
                $age = ([DateTimeOffset]::UtcNow - $timeline.LastUpdatedTime).TotalMilliseconds
                if ($age -gt 0 -and $age -le $duration) {
                    $position += $age
                }
            }
            $result = @{
                id = $id
                title = [string] $media.Title
                artist = [string] $media.Artist
                album = [string] $media.AlbumTitle
                status = $status
                position = [long][Math]::Max(0, $position)
                duration = [long][Math]::Max(0, $duration)
            }
            if (-not $wantCover) {
                $coverSent = $null
            } elseif ($id -cne $coverSent) {
                if ($id -cne $coverTrack) {
                    $coverTrack = $id
                    $coverTries = 0
                }
                $cover = ''
                try { $cover = Read-Cover $media } catch { $cover = '' }
                $coverTries++
                # Spotify can publish the artwork a moment after the title.
                if ($cover -ne '' -or $coverTries -ge 5) {
                    $coverSent = $id
                }
                $result.cover = $cover
            }
            $line = $result | ConvertTo-Json -Compress
        }
    } catch {
        $coverSent = $null
        $line = @{ error = [string] $_.Exception.Message } | ConvertTo-Json -Compress
    }
    $out.WriteLine($line)
    $out.Flush()
    Start-Sleep -Milliseconds 1000
}
