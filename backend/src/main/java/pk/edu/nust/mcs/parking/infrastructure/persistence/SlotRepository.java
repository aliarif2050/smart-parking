package pk.edu.nust.mcs.parking.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;

/**
 * Spring Data repository for {@link SlotEntity} with pessimistic row-locking queries for allocation.
 */
public interface SlotRepository extends JpaRepository<SlotEntity, Long> {

    @Query("""
            SELECT s FROM SlotEntity s
            JOIN FETCH s.section sec
            WHERE sec.lot.id = :lotId
            ORDER BY sec.id ASC, s.number ASC
            """)
    List<SlotEntity> findWithSectionByLotId(@Param("lotId") Long lotId);

    @Query("""
            SELECT s FROM SlotEntity s
            JOIN FETCH s.section sec
            WHERE sec.lot.id IN :lotIds
            ORDER BY sec.lot.id ASC, sec.id ASC, s.number ASC
            """)
    List<SlotEntity> findWithSectionByLotIdIn(@Param("lotIds") List<Long> lotIds);

    // SC:CONCURRENCY - pessimistic write lock serializes concurrent slot allocation across requests
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s FROM SlotEntity s
            WHERE s.section.lot.id = :lotId
              AND s.status = :status
            ORDER BY s.distanceRank ASC, s.id ASC
            """)
    List<SlotEntity> findByLotIdAndStatusForUpdate(@Param("lotId") Long lotId, @Param("status") SlotStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SlotEntity s WHERE s.id = :slotId")
    Optional<SlotEntity> findByIdForUpdate(@Param("slotId") Long slotId);

    long countBySectionLotIdAndStatus(Long lotId, SlotStatus status);

    boolean existsBySectionIdAndNumber(Long sectionId, int number);

    boolean existsBySectionId(Long sectionId);
}
