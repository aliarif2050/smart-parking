package pk.edu.nust.mcs.parking.infrastructure.seed;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateRepository;

/**
 * Seeds non-user demo reference records (such as flagged plates) exclusively under the {@code demo} profile.
 */
@Component
@Profile("demo")
public class DemoDataSeeder implements SmartInitializingSingleton {

    public static final String DEMO_FLAGGED_PLATE = "BAD999";

    private final FlaggedPlateRepository flaggedPlates;
    private final TransactionTemplate transactionTemplate;

    public DemoDataSeeder(FlaggedPlateRepository flaggedPlates, TransactionTemplate transactionTemplate) {
        this.flaggedPlates = flaggedPlates;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public void afterSingletonsInstantiated() {
        seedAll();
    }

    public void seedAll() {
        transactionTemplate.executeWithoutResult(status -> {
            if (flaggedPlates.findByPlate(DEMO_FLAGGED_PLATE).isEmpty()) {
                flaggedPlates.save(new FlaggedPlateEntity(
                        DEMO_FLAGGED_PLATE,
                        "Demo security watchlist vehicle (TC-23)",
                        true
                ));
            }
        });
    }
}
