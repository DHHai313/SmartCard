# Chạy một lần khi mới tải dự án về. Chạy lại cũng không sao.
$ErrorActionPreference = "Stop"
Set-Location (Split-Path $PSScriptRoot -Parent)

foreach ($tool in "java", "mvn", "node", "npm", "docker") {
    if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) {
        Write-Host "Thiếu $tool. Xem mục Cài đặt trong README.md" -ForegroundColor Red
        exit 1
    }
}

function Step($name, [scriptblock]$job) {
    Write-Host "`n== $name ==" -ForegroundColor Cyan
    & $job
    if ($LASTEXITCODE -ne 0) {
        Write-Host "Dừng ở bước: $name" -ForegroundColor Red
        exit 1
    }
}

if (-not (Test-Path "backend/.env")) {
    Step "Sinh khóa bí mật" { java tools/GenKeys.java }
}
Step "Bật PostgreSQL" { docker compose up -d --wait }
Step "Biên dịch và test phần thẻ" { mvn -q install }
Step "Biên dịch máy chủ" { mvn -q -f backend/pom.xml package -DskipTests }
Step "Cài thư viện web" { npm.cmd --prefix frontend install }
Write-Host "`nXong. Bấm đúp chay.bat để khởi động." -ForegroundColor Green
