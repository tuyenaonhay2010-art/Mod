# AutoBuilder 1.2.0 (Fabric, Minecraft Java 1.21.11)

Mod phía client: tự đi, tự đặt khối theo schematic, dựng giàn giáo tạm rồi phá, lấy đồ từ rương/shulker,
đổ nước, đặt redstone đúng hướng. Đã gộp EasyRedstone 1.1.2 của PilinHead (CC0-1.0) thành một file jar.
CHƯA được biên dịch hay chạy thử trong game: nếu GitHub Actions báo lỗi, gửi log để sửa.

## Build ra .jar
Đưa toàn bộ thư mục (gồm `.github`) lên một repo GitHub, vào tab Actions, tải `autobuilder-jar`
(lấy file KHÔNG có đuôi `-sources`). Hoặc cài JDK 21 + Gradle 9.2.1 rồi chạy `gradle build`.
Chỉ cài jar này và Fabric API, KHÔNG cài kèm easyredstone riêng (sẽ trùng Mixin).

## Dùng
Phím B (đổi được ngay trong bảng) mở bảng điều khiển; hoặc gõ `/ab gui`.
1. Chép file `.litematic` / `.schem` vào `.minecraft/schematics`, chọn file trong bảng.
2. Nhập X/Y/Z góc nhỏ nhất của công trình hoặc bấm "Lấy tọa độ đang đứng". "Xoay 90°" khi chưa chạy.
3. Nhìn vào từng rương/shulker chứa đồ, gõ `/ab chest add`.
4. Bỏ ít đất vào túi (khối tạm, đổi bằng `/ab scaffold <id>`), xô nước nếu schematic có nước.
5. Bắt đầu / Tạm dừng / Dừng hẳn. Kéo thanh trượt hay bật tắt công tắc lúc đang xây đều có hiệu lực ngay.

Lệnh: `/ab load|origin|rotate|chest add|clear|list|scaffold|delay|materials|start|pause|stop|status|gui`

## Xem trước để căn góc
Chọn file xong là có khung hạt bao quanh công trình, đặt tại toạ độ X/Y/Z (chưa nhập thì theo chỗ bạn đứng).
Góc gốc có 3 cạnh màu riêng: lửa đỏ = hướng +X, lửa xanh = +Z, hạt xanh lá = +Y. Bấm xoay là khung xoay theo.
Bật "Preview Blocks" để thấy chấm tại các khối còn thiếu ở gần bạn. Hạt chỉ hiện trong khoảng 32 ô quanh người chơi.
Đây là bản xem trước bằng hạt, chưa phải hình khối mờ như Litematica.

## EasyHopper bên trong
Tự bật khi Bắt đầu / Tiếp tục, tự tắt khi Tạm dừng / Dừng / xong (công tắc "Tự bật EasyHopper").
Cầm item trong `enabledItems` (autobuilder.json) thì đặt khối chứ không mở rương/phễu; tự đổi sang đúng item
của schematic và xoay đúng hướng khi bạn tự đặt tay lúc đang xây. Không còn màn hình cấu hình hay phím riêng.
Phần xây tự động dùng bộ tìm góc nhìn riêng của AutoBuilder để ra đúng hướng.

## Giới hạn
- Nước: mỗi ô nước nguồn (hoặc khối waterlogged) tốn 1 xô nước, tự lấy từ rương nếu có.
- Không chỉnh số nến/lớp tuyết, không tự gạt cần/mở cửa. Không tự phá khối sai có sẵn.
- Shulker nằm bên trong rương thì không mở được.
- Tầm với > 4.5 có thể bị server (Paper) từ chối hoặc anti-cheat chặn.
