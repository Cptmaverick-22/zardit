$ErrorActionPreference = "Stop"

$ToolDir = Join-Path $env:USERPROFILE "zardit-ci-ffmpeg"
New-Item -ItemType Directory -Force -Path $ToolDir | Out-Null

$FfmpegDest = Join-Path $ToolDir "ffmpeg.exe"
$FfprobeDest = Join-Path $ToolDir "ffprobe.exe"

$HasSystemFfmpeg = $null -ne (Get-Command ffmpeg.exe -ErrorAction SilentlyContinue)
$HasSystemFfprobe = $null -ne (Get-Command ffprobe.exe -ErrorAction SilentlyContinue)

if (-not ($HasSystemFfmpeg -and $HasSystemFfprobe)) {
    if (-not ((Test-Path $FfmpegDest) -and (Test-Path $FfprobeDest))) {
        $ArchiveUrl = "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-win64-gpl.zip"
        $WorkDir = if ($env:RUNNER_TEMP) { $env:RUNNER_TEMP } else { [System.IO.Path]::GetTempPath() }
        $ZipPath = Join-Path $WorkDir "zardit-ci-ffmpeg.zip"
        $ExtractDir = Join-Path $WorkDir "zardit-ci-ffmpeg-extract"

        $Downloaded = $false
        for ($Attempt = 1; $Attempt -le 3; $Attempt++) {
            try {
                Write-Host "==> Downloading FFmpeg + ffprobe for Windows CI (attempt $Attempt/3)..."
                Invoke-WebRequest -Uri $ArchiveUrl -OutFile $ZipPath -TimeoutSec 180
                $Downloaded = $true
                break
            } catch {
                Write-Warning "FFmpeg download attempt $Attempt failed: $_"
                if ($Attempt -lt 3) {
                    Start-Sleep -Seconds (5 * $Attempt)
                }
            }
        }
        if (-not $Downloaded) {
            throw "Failed to download FFmpeg archive after 3 attempts."
        }

        Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $ExtractDir
        Expand-Archive -Path $ZipPath -DestinationPath $ExtractDir -Force

        $FfmpegSrc = Get-ChildItem -Path $ExtractDir -Recurse -Filter "ffmpeg.exe" | Select-Object -First 1
        $FfprobeSrc = Get-ChildItem -Path $ExtractDir -Recurse -Filter "ffprobe.exe" | Select-Object -First 1
        if (-not $FfmpegSrc -or -not $FfprobeSrc) {
            throw "Could not find both ffmpeg.exe and ffprobe.exe inside downloaded archive."
        }

        Copy-Item -Force $FfmpegSrc.FullName $FfmpegDest
        Copy-Item -Force $FfprobeSrc.FullName $FfprobeDest
        Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $ExtractDir, $ZipPath
    } else {
        Write-Host "==> Using cached FFmpeg + ffprobe from $ToolDir"
    }

    if ($env:GITHUB_PATH) {
        Add-Content -Path $env:GITHUB_PATH -Value $ToolDir
    }
    $env:PATH = "$ToolDir;$env:PATH"
}

& ffmpeg -version | Select-Object -First 1
& ffprobe -version | Select-Object -First 1
