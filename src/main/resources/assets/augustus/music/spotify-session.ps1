$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$managerType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType=WindowsRuntime]
$mediaType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties, Windows.Media.Control, ContentType=WindowsRuntime]
$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.IsGenericMethodDefinition -and
    $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
} | Select-Object -First 1

function Await($operation, [Type] $type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($operation))
    return $task.GetAwaiter().GetResult()
}

$manager = Await ($managerType::RequestAsync()) $managerType
$session = $manager.GetSessions() | Where-Object {
    $_.SourceAppUserModelId -match '(^|[\\.!])Spotify(\.exe|Music(_|!|$)|$)'
} | Select-Object -First 1
if ($null -eq $session) { exit 0 }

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
if ($env:OPENAUGI_MUSIC_COVER -eq '1' -and $env:OPENAUGI_MUSIC_COVER_TRACK -cne $id) {
    $result.cover = ''
    if ($null -ne $media.Thumbnail) {
        try {
            $streamType = [Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType=WindowsRuntime]
            $readerType = [Windows.Storage.Streams.DataReader, Windows.Storage.Streams, ContentType=WindowsRuntime]
            $stream = Await ($media.Thumbnail.OpenReadAsync()) $streamType
            try {
                if ($stream.Size -le 1048576) {
                    $reader = $readerType::new($stream.GetInputStreamAt(0))
                    try {
                        $count = Await ($reader.LoadAsync([uint32] $stream.Size)) ([uint32])
                        $bytes = [byte[]]::new($count)
                        $reader.ReadBytes($bytes)
                        $result.cover = [Convert]::ToBase64String($bytes)
                    } finally {
                        $reader.Dispose()
                    }
                }
            } finally {
                $stream.Dispose()
            }
        } catch {
            $result.cover = ''
        }
    }
}
[Console]::WriteLine(($result | ConvertTo-Json -Compress))
