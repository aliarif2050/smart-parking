package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link OccupancyReadEntity}.
 */
public interface OccupancyReadRepository extends JpaRepository<OccupancyReadEntity, Long> {

    @Query("SELECT o FROM OccupancyReadEntity o WHERE o.clipId = :clipId ORDER BY o.tMs ASC, o.id ASC")
    List<OccupancyReadEntity> findByClipIdOrderByTMsAscIdAsc(@Param("clipId") Long clipId);

    long countByClipIdIn(Collection<Long> clipIds);

    void deleteByClipIdIn(Collection<Long> clipIds);
}
