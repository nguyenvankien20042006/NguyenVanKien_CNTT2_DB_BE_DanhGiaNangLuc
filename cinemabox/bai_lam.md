# Bài làm CinemaBox – Database + Backend

Họ tên:
Mã sinh viên:
Lớp:

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [ ] I1  - [ ] I2  - [ ] I3  - [ ] Endpoint GET /api/bookings/{id}
- [ ] F1  - [ ] F2  - [ ] F3  - [ ] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Em kết hợp **khoá bi quan ở tầng CSDL (`PESSIMISTIC_WRITE` / `SELECT ... FOR UPDATE`)** trong `ShowtimeRepository.findByIdForUpdate` với **khoá phân đoạn theo `showtimeId` (`ReentrantLock` 256 stripe, chế độ fair)** ở tầng `BookingService`, đồng thời thêm ràng buộc **`CHECK (available_seats >= 0)`** trong `schema.sql`.
- **Vì sao chọn cách này:** Vì `FakePaymentGateway.charge` mất ~80 ms mỗi lần gọi, nếu chỉ khoá ở CSDL thì nhiều luồng cùng lúc sẽ giữ kết nối HikariCP chờ row lock và dễ chạm `LOCK_TIMEOUT=10000` khi tải cao; còn nếu tách trừ ghế trước rồi hoàn trả thủ công khi thanh toán lỗi thì luồng hợp lệ đến sau có thể bị từ chối nhầm `409 NOT_ENOUGH_SEATS` trong lúc luồng khác đang chờ cổng thanh toán rồi thất bại. Khoá theo `showtimeId` giúp các suất chiếu khác nhau vẫn chạy song song, còn các yêu cầu vào cùng một suất được tuần tự hoá gọn nhẹ trong bộ nhớ trước khi mở transaction CSDL, đảm bảo không bán vượt ghế và không từ chối nhầm.
- **Đã kiểm chứng bằng gì:** Đã viết và chạy xanh 3 test đồng thời trong `BookingApiTest` (`datVeDongThoi_motSuat_khongBanVuotGhe`, `datVeDongThoi_haiSuat_khongSuatNaoBanVuot`, `datVeDongThoi_lanThanhToanLoi_duLieuVaMaTraVeDung`) và test `coSoDuLieu_chanSoGheAm` kiểm tra ràng buộc `CHECK` trong H2.

### Cách bạn hoàn tác khi thanh toán lỗi

