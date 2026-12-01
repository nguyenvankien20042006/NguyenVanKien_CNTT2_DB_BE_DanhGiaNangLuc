package vn.rikkei.cinemabox.booking;

/** Ném ra khi thao tác không hợp lệ với trạng thái hiện tại của vé. GlobalExceptionHandler chuyển thành 409 INVALID_STATE. */
public class InvalidBookingStateException extends RuntimeException {

    public InvalidBookingStateException(String message) {
        super(message);
    }
}
