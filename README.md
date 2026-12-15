# Kids Tube – xem YouTube cho bé, chỉ các kênh bố mẹ chọn

App Android cho bé (máy tính bảng, xoay ngang), thay YouTube Kids. Kế hoạch gốc: `..\YTAdFree\KE_HOACH_APP_TRE_EM.md`.

## Bé dùng thế nào
- Màn hình chính: ảnh đại diện các kênh, chạm để vào.
- Lưới video của kênh, mới nhất trước; cuộn xuống tải thêm video cũ. Không có Shorts.
- Chạm video: phát toàn màn hình, chỉ 3 nút to: 🏠 về lưới, ⏪ lùi 10 giây, ⏸/▶.
- Hết video: tự quay về lưới, không tự phát tiếp.
- 🔍 Tìm kiếm: chỉ ra video của các kênh / danh sách phát được phép.
- 🎤 Tìm bằng giọng nói: trong màn hình tìm kiếm, chạm 🎤 rồi nói tiếng Việt, app tự tìm. Lần đầu bố mẹ
  bấm cho phép dùng micro. Cần máy có app Google (dịch vụ nhận dạng giọng nói của Android).

## Bố mẹ dùng thế nào
- Lần đầu mở app: đặt mã PIN 4 số.
- Vào cài đặt: **giữ góc trên bên phải 3 giây** (ở màn hình chính) rồi nhập PIN.
- Thêm kênh: dán link kênh, link một video của kênh, hoặc gõ `@tênkênh` → Tìm → Thêm.
- Thêm danh sách phát: dán link có `list=` (khi kênh có nội dung không hợp với bé).
- Xóa, đổi thứ tự, lọc (bỏ phát trực tiếp, bỏ video dài quá N phút), khôi phục mặc định, đổi PIN.

## Chặn
- Không quảng cáo: dùng chung bộ lọc với YT AdFree (tự tải bản mới từ repo YTAdFree mỗi lần mở app).
- Không có gợi ý, bình luận, màn hình cuối video, link ra ngoài: chỉ hiện khung video, mọi chạm vào
  trang YouTube đều bị chặn bởi một lớp trong suốt.
- Trước khi cho bé thấy video, app kiểm tra mã video và mã kênh; sai là dừng ngay.
- Video bị chặn ở Việt Nam / giới hạn tuổi: tự ẩn đi.
- Muốn bé không thoát ra app khác: bật **Ghim ứng dụng** (Cài đặt Android › Bảo mật › Ghim ứng dụng).

## Cách hoạt động (kỹ thuật)
- Lấy video không cần khóa API: đọc dữ liệu nội bộ của YouTube (`youtubei/v1/browse` trên danh sách `UULF…`
  = video thường của kênh, không Shorts). Nếu YouTube đổi định dạng thì sửa `Yt.kt`.
- Phát: trang `m.youtube.com/watch?v=…` trong WebView, script `kid.js` giấu mọi thứ trừ thẻ `<video>`.
- Giao diện: `app/src/main/assets/ui.html`, nói chuyện với Kotlin qua `KT.call(...)`.

## Build và phát hành
```
.\gradlew.bat assembleDebug
.\release.ps1 -Notes "Mô tả thay đổi"
```
⚠️ Phải build trên **máy tính này** (khóa ký `%USERPROFILE%\.android\debug.keystore`, giống YT AdFree).

## Lưu ý
Chặn quảng cáo trái Điều khoản dịch vụ của YouTube: chỉ dùng trong nhà, không đưa lên cửa hàng app.