Toàn bộ nghiệp vụ `doCreateBooking` chạy trong một transaction qua `TransactionTemplate`: sau khi khoá bản ghi `Showtime` bằng `PESSIMISTIC_WRITE` và kiểm tra đủ ghế, service trừ `available_seats` và gọi `showtimeRepository.saveAndFlush(showtime)`, rồi mới gọi `paymentGateway.charge(customerId, totalAmount)`. Khi cổng thanh toán từ chối và ném `PaymentFailedException` (một `RuntimeException`), `TransactionTemplate` tự động rollback toàn bộ transaction CSDL nên `available_seats` được hoàn tác nguyên trạng và không có dòng `Booking` nào được lưu; sau đó `GlobalExceptionHandler` bắt `PaymentFailedException` và trả về HTTP `402 PAYMENT_FAILED` theo đúng cấu trúc `ApiError`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp `src/test/java/vn/rikkei/cinemabox/BookingApiTest.java` (11 test, tất cả đều chạy xanh cùng 2 test của `TuKiemTraTest`):
1. `datVe_duLieuSai_tra400ValidationFailed`: gửi `quantity = 9` vượt giới hạn 1–8, kiểm tra trả về `400 VALIDATION_FAILED` và `details` chứa trường `quantity`.
2. `datVe_jsonHong_tra400BadRequest`: gửi JSON sai kiểu (`"quantity": "abc"`), kiểm tra trả về `400 BAD_REQUEST` (không phát sinh 500).
3. `datVe_khachHoacSuatKhongTonTai_tra404NotFound`: gửi `customerId` hoặc `showtimeId` không tồn tại, kiểm tra trả về `404 NOT_FOUND`.
4. `datVe_khachGoldGiam15PhanTramVaDatDungSoGheConLai`: kiểm tra khách `GOLD` được giảm 15% làm tròn xuống tới đồng (`2 * 100.001 * 85 / 100 = 170.001`), khách `STANDARD` đặt đúng số ghế còn lại thành công (`201`), và `available_seats` về `0`.
5. `datVe_khongDuGhe_tra409NotEnoughSeatsVaKhongDoiDuLieu`: đặt vượt số ghế còn trống, kiểm tra trả về `409 NOT_ENOUGH_SEATS`, `available_seats` giữ nguyên và không có vé `CONFIRMED` mới.
6. `datVe_thanhToanBiTuChoi_tra402VaHoanTacDuLieu`: đặt đơn có `totalAmount = 1.250.000đ` vượt hạn mức `FakePaymentGateway`, kiểm tra trả về `402 PAYMENT_FAILED`, `available_seats` được hoàn tác về giá trị ban đầu và không còn vé `CONFIRMED`.
7. `huyVe_thanhCongHoanGhe_vaHuyLaiBao409InvalidState`: kiểm tra `POST /api/bookings/{id}/cancel` trả `200`, chuyển `status` thành `CANCELLED` và cộng trả ghế; huỷ lại lần 2 trả `409 INVALID_STATE`; huỷ vé không tồn tại trả `404 NOT_FOUND`.
8. `coSoDuLieu_chanSoGheAm`: chạy SQL cập nhật `available_seats = -1` trực tiếp qua `JdbcTemplate`, kiểm tra CSDL ném `DataIntegrityViolationException` do ràng buộc `CHECK`.
9. `datVeDongThoi_motSuat_khongBanVuotGhe`: 20 luồng đồng thời đặt vào một suất 10 ghế, kiểm tra đúng 10 request `201`, 10 request `409`, `available_seats = 0` và tổng ghế khớp vé `CONFIRMED`.
10. `datVeDongThoi_haiSuat_khongSuatNaoBanVuot`: 20 luồng đồng thời đặt xen kẽ vào 2 suất (mỗi suất 6 ghế), kiểm tra mỗi suất bán đúng 6 vé, không suất nào vượt ghế.
11. `datVeDongThoi_lanThanhToanLoi_duLieuVaMaTraVeDung`: 6 luồng đồng thời (3 `GOLD` thành công `935.000đ`, 3 `STANDARD` vượt hạn mức `1.100.000đ`) trên suất 10 ghế, kiểm tra đúng 3 mã `201`, 3 mã `402`, `available_seats` còn 4.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Thiết kế `POST /api/bookings`, kiểm tra dữ liệu, giảm 15% cho GOLD, xử lý lỗi tập trung và hoàn tác khi `PaymentGateway` lỗi | Tạo `CreateBookingRequest`, `BookingResponse`, `NotEnoughSeatsException`, cập nhật `GlobalExceptionHandler` cho `400/402/404/409`, dùng `TransactionTemplate` rollback khi ném `PaymentFailedException` | **Giữ** cấu trúc DTO/exception và rollback qua `TransactionTemplate`; **sửa** phép tính giảm 15% từ số thực `0.85` sang số nguyên `(baseAmount * 85L) / 100L` để tránh sai số dấu phẩy động và kiểm chứng qua test `datVe_khachGoldGiam15PhanTramVaDatDungSoGheConLai` |
| 2 | Cách chống bán vượt ghế khi nhiều request đặt cùng lúc mà vẫn đúng khi lẫn request thanh toán bị từ chối | Đề xuất 2 hướng: (A) trừ ghế trước rồi bù trừ sau thanh toán, hoặc (B) khoá theo `showtimeId` (`ReentrantLock` 256 stripe) kết hợp `PESSIMISTIC_WRITE` trong transaction | **Loại bỏ** hướng (A) vì khi request lỗi thanh toán đang giữ tạm ghế trong 80 ms, request hợp lệ cùng lúc có thể bị trả `409` nhầm; **giữ** hướng (B) và **kiểm chứng** bằng test `datVeDongThoi_lanThanhToanLoi_duLieuVaMaTraVeDung` (3 `201`, 3 `402`, không từ chối nhầm) |
| 3 | Bổ sung phần nâng cao: `POST /api/bookings/{id}/cancel`, ràng buộc `CHECK (available_seats >= 0)` và bộ test JUnit 5 đồng thời | Thêm `CHECK (available_seats >= 0)` vào `schema.sql`, `cancelBooking` dùng `findByIdForUpdate` cho cả `Booking` và `Showtime`, viết `BookingApiTest` dùng `TestRestTemplate` + `CountDownLatch` | **Giữ** toàn bộ và **sửa** các test để mỗi test tự tạo `Showtime` riêng biệt nhằm tránh ảnh hưởng chéo dữ liệu giữa các test; kiểm chứng bằng `./gradlew.bat test` đạt 13/13 test xanh |
