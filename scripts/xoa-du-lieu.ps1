# Xóa sạch cơ sở dữ liệu để làm lại từ đầu. Khóa trong backend/.env giữ nguyên.
Set-Location (Split-Path $PSScriptRoot -Parent)
$answer = Read-Host "Xóa TOÀN BỘ bệnh nhân, thẻ, hóa đơn? Gõ XOA để đồng ý"
if ($answer -cne "XOA") { Write-Host "Không xóa gì."; exit 0 }
docker compose down -v
docker compose up -d --wait
Write-Host "Đã xóa. Đóng các cửa sổ cũ rồi chạy lại chay.bat."
