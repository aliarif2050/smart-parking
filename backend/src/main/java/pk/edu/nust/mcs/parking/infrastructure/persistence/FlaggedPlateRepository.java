package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link FlaggedPlateEntity}.
 */
public interface FlaggedPlateRepository extends JpaRepository<FlaggedPlateEntity, Long> {

    Optional<FlaggedPlateEntity> findByPlate(String plate);

    Optional<FlaggedPlateEntity> findByPlateAndActiveTrue(String plate);
}
