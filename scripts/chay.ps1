# Mở 4 cửa sổ: đầu đọc thẻ ảo, máy chủ, web, phần mềm đọc thẻ.
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root

if (-not (Test-Path "backend/.env")) {
    Write-Host "Chưa cài đặt. Hãy chạy cai-dat.bat trước." -ForegroundColor Red
    exit 1
}
docker compose up -d --wait
if ($LASTEXITCODE -ne 0) { Write-Host "Hãy mở Docker Desktop rồi chạy lại." -ForegroundColor Red; exit 1 }

$line = Get-Content "backend/.env" | Where-Object { $_ -like "STATION_KEY=*" }
$env:STATION_KEY = $line.Substring("STATION_KEY=".Length)
$env:JAVA_TOOL_OPTIONS = "-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8"

function Open($title, $folder, $command) {
    $script = "chcp 65001 > `$null; `$host.UI.RawUI.WindowTitle = '$title'; $command"
    Start-Process powershell -WorkingDirectory (Join-Path $root $folder) -ArgumentList "-NoExit", "-Command", $script
}

function WaitPort($port, $name) {
    Write-Host "Chờ $name..."
    for ($i = 0; $i -lt 90; $i++) {
        $c = New-Object Net.Sockets.TcpClient
        try { $c.Connect("127.0.0.1", $port); return } catch { Start-Sleep 1 } finally { $c.Dispose() }
    }
    Write-Host "$name chưa chạy được, xem báo lỗi ở cửa sổ của nó." -ForegroundColor Red
    exit 1
}

Open "1 - Dau doc the ao (dung tat)" "." "mvn -q -pl card-host exec:java"
Open "2 - May chu" "backend" "mvn -q spring-boot:run"
WaitPort 9025 "đầu đọc thẻ"
WaitPort 8080 "máy chủ"
Open "3 - Web" "frontend" "npm.cmd run dev"
Open "4 - Phan mem doc the" "." "mvn -q -pl card-station exec:java"
Start-Sleep 4
Start-Process "http://localhost:5173"
Write-Host "Lần chạy đầu: mật khẩu tạm của admin nằm ở cửa sổ 2." -ForegroundColor Green
