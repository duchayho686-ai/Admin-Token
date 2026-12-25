# Admin Token (Minecraft 1.20.1 Forge)

Mod thêm vật phẩm **Thẻ Lệnh (`admintoken:admin_token`)** dùng 1 lần, cho phép nhập và thực thi **mọi lệnh Minecraft (quyền OP level 4)** ngay cả trong chế độ **Sinh tồn không bật cheat** và **Hardcore**.

## Tính năng chính
- **Vật phẩm `admintoken:admin_token`**: Độ hiếm `EPIC`, có hiệu ứng lấp lánh, stack tối đa 16, nằm trong tab **Tools & Utilities**.
- **Giao diện Fallout 4 RobCo CRT TV Terminal**:
  - Vỏ tivi thép olive cũ kỹ (vát cạnh 3D, bụi, vết gỉ sét, góc sứt mẻ, nứt chân tóc, ốc vít xẻ rãnh, biển tên `ROBCO`, khe tản nhiệt, núm vặn, công tắc nguồn, đèn LED xanh ngọc).
  - Màn hình phosphor xanh lá kèm scanlines, refresh bar, kính cong phản chiếu nhẹ và hiệu ứng bật/tắt CRT.
- **Màn hình khởi động kiểu Windows (`RobCo AdminOS`)**:
  - Logo 4 ô cửa sổ xanh phosphor, thanh loading trượt kiểu Windows XP/2000, tiến trình BIOS/Kernel (`%`). Bấm chuột hoặc phím bất kỳ để bỏ qua.
- **Ô nhập lệnh console `CMD://INPUT`**:
  - Hỗ trợ cả **có** hoặc **không có** dấu `/` ở đầu lệnh.
  - Trạng thái trực tiếp (`STANDBY` / `READY` / `TRANSMITTING`), nút xóa nhanh `[X]`, dòng phân tích lệnh `CMD` / `ARGS` và thanh năng lượng buffer.
- **Gợi ý lệnh giống Vanilla (Brigadier OP-4 từ server)**:
  - Hỗ trợ tới **120 gợi ý** cho lệnh, tham số, entity, effect, biome, gamerule và **ID vật phẩm** (cả vanilla lẫn mod khác).
  - Làm mờ tiền tố `minecraft:`, gắn nhãn `MOD` cho vật phẩm từ mod khác, gạch chân phần từ khóa khớp.
  - Inline ghost hint, dropdown 5 dòng với thanh cuộn mảnh, footer `1–5 / N`, nút `[LIST]`, điều hướng bằng `Tab` / `↑` / `↓` / cuộn chuột / click.
- **An toàn phía server**: Kiểm tra người chơi thực sự đang cầm thẻ trước khi thực thi lệnh hoặc trả gợi ý; tiêu hao 1 thẻ sau khi chạy (trừ chế độ Creative).
- **Hỗ trợ ngôn ngữ**: Tiếng Việt (`vi_vn`) và Tiếng Anh (`en_us`).

## Công thức chế tạo (Sinh tồn / Hardcore)
```
Emerald    | Paper       | Emerald
Gold Ingot | Nether Star | Gold Ingot
Emerald    | Paper       | Emerald
```

## Build từ mã nguồn
Yêu cầu **Java 17**.

```bash
./gradlew build --no-daemon
```

File `.jar` sau khi build sẽ nằm tại `build/libs/admintoken-1.0.0.jar`.

## Phiên bản
- **Minecraft**: `1.20.1`
- **Forge**: `47.3.0` (`[47,)`)
- **Mod ID**: `admintoken`
- **License**: MIT
