package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link BookingEntity}.
 */
public interface BookingRepository extends JpaRepository<BookingEntity, Long> {

    @Query("""
            SELECT b FROM BookingEntity b
            WHERE b.slot.id IN :slotIds
              AND b.status = pk.edu.nust.mcs.parking.domain.booking.BookingStatus.CONFIRMED
              AND b.endAt > :now
            ORDER BY b.startAt ASC
            """)
    List<BookingEntity> findActiveConfirmedBookingsForSlots(
            @Param("slotIds") Collection<Long> slotIds,
            @Param("now") Instant now);

    @Query("""
            SELECT b FROM BookingEntity b
            JOIN FETCH b.slot s
            JOIN FETCH s.section sec
            WHERE sec.lot.id = :lotId
              AND b.plate = :plate
              AND b.status = pk.edu.nust.mcs.parking.domain.booking.BookingStatus.CONFIRMED
              AND b.startAt <= :now
              AND b.endAt > :now
            ORDER BY b.startAt ASC
            """)
    List<BookingEntity> findMatchingConfirmedInWindow(
            @Param("lotId") Long lotId,
            @Param("plate") String plate,
            @Param("now") Instant now);

    @Query("""
            SELECT DISTINCT b.slot.id FROM BookingEntity b
            WHERE b.slot.section.lot.id = :lotId
              AND b.status IN (
                  pk.edu.nust.mcs.parking.domain.booking.BookingStatus.CONFIRMED,
                  pk.edu.nust.mcs.parking.domain.booking.BookingStatus.CHECKED_IN
              )
              AND b.startAt < :endAt
              AND b.endAt > :startAt
            """)
    List<Long> findBookedSlotIdsOverlapping(
            @Param("lotId") Long lotId,
            @Param("startAt") Instant startAt,
            @Param("endAt") Instant endAt);

    @Query("""
            SELECT COUNT(b) > 0 FROM BookingEntity b
            WHERE b.slot.id = :slotId
              AND b.status IN (
                  pk.edu.nust.mcs.parking.domain.booking.BookingStatus.CONFIRMED,
                  pk.edu.nust.mcs.parking.domain.booking.BookingStatus.CHECKED_IN
              )
              AND b.startAt < :endAt
              AND b.endAt > :startAt
            """)
    boolean existsOverlappingBooking(
            @Param("slotId") Long slotId,
            @Param("startAt") Instant startAt,
            @Param("endAt") Instant endAt);

    @Query("""
            SELECT b FROM BookingEntity b
            JOIN FETCH b.slot s
            JOIN FETCH s.section sec
            WHERE b.userId = :userId
            ORDER BY b.startAt DESC, b.id DESC
            """)
    List<BookingEntity> findByUserIdWithSlotOrderByStartAtDesc(@Param("userId") Long userId);

    @Query("""
            SELECT b FROM BookingEntity b
            JOIN FETCH b.slot s
            WHERE b.status = pk.edu.nust.mcs.parking.domain.booking.BookingStatus.CONFIRMED
              AND b.startAt <= :cutoff
            """)
    List<BookingEntity> findExpiredConfirmedBookings(@Param("cutoff") Instant cutoff);
}
