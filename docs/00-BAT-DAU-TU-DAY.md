# Thẻ bệnh nhân thông minh: đọc file này trước

Bộ hướng dẫn chia dự án thành các phần tách được cho từng người. Mỗi file đi từng bước: làm gì, vì sao, code, cách tự kiểm tra, câu cô có thể hỏi.

## 1. Bản đồ tài liệu

| File | Nội dung | Ai đọc |
|---|---|---|
| `01-KIEN-TRUC.md` | Kiến trúc tổng thể, sơ đồ luồng, đối chiếu yêu cầu của cô, những chỗ đặc tả cần chỉnh | Cả nhóm |
| `02-HOP-DONG-CHUNG.md` | Lệnh APDU, khuôn byte, REST API, module `card-contract` | Cả nhóm |
| `03-APPLET.md` | Applet Hồ sơ và applet Ví | Người A |
| `04-TRAM-THE.md` | Đầu đọc ảo và phần mềm đọc thẻ trên máy tính | Người A, người C giúp giao diện |
| `05-DATABASE.md` | Bảng, ràng buộc, sổ chỉ thêm | Người B |
| `06-BACKEND.md` | Máy chủ Spring Boot | Người B |
| `07-FRONTEND.md` | Web React cho 4 vai trò | Người C |
| `08-TEST-DEMO-BAO-CAO.md` | Test nối các phần, kịch bản demo, câu hỏi vấn đáp | Cả nhóm |
| `09-PIN-TREN-WEB.md` | Bệnh nhân nhập PIN, đọc thẻ, đổi PIN trên điện thoại | Cả nhóm |
| `10-BAN-GIAO-BACKEND-FRONTEND.md` | Điểm nối với applet và trạm, cách tự test khi ghép | Backend, frontend |

**Quy tắc quan trọng nhất:** file `02` là hợp đồng. Muốn sửa một lệnh APDU hay một API thì sửa file `02` trước, báo cả nhóm, rồi mới sửa code. Nhờ vậy ba người làm song song mà ghép vào vẫn khớp.

## 2. Thứ tự làm

```mermaid
flowchart LR
    S0["Bước 0<br/>Dựng khung"] --> C["card-contract<br/>(02)"]
    C --> A["Applet (03)"] --> T["Trạm thẻ (04)"]
    C --> D["Database (05)"] --> B["Backend (06)"]
    C --> F["Frontend (07)<br/>dùng API giả trước"]
    T --> G["Ghép và demo (08)"]
    B --> G
    F --> G
```

| Mốc | Xong khi |
|---|---|
| M0 | `mvn install` chạy được ở thư mục gốc, Docker có PostgreSQL |
| M1 | Phát hành, đổi PIN, đọc hồ sơ chạy bằng test applet |
| M2 | Backend tạo hồ sơ, trạm thẻ cấp được thẻ thật sự từ web |
| M3 | Nạp, thanh toán, hoàn tiền đi hết vòng |
| M4 | Mất mạng, mất thẻ, quên PIN đều xử lý được |
| M5 | Đủ màn hình 4 vai trò, tập demo 2 lần không vấp |

Làm xong mốc nào thì gắn thẻ Git mốc đó (`git tag m1`). Lỡ hỏng trước ngày báo cáo vẫn có bản chạy được để lùi về.

## 3. Bước 0: dựng khung dự án

### 3.1. Cài đặt

- **JDK 17 hoặc 21**. Code đã chạy thử trên bản 21. Bản 25 chưa thử, gặp lỗi lạ thì đổi về 17. Cả nhóm dùng cùng một bản, kiểm tra bằng `java -version`.
- **Maven 3.9 trở lên**: `mvn -v`.
- **Node.js 20 trở lên**: `node -v`.
- **Docker Desktop**: chạy PostgreSQL.

Không cần JCIDE, không cần bộ Java Card của Oracle. jCardSim là một thư viện Maven, đã có sẵn lớp `javacard.framework`.

### 3.2. Dự án đã ghép sẵn

Toàn bộ code trong bộ tài liệu này đã nằm sẵn trong dự án. Chạy ngay bằng `cai-dat.bat` rồi `chay.bat` (xem `README.md`). Các file `01` đến `07` giải thích từng phần, để hiểu và trả lời được khi cô hỏi.

Muốn đưa vào repo `SmartCard` cũ thì tạo nhánh mới, xóa code cũ ở nhánh đó rồi chép dự án vào:

```powershell
git tag ban-cu       # giữ bản cũ làm dự phòng
git switch -c v3
```

### 3.3. Cấu trúc thư mục

```text
smart-patient-card/
├── pom.xml              gộp 4 module thẻ
├── card-contract/       khuôn byte, kiểm chữ ký, gói tin dùng chung (02)
├── card-applet/         hai applet chạy trong thẻ (03)
├── card-host/           đầu đọc và hộp thẻ ảo (04)
├── card-station/        phần mềm đọc thẻ, Java Swing (04)
├── backend/             Spring Boot, có database bên trong (05, 06)
├── frontend/            React + Vite (07)
├── scripts/, *.bat      cài đặt, khởi động, xóa dữ liệu
├── tools/GenKeys.java   sinh khóa bí mật cho máy chủ
├── docker-compose.yml   PostgreSQL
└── docs/                bộ tài liệu này
```

