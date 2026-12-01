package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.rikkei.cinemabox.booking.Booking;
import vn.rikkei.cinemabox.booking.BookingRepository;
import vn.rikkei.cinemabox.booking.BookingResponse;
import vn.rikkei.cinemabox.booking.CreateBookingRequest;
import vn.rikkei.cinemabox.common.ApiError;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookingApiTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Showtime createShowtime(long price, int seats) {
        Showtime s = new Showtime();
        s.setMovie(movieRepository.findById(1L).orElseThrow());
        s.setRoom(roomRepository.findById(1L).orElseThrow());
        s.setStartTime(LocalDateTime.of(2026, 12, 10, 19, 0));
        s.setPrice(price);
        s.setAvailableSeats(seats);
        return showtimeRepository.saveAndFlush(s);
    }

    private long countConfirmedBookingsForShowtime(Long showtimeId) {
        return bookingRepository.findAll().stream()
                .filter(b -> b.getShowtime().getId().equals(showtimeId) && "CONFIRMED".equals(b.getStatus()))
                .count();
    }

    private int sumConfirmedQuantityForShowtime(Long showtimeId) {
        return bookingRepository.findAll().stream()
                .filter(b -> b.getShowtime().getId().equals(showtimeId) && "CONFIRMED".equals(b.getStatus()))
                .mapToInt(Booking::getQuantity)
                .sum();
    }

    @Test
    void datVe_duLieuSai_tra400ValidationFailed() {
        ResponseEntity<ApiError> res = rest.postForEntity(
                "/api/bookings",
                Map.of("customerId", 2, "showtimeId", 9, "quantity", 9),
                ApiError.class);

        assertEquals(HttpStatus.BAD_REQUEST, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals("VALIDATION_FAILED", res.getBody().error());
        assertTrue(res.getBody().details().stream().anyMatch(d -> "quantity".equals(d.field())));
    }

    @Test
    void datVe_jsonHong_tra400BadRequest() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> entity = new HttpEntity<>("{ \"customerId\": 2, \"quantity\": \"abc\" }", headers);

        ResponseEntity<ApiError> res = rest.postForEntity("/api/bookings", entity, ApiError.class);

        assertEquals(HttpStatus.BAD_REQUEST, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals("BAD_REQUEST", res.getBody().error());
    }

    @Test
    void datVe_khachHoacSuatKhongTonTai_tra404NotFound() {
        ResponseEntity<ApiError> missingCustomer = rest.postForEntity(
                "/api/bookings", new CreateBookingRequest(99999L, 1L, 1), ApiError.class);
        assertEquals(HttpStatus.NOT_FOUND, missingCustomer.getStatusCode());
        assertEquals("NOT_FOUND", missingCustomer.getBody().error());

        ResponseEntity<ApiError> missingShowtime = rest.postForEntity(
                "/api/bookings", new CreateBookingRequest(2L, 99999L, 1), ApiError.class);
        assertEquals(HttpStatus.NOT_FOUND, missingShowtime.getStatusCode());
        assertEquals("NOT_FOUND", missingShowtime.getBody().error());
    }

    @Test
    void datVe_khachGoldGiam15PhanTramVaDatDungSoGheConLai() {
        // Giá 100.001đ để kiểm tra làm tròn xuống tới đồng: 2 * 100.001 * 85 / 100 = 170.001
        Showtime showtime = createShowtime(100_001L, 3);

        // Customer 1 là GOLD trong data.sql
        ResponseEntity<BookingResponse> goldRes = rest.postForEntity(
                "/api/bookings", new CreateBookingRequest(1L, showtime.getId(), 2), BookingResponse.class);

        assertEquals(HttpStatus.CREATED, goldRes.getStatusCode());
        assertNotNull(goldRes.getBody());
        assertEquals(170_001L, goldRes.getBody().totalAmount());
        assertEquals("CONFIRMED", goldRes.getBody().status());
        assertNotNull(goldRes.getBody().paymentRef());

        // Customer 2 là STANDARD, đặt đúng 1 ghế còn lại
        ResponseEntity<BookingResponse> stdRes = rest.postForEntity(
                "/api/bookings", new CreateBookingRequest(2L, showtime.getId(), 1), BookingResponse.class);

        assertEquals(HttpStatus.CREATED, stdRes.getStatusCode());
        assertEquals(100_001L, stdRes.getBody().totalAmount());

        Showtime updated = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(0, updated.getAvailableSeats());
    }

    @Test
    void datVe_khongDuGhe_tra409NotEnoughSeatsVaKhongDoiDuLieu() {
        Showtime showtime = createShowtime(100_000L, 2);

        ResponseEntity<ApiError> res = rest.postForEntity(
                "/api/bookings", new CreateBookingRequest(2L, showtime.getId(), 3), ApiError.class);

        assertEquals(HttpStatus.CONFLICT, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals("NOT_ENOUGH_SEATS", res.getBody().error());

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(2, after.getAvailableSeats());
        assertEquals(0, countConfirmedBookingsForShowtime(showtime.getId()));
    }

    @Test
    void datVe_thanhToanBiTuChoi_tra402VaHoanTacDuLieu() {
        // FakePaymentGateway từ chối khi totalAmount > 1.000.000đ (5 * 250.000 = 1.250.000đ)
        Showtime showtime = createShowtime(250_000L, 10);

        ResponseEntity<ApiError> res = rest.postForEntity(
                "/api/bookings", new CreateBookingRequest(2L, showtime.getId(), 5), ApiError.class);

        assertEquals(HttpStatus.PAYMENT_REQUIRED, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals("PAYMENT_FAILED", res.getBody().error());

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(10, after.getAvailableSeats(), "Phải hoàn tác available_seats khi thanh toán lỗi");
        assertEquals(0, countConfirmedBookingsForShowtime(showtime.getId()),
                "Không được còn vé CONFIRMED nào khi thanh toán bị từ chối");
    }

    @Test
    void huyVe_thanhCongHoanGhe_vaHuyLaiBao409InvalidState() {
        Showtime showtime = createShowtime(100_000L, 5);

        ResponseEntity<BookingResponse> created = rest.postForEntity(
                "/api/bookings", new CreateBookingRequest(2L, showtime.getId(), 3), BookingResponse.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        Long bookingId = created.getBody().id();
        assertEquals(2, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());

        ResponseEntity<BookingResponse> cancelled = rest.postForEntity(
                "/api/bookings/" + bookingId + "/cancel", null, BookingResponse.class);
        assertEquals(HttpStatus.OK, cancelled.getStatusCode());
        assertEquals("CANCELLED", cancelled.getBody().status());
        assertEquals(5, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());

        // Huỷ lại lần 2 -> 409 INVALID_STATE, không cộng thừa ghế
        ResponseEntity<ApiError> secondCancel = rest.postForEntity(
                "/api/bookings/" + bookingId + "/cancel", null, ApiError.class);
        assertEquals(HttpStatus.CONFLICT, secondCancel.getStatusCode());
        assertEquals("INVALID_STATE", secondCancel.getBody().error());
        assertEquals(5, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());

        // Huỷ vé không tồn tại -> 404 NOT_FOUND
        ResponseEntity<ApiError> notFoundCancel = rest.postForEntity(
                "/api/bookings/99999/cancel", null, ApiError.class);
        assertEquals(HttpStatus.NOT_FOUND, notFoundCancel.getStatusCode());
        assertEquals("NOT_FOUND", notFoundCancel.getBody().error());
    }

    @Test
    void coSoDuLieu_chanSoGheAm() {
        Showtime showtime = createShowtime(100_000L, 1);
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("UPDATE showtimes SET available_seats = -1 WHERE id = ?", showtime.getId()));
    }

    @Test
    void datVeDongThoi_motSuat_khongBanVuotGhe() throws Exception {
        int initialSeats = 10;
        int totalThreads = 20;
        Showtime showtime = createShowtime(100_000L, initialSeats);

        List<Integer> statuses = runConcurrentBookings(totalThreads, i ->
                new CreateBookingRequest(2L, showtime.getId(), 1));

        long createdCount = statuses.stream().filter(s -> s == 201).count();
        long conflictCount = statuses.stream().filter(s -> s == 409).count();

        assertEquals(initialSeats, createdCount, "Phải bán đúng bằng số ghế còn trống");
        assertEquals(totalThreads - initialSeats, conflictCount, "Các request dư phải trả 409");
        assertEquals(totalThreads, createdCount + conflictCount, "Không được có lỗi 500 hay mã lạ");

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(0, after.getAvailableSeats());
        assertEquals(initialSeats, after.getAvailableSeats() + sumConfirmedQuantityForShowtime(showtime.getId()));
    }

    @Test
    void datVeDongThoi_haiSuat_khongSuatNaoBanVuot() throws Exception {
        Showtime showtimeA = createShowtime(100_000L, 6);
        Showtime showtimeB = createShowtime(100_000L, 6);

        List<Integer> statuses = runConcurrentBookings(20, i -> {
            Long sid = (i % 2 == 0) ? showtimeA.getId() : showtimeB.getId();
            return new CreateBookingRequest(2L, sid, 1);
        });

        long createdCount = statuses.stream().filter(s -> s == 201).count();
        long conflictCount = statuses.stream().filter(s -> s == 409).count();
        assertEquals(12, createdCount);
        assertEquals(8, conflictCount);

        Showtime afterA = showtimeRepository.findById(showtimeA.getId()).orElseThrow();
        Showtime afterB = showtimeRepository.findById(showtimeB.getId()).orElseThrow();
        assertEquals(0, afterA.getAvailableSeats());
        assertEquals(0, afterB.getAvailableSeats());
        assertEquals(6, sumConfirmedQuantityForShowtime(showtimeA.getId()));
        assertEquals(6, sumConfirmedQuantityForShowtime(showtimeB.getId()));
    }

    @Test
    void datVeDongThoi_lanThanhToanLoi_duLieuVaMaTraVeDung() throws Exception {
        // 10 ghế, giá 550.000đ, mỗi request đặt 2 ghế:
        // - Khách GOLD (id=1): 2 * 550.000 * 85% = 935.000đ <= 1.000.000 -> 201
        // - Khách STANDARD (id=2): 2 * 550.000 = 1.100.000đ > 1.000.000 -> 402 PAYMENT_FAILED
        // Tổng 3 request GOLD tối đa cần 6 ghế nên luôn còn >= 4 ghế cho các request STANDARD chạm tới cổng thanh toán.
        Showtime showtime = createShowtime(550_000L, 10);

        List<Integer> statuses = runConcurrentBookings(6, i -> {
            Long customerId = (i % 2 == 0) ? 1L : 2L;
            return new CreateBookingRequest(customerId, showtime.getId(), 2);
        });

        long createdCount = statuses.stream().filter(s -> s == 201).count();
        long paymentFailedCount = statuses.stream().filter(s -> s == 402).count();

        assertEquals(3, createdCount);
        assertEquals(3, paymentFailedCount);

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(4, after.getAvailableSeats());
        assertEquals(6, sumConfirmedQuantityForShowtime(showtime.getId()));
        assertEquals(10, after.getAvailableSeats() + sumConfirmedQuantityForShowtime(showtime.getId()));
    }

    private List<Integer> runConcurrentBookings(
            int threadCount, java.util.function.IntFunction<CreateBookingRequest> requestFactory)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            final int idx = i;
            Callable<Integer> task = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                ResponseEntity<String> res = rest.postForEntity(
                        "/api/bookings", requestFactory.apply(idx), String.class);
                return res.getStatusCode().value();
            };
            futures.add(pool.submit(task));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        return statuses;
    }
}
