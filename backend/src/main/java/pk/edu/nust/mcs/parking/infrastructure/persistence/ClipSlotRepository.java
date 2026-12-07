package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link ClipSlotEntity}.
 */
public interface ClipSlotRepository extends JpaRepository<ClipSlotEntity, Long> {

    List<ClipSlotEntity> findByClipIdOrderBySlotIdAsc(Long clipId);

    List<ClipSlotEntity> findByClipIdInOrderByClipIdAscSlotIdAsc(Collection<Long> clipIds);

    void deleteByClipId(Long clipId);
}
