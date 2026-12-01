package vn.rikkei.cinemabox.booking;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.payment.PaymentGateway;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@Service
public class BookingService {

    private static final String STATUS_CONFIRMED = "CONFIRMED";
    private static final String STATUS_CANCELLED = "CANCELLED";
    private static final String MEMBER_GOLD = "GOLD";
    private static final int LOCK_STRIPES = 256;

    private final BookingRepository bookingRepository;
    private final CustomerRepository customerRepository;
    private final ShowtimeRepository showtimeRepository;
    private final PaymentGateway paymentGateway;
    private final TransactionTemplate transactionTemplate;
    private final ReentrantLock[] showtimeLocks = new ReentrantLock[LOCK_STRIPES];

    public BookingService(
            BookingRepository bookingRepository,
            CustomerRepository customerRepository,
            ShowtimeRepository showtimeRepository,
            PaymentGateway paymentGateway,
            PlatformTransactionManager transactionManager) {
        this.bookingRepository = bookingRepository;
        this.customerRepository = customerRepository;
        this.showtimeRepository = showtimeRepository;
        this.paymentGateway = paymentGateway;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        for (int i = 0; i < LOCK_STRIPES; i++) {
            showtimeLocks[i] = new ReentrantLock(true);
        }
    }

    public BookingResponse createBooking(CreateBookingRequest req) {
        ReentrantLock lock = lockForShowtime(req.showtimeId());
        lock.lock();
        try {
            return transactionTemplate.execute(status -> doCreateBooking(req));
        } finally {
            lock.unlock();
        }
    }

    private BookingResponse doCreateBooking(CreateBookingRequest req) {
        Customer customer = customerRepository.findById(req.customerId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách hàng id=" + req.customerId()));

        Showtime showtime = showtimeRepository.findByIdForUpdate(req.showtimeId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy suất chiếu id=" + req.showtimeId()));

        if (showtime.getAvailableSeats() < req.quantity()) {
            throw new NotEnoughSeatsException(
                    "Suất chiếu id=" + req.showtimeId() + " chỉ còn " + showtime.getAvailableSeats() + " ghế");
        }

        long baseAmount = showtime.getPrice() * req.quantity();
        long totalAmount = MEMBER_GOLD.equalsIgnoreCase(customer.getMemberLevel())
                ? (baseAmount * 85L) / 100L
                : baseAmount;

        // Trừ ghế trong transaction trước khi gọi cổng thanh toán; nếu paymentGateway.charge ném
        // PaymentFailedException (RuntimeException), TransactionTemplate sẽ rollback lại available_seats.
        showtime.setAvailableSeats(showtime.getAvailableSeats() - req.quantity());
        showtimeRepository.saveAndFlush(showtime);

        String paymentRef = paymentGateway.charge(customer.getId(), totalAmount);

        Booking booking = new Booking();
        booking.setCustomer(customer);
        booking.setShowtime(showtime);
        booking.setQuantity(req.quantity());
        booking.setTotalAmount(totalAmount);
        booking.setStatus(STATUS_CONFIRMED);
        booking.setPaymentRef(paymentRef);
        booking.setCreatedAt(LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS));

        Booking saved = bookingRepository.save(booking);
        return BookingResponse.from(saved);
    }

    @Transactional
    public BookingResponse cancelBooking(Long id) {
        Booking booking = bookingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + id));

        if (!STATUS_CONFIRMED.equals(booking.getStatus())) {
            throw new InvalidBookingStateException(
                    "Vé id=" + id + " đang ở trạng thái " + booking.getStatus() + ", không thể huỷ");
        }

        Showtime showtime = showtimeRepository.findByIdForUpdate(booking.getShowtime().getId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy suất chiếu id=" + booking.getShowtime().getId()));

        showtime.setAvailableSeats(showtime.getAvailableSeats() + booking.getQuantity());
        booking.setStatus(STATUS_CANCELLED);

        return BookingResponse.from(booking);
    }

    private ReentrantLock lockForShowtime(Long showtimeId) {
        int index = Math.floorMod(showtimeId.hashCode(), LOCK_STRIPES);
        return showtimeLocks[index];
    }
}
