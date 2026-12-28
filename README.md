# FB Blocker (Android)

Ứng dụng Android dùng **Accessibility Service** để tự động cuộn qua Reels và
gợi ý kết bạn khi bạn đang dùng app Facebook, không cần root.

## Cách hoạt động / How it works

- App xin quyền Accessibility để "đọc" nội dung chữ đang hiển thị trên màn hình
  của app Facebook (giống cách một screen reader hoạt động).
- Khi thấy khối nội dung có chữ khớp với danh sách từ khoá (ví dụ "Reels",
  "Có thể bạn biết", "People You May Know"...), app sẽ tự cuộn (scroll) qua
  khối đó, hoặc tự bấm Back nếu bạn vừa mở tab Reels toàn màn hình.
- App **không** chỉnh sửa, vá hay can thiệp vào file cài đặt của Facebook —
  chỉ quan sát và thao tác ở lớp giao diện, đúng quyền hạn mà Android cho phép
  Accessibility Service.

## Giới hạn cần biết / Limitations

- Facebook đổi giao diện/chuỗi chữ khá thường xuyên → nếu một ngày app hết
  tác dụng, mở app FB Blocker, sửa lại danh sách từ khoá cho khớp chữ mới
  rồi bấm "Lưu cài đặt" (không cần build lại APK).
- Không "xoá" tính năng khỏi Facebook, chỉ ẩn/cuộn qua ở phía người dùng —
  dữ liệu Reels/gợi ý kết bạn vẫn được tải ngầm.
- Chỉ nên cài trực tiếp lên máy bạn (sideload). Nếu định đăng Play Store,
  Google thường từ chối app dùng quyền Accessibility sai mục đích hỗ trợ
  tiếp cận, nên không khuyến khích hướng này.

## Build APK bằng Android Studio

Môi trường build thực tế (compile ra file .apk) cần Android SDK, nên bạn
build trên máy mình bằng Android Studio (máy chat này không có mạng để tải
Android SDK nên không build sẵn APK được, chỉ chuẩn bị toàn bộ source).

1. Cài **Android Studio** (bản mới nhất): https://developer.android.com/studio
2. Mở Android Studio → **Open** → chọn thư mục `FBBlocker` (thư mục chứa file
   `settings.gradle`).
3. Nếu Android Studio hỏi "Create Gradle wrapper" hoặc báo thiếu
   `gradlew`/`gradle-wrapper.properties`, cứ đồng ý để nó tự tạo (project
   không kèm sẵn file wrapper do máy chuẩn bị không có mạng).
4. Chờ **Gradle Sync** chạy xong (lần đầu sẽ tự tải Android SDK, Gradle,
   các thư viện AndroidX — cần có mạng).
5. Menu **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
6. Sau khi build xong, bấm vào thông báo "locate" hoặc tìm file tại:
   `app/build/outputs/apk/debug/app-debug.apk`
7. Copy file `.apk` đó sang điện thoại Android (qua cáp USB, Zalo gửi cho
   chính mình, Google Drive...) rồi mở ra để cài (cần bật "Cài ứng dụng
   không rõ nguồn gốc" cho app bạn dùng để mở file đó).

## Cách dùng trên điện thoại

1. Mở app **FB Blocker**.
2. Bấm **"Mở cài đặt Accessibility"** → tìm mục **FB Blocker** trong danh
   sách → bật lên → xác nhận các cảnh báo của Android (đây là cơ chế chuẩn
   của Android cho mọi app Accessibility, không phải dấu hiệu bất thường).
3. Quay lại app FB Blocker, trạng thái sẽ chuyển thành "đã bật".
4. Bật/tắt 3 công tắc tuỳ ý:
   - Tự động cuộn qua Reels trong News Feed
   - Tự động thoát khi bấm vào tab Reels
   - Tự động cuộn qua gợi ý kết bạn
5. Nếu sau này Facebook đổi chữ (ví dụ đổi "Reels" thành tên khác), sửa ô
   từ khoá tương ứng rồi bấm **"Lưu cài đặt"**.
6. Mở app Facebook như bình thường để thấy hiệu quả.

## Cấu trúc project

```
FBBlocker/
  app/src/main/java/com/thanhcode93/fbblocker/
    MainActivity.kt              # màn hình cài đặt
    FbAccessibilityService.kt    # logic dò & chặn
    Prefs.kt                     # lưu/đọc cấu hình (SharedPreferences)
  app/src/main/res/
    layout/activity_main.xml
    xml/accessibility_service_config.xml
```