`pom.xml` ở thư mục gốc:

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <groupId>com.hospital</groupId>
    <artifactId>patient-card</artifactId>
    <version>3.0.0</version>
    <packaging>pom</packaging>

    <modules>
        <module>card-contract</module>
        <module>card-applet</module>
        <module>card-host</module>
        <module>card-station</module>
    </modules>

    <properties>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <maven.compiler.release>17</maven.compiler.release>
        <jcardsim.version>3.0.5.11</jcardsim.version>
        <junit.version>5.11.3</junit.version>
        <jackson.version>2.17.2</jackson.version>
    </properties>

    <build>
        <pluginManagement>
            <plugins>
                <plugin><artifactId>maven-compiler-plugin</artifactId><version>3.13.0</version></plugin>
                <plugin><artifactId>maven-surefire-plugin</artifactId><version>3.5.2</version></plugin>
                <plugin><groupId>org.codehaus.mojo</groupId><artifactId>exec-maven-plugin</artifactId><version>3.5.0</version></plugin>
            </plugins>
        </pluginManagement>
    </build>
</project>
```

`backend` không nằm trong danh sách module, vì nó dùng `pom` cha của Spring Boot. Nó lấy `card-contract` từ kho Maven trên máy, nên mỗi lần sửa các module thẻ phải chạy `mvn install` ở thư mục gốc rồi mới chạy backend.

`.gitignore` phải có:

```text
target/
node_modules/
dist/
.env
*.pem
```

`docker-compose.yml`:

```yaml
services:
  postgres:
    image: postgres:16-alpine
    environment:
      POSTGRES_DB: hospital
      POSTGRES_USER: hospital
      POSTGRES_PASSWORD: hospital
    ports: ["127.0.0.1:5432:5432"]
    volumes: ["pgdata:/var/lib/postgresql/data"]
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U hospital"]
      interval: 2s
      retries: 30
volumes:
  pgdata:
```

**Kiểm tra:** `docker compose up -d` rồi `docker compose ps` thấy `postgres` đang chạy. Nếu báo cổng 5432 đã dùng thì repo web cũ đang chiếm, tắt nó bằng `docker stop smartcard-healthcare-postgres`.

### 3.4. Dùng lại gì từ code cũ

| Code cũ | Xử lý |
|---|---|
| `PatientCardApplet`, `SecureStore` | Thay bằng các lớp ở file `03`. Ý tưởng bọc khóa giữ nguyên, đổi SHA-256 một vòng thành PBKDF2, thêm PUK và ví |
| `PhotoProcessor` | Bỏ, việc nén ảnh chuyển sang trình duyệt (file `07`) |
| `PinDialog`, FlatLaf | Giữ, có thể lắp vào `StationFrame` nếu thích |
| `ProfilePanel`, `IssueCardPanel`, hộp chọn vai trò | Bỏ. Nhập hồ sơ và phân quyền giờ nằm trên web |
| `LocalCardRegistry` (file JSON) | Bỏ, thay bằng bảng `card` |
| Repo web, thư mục `Java-Healthcare-Backend` | Thay bằng `backend/` mới, cùng Spring Boot 3.4.1 |
| Repo web, thư mục `Hospital-Backend` (Express) | Bỏ. Bảng `Payment` ở đó còn lưu cả số thẻ ngân hàng và mã CVV, rất dễ bị hỏi |
| Repo web, `reception.css` | Có thể lấy màu và bố cục sang frontend mới |

## 4. Chạy cả hệ thống

Cách nhanh: bấm đúp `chay.bat`. Dưới đây là cách chạy tay, để biết bên trong nó làm gì.

Mở 4 cửa sổ PowerShell, theo đúng thứ tự:

```powershell
# Lần đầu tiên
java tools/GenKeys.java
docker compose up -d
mvn install

# Cửa sổ 1: đầu đọc và thẻ ảo. Tắt cửa sổ này là mất hết thẻ ảo
mvn -pl card-host exec:java

# Cửa sổ 2: máy chủ
cd backend; mvn spring-boot:run

# Cửa sổ 3: phần mềm đọc thẻ. Khóa trạm lấy từ dòng STATION_KEY trong backend/.env
$env:STATION_KEY = "..."; mvn -pl card-station exec:java

# Cửa sổ 4: web
cd frontend; npm install; npm run dev
```

Nếu chữ tiếng Việt trong PowerShell bị lỗi, gõ `chcp 65001` trước.

## 5. Phần nào đã được chạy thử

| Phần | Đã kiểm tra |
|---|---|
| Hai applet, module chung, đầu đọc ảo, trạm thẻ | Chạy thật trên jCardSim 3.0.5.11, 14 test applet đạt |
| SQL, dịch vụ nghiệp vụ, controller, kết nối HTTP | Chạy với PostgreSQL 16, 12 test đi từ thẻ tới CSDL đạt |
| Web | Biên dịch sạch, bấm thử hết một vòng bằng trình duyệt |
| Vỏ Spring Boot: `SecurityConfig`, `AuthController`, `Bootstrap` và khung test ở `08` | Biên dịch khớp với mã nguồn Spring Boot 3.4.1. **Chưa khởi động thật**, vì môi trường soạn không tải được thư viện. Đây là chỗ cần chạy thử đầu tiên |
