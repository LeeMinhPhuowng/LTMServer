# LTM Judge Server

Hệ thống máy chủ chấm bài tự động môn **Lập trình mạng (PTIT)** chạy bằng **Java 21 thuần** (không cần Maven/Gradle/Node.js), hỗ trợ đủ 128 bài tập across 4 giao thức (**TCP, UDP, RMI, SOAP Web Service**) với chế độ **STRICT MODE** (3 vòng `STANDARD -> EDGE -> STRESS` để đạt `AC 3/3`) và chế độ **tạo đề thi thử 60 phút (5 câu)** độc lập cho từng sinh viên.

## Yêu cầu
- Java JDK 21 trở lên (`java`, `javac` trong `PATH`).

## Cách khởi chạy (Máy Host)
1. Nếu cho người khác kết nối qua **Radmin VPN** hoặc **LAN**:
   - Click chuột phải vào `open_firewall.bat` -> **Run as administrator** (chỉ cần chạy 1 lần để mở các cổng TCP `1099, 1100, 2206-2209, 8080` và UDP `2207-2209`).
2. Chạy `run.bat` để biên dịch và khởi động server.
   - Server tự động ưu tiên nhận IP **Radmin VPN** (`26.x.x.x`) và tự gắn `-Djava.rmi.server.hostname` cùng cổng cố định `1100` cho các dịch vụ RMI.

## Hướng dẫn cho người làm bài (Client qua Radmin VPN)
1. Vào chung phòng **Radmin VPN** với máy Host.
2. Mở trình duyệt truy cập: `http://<IP_RADMIN_CUA_HOST>:8080` (ví dụ `http://26.96.30.99:8080`).
3. Nhập **Mã sinh viên** ở góc trên bên phải và nhấn **Áp dụng** (bắt buộc để đăng ký MSV với server).
4. Lập trình từ IDE cá nhân (IntelliJ / NetBeans / Eclipse / VS Code) kết nối tới `<IP_RADMIN_CUA_HOST>` theo đúng cổng và `qCode` hiển thị trên Web:
   - **TCP:** `2206` (Byte), `2207` (Data), `2208` (Char), `2209` (Object)
   - **UDP:** `2207` (Data), `2208` (Char), `2209` (Object)
   - **RMI:** `rmi://<IP>:1099/RMIByteService | RMIDataService | RMICharacterService | RMIObjectService`
   - **SOAP WS:** `http://<IP>:8080/JNPWS/DataService?wsdl` (`CharacterService?wsdl`, `ObjectService?wsdl`)
5. Có thể bấm **Tạo đề 60 phút (5 câu)** để luyện thi thử (mỗi sinh viên có bộ đề 5 câu và đồng hồ 60 phút riêng biệt, luôn có ít nhất 1 TCP, 1 UDP, 1 RMI, 1 WS/SOAP).
