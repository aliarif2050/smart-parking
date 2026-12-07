package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link ParkingLotEntity}.
 */
public interface ParkingLotRepository extends JpaRepository<ParkingLotEntity, Long> {

    List<ParkingLotEntity> findByActiveTrueOrderByIdAsc();

    Optional<ParkingLotEntity> findByNameIgnoreCase(String name);
}
