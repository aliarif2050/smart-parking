package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link VehicleEntity}.
 */
public interface VehicleRepository extends JpaRepository<VehicleEntity, Long> {

    List<VehicleEntity> findByUserId(Long userId);

    Optional<VehicleEntity> findByPlate(String plate);
}
