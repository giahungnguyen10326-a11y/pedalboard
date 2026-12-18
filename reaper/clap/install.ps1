# Copies Pedalboard.clap into the per-user CLAP folder that REAPER scans.
$src = Join-Path $PSScriptRoot 'build\Pedalboard.clap'
if (-not (Test-Path $src)) { Write-Host "Chưa có $src - chạy build.bat trước."; exit 1 }
$dst = Join-Path $env:LOCALAPPDATA 'Programs\Common\CLAP'
New-Item -ItemType Directory -Force $dst | Out-Null
Copy-Item $src $dst -Force
Write-Host "Đã cài: $(Join-Path $dst 'Pedalboard.clap')"
Write-Host 'Trong REAPER: Options > Preferences > Plug-ins > CLAP > Re-scan, rồi thêm FX "Pedalboard (O0987)".'
