# Copies Pedalboard.jsfx into REAPER's Effects folder (Effects\Pedalboard\).
# Run from PowerShell:  powershell -ExecutionPolicy Bypass -File reaper\install.ps1
$src = Join-Path $PSScriptRoot 'Pedalboard.jsfx'
$dst = Join-Path $env:APPDATA 'REAPER\Effects\Pedalboard'
if (-not (Test-Path (Join-Path $env:APPDATA 'REAPER'))) { Write-Error 'Không thấy thư mục REAPER trong %APPDATA%. Hãy mở REAPER một lần rồi chạy lại.'; exit 1 }
New-Item -ItemType Directory -Force $dst | Out-Null
Copy-Item $src $dst -Force
Write-Host "Đã cài: $dst\Pedalboard.jsfx"
Write-Host 'Trong REAPER: mở FX của track, tìm "Pedalboard" (mục JS). Nếu REAPER đang mở, bấm F5 trong cửa sổ FX Browser để làm mới danh sách.'
