# Katalon 8 kịch bản P04/P07/S03 trên một commit, 19/12/2026

**Suite:** `tests/katalon/CTMS-Katalon/Test Suites/TS_PA5_P04_P07_S03` (KAT-P04-01…03, KAT-P07-01…02, KAT-S03-01…03).
**Commit app:** `7f83bf8` (backend = `main` `802b3ac`, giao diện S02/S03 của nhánh `CTMS-30-31-s02-s03-ui`).
**Môi trường:** stack dùng một lần `team11-qa-ui`, Katalon Studio 11.7.0, Chrome 159.0.8154.108, Windows 11, profile
`local` do `setup/s03_setup.py` sinh. **Tester:** Đinh Đức Hiếu.

| Lượt | Giờ (VN) | Kết quả | File |
|---|---|---|---|
| 1 | 18:11:35 | 7 Passed, 1 Failed (KAT-P07-01) | `run1-*.csv`, `run1-*.xml`, `run1-KAT-P07-01-failure.png` |
| 2 | 22:25:09 | **8/8 Passed**, 1 phút 56 s | `run2-*.csv`, `run2-*.xml`, `run2-log-viewer-8-passed.jpg`, `run2-job-progress-8-passed.jpg` |
| 3 | 23:32:16 | **8/8 Passed**, 1 phút 57 s, trên commit giao diện mới `f90e0d5` | `run3-*.csv`, `run3-*.xml` |

Lượt 1: KAT-P07-01 tìm `//aside//p[normalize-space()='4 ghế còn trống']` nhưng #37 đã chuyển dòng này sang
`<b>` trong `.seat-count-highlight`. Ảnh lỗi cho thấy UI vẫn hiện đúng "4 ghế còn trống" và đúng trạng thái ghế, nên
đây là lỗi locator của script, không phải lỗi app. Đã sửa locator (nhận cả `<p>` và `<b>`), sinh lại dữ liệu S03 rồi
chạy lượt 2 trên cùng stack và cùng commit.

Trong JUnit/CSV, tên máy, IP và đường dẫn cá nhân đã thay bằng `REDACTED`/`<repo>`. Mật khẩu Staff gõ qua WebDriver nên
không có trong log. DB sau lượt 2: vé hợp lệ thành CheckedIn với 1 audit; vé đã check-in giữ 1 audit; vé đã hủy 0 audit.

Lượt 3: PR #68 làm lại giao diện S02/S03 (commit `f90e0d5`, backend vẫn là `main` `802b3ac`), nên chạy lại cả suite
trên cùng stack sau khi build lại web, với dữ liệu S03 sinh mới. Không phải sửa script hay locator. DB sau lượt 3 giống
lượt 2: vé hợp lệ CheckedIn + 1 audit, vé đã check-in giữ 1 audit, vé đã hủy 0 audit.
