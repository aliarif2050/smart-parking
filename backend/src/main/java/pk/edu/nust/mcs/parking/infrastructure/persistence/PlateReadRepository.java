package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link PlateReadEntity}.
 */
public interface PlateReadRepository extends JpaRepository<PlateReadEntity, Long> {

    List<PlateReadEntity> findByGateOrderByCapturedAtDescIdDesc(String gate);

    @Query("SELECT p FROM PlateReadEntity p WHERE p.clipId = :clipId ORDER BY p.tMs ASC, p.id ASC")
    List<PlateReadEntity> findByClipIdOrderByTMsAscIdAsc(@Param("clipId") Long clipId);

    long countByClipIdIn(java.util.Collection<Long> clipIds);

    void deleteByClipIdIn(java.util.Collection<Long> clipIds);
}
