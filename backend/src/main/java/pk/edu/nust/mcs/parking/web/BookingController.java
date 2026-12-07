package pk.edu.nust.mcs.parking.web;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.application.BookingService;
import pk.edu.nust.mcs.parking.application.BookingService.BookingView;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;
import pk.edu.nust.mcs.parking.web.dto.ParkingDtos.CreateBookingRequest;

/**
 * Driver advance-booking endpoints (F3).
 */
@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BookingView createBooking(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateBookingRequest request) {
        if (principal == null) {
            throw new InsufficientAuthenticationException("Authentication required");
        }
        return bookingService.createBooking(
                principal.getId(),
                request.slotId(),
                request.plate(),
                request.startAt(),
                request.endAt()
        );
    }

    @GetMapping("/mine")
    public List<BookingView> myBookings(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new InsufficientAuthenticationException("Authentication required");
        }
        return bookingService.getMyBookings(principal.getId());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelBooking(
            @PathVariable long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new InsufficientAuthenticationException("Authentication required");
        }
        bookingService.cancelBooking(principal.getId(), id);
    }
}
