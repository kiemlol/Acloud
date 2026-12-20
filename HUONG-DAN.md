# Soulshale trên trình duyệt • Minecraft Java 26.4

Bản tùy chỉnh dùng WebAssembly từ bản phát hành 0.1.0-beta.34 và phần web đã sửa trong repo Acloud. Không cần biên dịch Rust để dùng gói này. Thư mục web giữ nguyên cơ chế lưu thế giới trong trình duyệt. Nếu đổi tên miền, hãy xuất thế giới thành ZIP ở trang cũ rồi nhập trên trang mới.

## Chạy nhanh trên máy cá nhân

1. Cài Node.js LTS từ https://nodejs.org/ rồi giải nén toàn bộ tệp ZIP tải từ GitHub hoặc dùng thư mục đã clone.
2. Windows mở start.bat. Trên macOS hoặc Linux, mở Terminal trong thư mục chứa start.mjs và chạy `node start.mjs`. Không cần chạy npm install.
3. Mở Chrome hoặc Edge tại http://127.0.0.1:3000/ và bấm New. Đặt tên, đọc điều khoản Minecraft và tích đồng ý nếu bạn chấp nhận. Bấm Start và hoàn thành CAPTCHA nếu được yêu cầu.
4. Khi console hiện Done và relay báo online, bấm Copy address. Dán địa chỉ này vào Multiplayer → Direct Connection trong Minecraft Java 26.4. Địa chỉ 127.0.0.1:3000 chỉ để mở trang quản trị trên máy bạn.
5. Khi chơi, giữ tab và cửa sổ lệnh mở. Để dừng, bấm Stop, chờ máy chủ lưu xong rồi nhấn Ctrl+C trong cửa sổ lệnh. Lần sau, mở lại cùng địa chỉ và cùng hồ sơ trình duyệt để tìm thế giới đã lưu.

Cách chạy nhanh sử dụng relay công cộng và không cần VPS. Nếu relay công cộng không kết nối được, xem phần relay riêng bên dưới.

## Đưa trang web lên máy chủ HTTPS với relay công cộng

Đưa riêng nội dung thư mục web lên máy chủ HTTPS có hai header sau. Không mở index.html bằng file://.

    Cross-Origin-Opener-Policy: same-origin
    Cross-Origin-Embedder-Policy: require-corp

Trang sẽ thử các máy trong cụm relay Soulshale và ưu tiên máy trả lời trước. Chế độ này phụ thuộc vào dịch vụ bên ngoài và cần kết nối được cổng 25581. Nếu mạng chặn cổng này hoặc bạn muốn tự quản lý địa chỉ, dùng cách bên dưới.

## Dùng relay riêng thay thế

Chuẩn bị máy chủ Linux có IPv4 công cộng, Node.js 22.1 trở lên, npm, OpenSSL và Caddy 2.8 trở lên. Trỏ bản ghi DNS A của web.example.org và play.example.org về máy chủ. Thay hai tên mẫu này bằng tên thật trong các lệnh dưới đây. Có thể dùng chung một tên. Tên dành cho người chơi phải trỏ trực tiếp tới IP, không qua proxy HTTP. Mở TCP 80, 443 và 25565. Giữ cổng 25581 chỉ trên localhost.

Chạy trong thư mục vừa giải nén, bằng người dùng có quyền đọc và ghi thư mục đó. Chỉ tạo cặp khóa ở lần cài đầu tiên.

    cd tools/web-relay
    npm ci
    npm test
    openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -subj /CN=private-relay -days 365 -keyout key.pem -out cert.pem
    export ORIGIN=https://web.example.org PUBLIC_HOST=play.example.org
    npm start

Giữ tiến trình này chạy. Sao chép 64 ký tự sau dòng “Relay fingerprint”. Mở web/index.html, thêm dòng sau ngay dưới <head> và thay FINGERPRINT bằng chuỗi vừa sao chép.

    <meta name="soulshale-relay" content="FINGERPRINT">

Mở terminal thứ hai từ thư mục vừa giải nén. Đặt mật khẩu mạnh khi Caddy hỏi. Nếu đã có Caddy chạy trên máy, ghép cấu hình trong Caddyfile vào dịch vụ đó thay vì khởi động thêm một tiến trình.

    cd tools/web-relay
    export WEB_HOST=web.example.org
    export WEB_ROOT="$(realpath ../../web)"
    export PASSWORD_HASH="$(caddy hash-password)"
    caddy run --config Caddyfile

Mở https://web.example.org và đăng nhập bằng admin cùng mật khẩu vừa đặt. Chọn New, đọc điều khoản Minecraft và nếu đồng ý thì đánh dấu rồi bấm Start. Chờ console hiện Done và relay báo online. Bấm Copy address, gửi cho bạn bè địa chỉ dạng play.example.org:25565. Giữ tab mở khi chơi. Chỉ chia sẻ địa chỉ Minecraft. Giữ kín mật khẩu quản trị và key.pem. Không đưa thư mục tools lên web.

Mỗi relay riêng phục vụ một máy chủ tại một thời điểm, tối đa 64 kết nối kể cả truy vấn trạng thái. Khi relay khởi động lại, tab tự nối lại và người chơi cần vào lại. Nếu gặp lỗi, kiểm tra tên miền, chứng chỉ, WebSocket /relay/ws, quyền truy cập API Mojang và tường lửa. Nếu nhập cấu hình cũ, bật tunnel.enabled và xóa giá trị tunnel.relay-pin. Xem thêm tools/web-relay/README.md.
