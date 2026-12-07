package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;

/**
 * Spring Data repository for {@link ParkingSessionEntity}.
 */
public interface ParkingSessionRepository extends JpaRepository<ParkingSessionEntity, Long> {

    boolean existsByLotIdAndPlateAndStatusIn(Long lotId, String plate, Collection<SessionStatus> statuses);

    List<ParkingSessionEntity> findByLotIdAndStatusOrderByEntryAtAscIdAsc(Long lotId, SessionStatus status);

    Optional<ParkingSessionEntity> findByLotIdAndPlateAndStatus(Long lotId, String plate, SessionStatus status);

    Optional<ParkingSessionEntity> findByLotIdAndTicketCode(Long lotId, String ticketCode);

    Optional<ParkingSessionEntity> findByTicketCode(String ticketCode);

    List<ParkingSessionEntity> findByLotIdAndStatusAndParkedAtIsNullOrderByEntryAtAscIdAsc(
            Long lotId, SessionStatus status);

    Optional<ParkingSessionEntity> findFirstByLotIdAndAssignedSlotIdAndStatusAndParkedAtIsNull(
            Long lotId, Long assignedSlotId, SessionStatus status);

    boolean existsByLotIdAndActualSlotIdAndStatusAndIdNot(
            Long lotId, Long actualSlotId, SessionStatus status, Long excludeSessionId);

    boolean existsByLotIdAndAssignedSlotIdAndStatusAndParkedAtIsNullAndIdNot(
            Long lotId, Long assignedSlotId, SessionStatus status, Long excludeSessionId);

    List<ParkingSessionEntity> findByBookingIdInOrPlateInOrderByEntryAtDescIdDesc(
            Collection<Long> bookingIds, Collection<String> plates);

    List<ParkingSessionEntity> findByBookingIdInOrderByEntryAtDescIdDesc(Collection<Long> bookingIds);

    List<ParkingSessionEntity> findByPlateInOrderByEntryAtDescIdDesc(Collection<String> plates);

    long countByStatus(SessionStatus status);

    List<ParkingSessionEntity> findByStatusAndEntryAtLessThanEqual(SessionStatus status, Instant cutoff);

    List<ParkingSessionEntity> findByLotIdOrderByEntryAtAscIdAsc(Long lotId);

    List<ParkingSessionEntity> findAllByOrderByEntryAtAscIdAsc();

    List<ParkingSessionEntity> findByReplayRunIdOrderByIdAsc(Long replayRunId);

    void deleteByReplayRunId(Long replayRunId);
}
