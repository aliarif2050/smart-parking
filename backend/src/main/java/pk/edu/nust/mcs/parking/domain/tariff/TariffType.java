package pk.edu.nust.mcs.parking.domain.tariff;

/**
 * Supported tariff pricing strategies configured per parking lot.
 */
// SC:ENUM - enumerates the three tariff policy variants in the database and API
public enum TariffType {
    HOURLY,
    FLAT,
    PEAK
}
