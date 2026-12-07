-- Reference lots, sections, slots, and tariffs (no demo user passwords here; demo accounts are profile-gated)

INSERT INTO parking_lot (name, address, latitude, longitude, plate_format, active) VALUES
    ('Saddar', 'Bank Road, Saddar, Rawalpindi', 33.5973, 73.0515, 'PAKISTAN', TRUE),
    ('Blue Area', 'Jinnah Avenue, Blue Area, Islamabad', 33.7077, 73.0561, 'PAKISTAN', TRUE),
    ('F-7 Markaz', 'Jinnah Super Market, F-7 Markaz, Islamabad', 33.7215, 73.0569, 'PAKISTAN', TRUE);

-- 4 sections per lot: S1, S2, L1, L2
INSERT INTO section (lot_id, code)
SELECT l.id, s.code
FROM parking_lot l
CROSS JOIN (
    SELECT 'S1' AS code
    UNION ALL SELECT 'S2'
    UNION ALL SELECT 'L1'
    UNION ALL SELECT 'L2'
) s;

-- 10 slots per section (40 slots per lot), ordered by section and slot number
INSERT INTO slot (section_id, number, distance_rank, status, version)
SELECT sec.id,
       n.num,
       (CASE sec.code
            WHEN 'S1' THEN 0
            WHEN 'S2' THEN 10
            WHEN 'L1' THEN 20
            ELSE 30
        END) + n.num,
       'FREE',
       0
FROM section sec
CROSS JOIN (
    SELECT 1 AS num
    UNION ALL SELECT 2
    UNION ALL SELECT 3
    UNION ALL SELECT 4
    UNION ALL SELECT 5
    UNION ALL SELECT 6
    UNION ALL SELECT 7
    UNION ALL SELECT 8
    UNION ALL SELECT 9
    UNION ALL SELECT 10
) n;

-- Default tariffs (in paisa: Rs 50 = 5000, Rs 80 = 8000, Rs 100 = 10000)
INSERT INTO tariff (lot_id, type, rate_paisa, peak_rate_paisa, peak_start, peak_end, grace_minutes)
SELECT id, 'PEAK', 5000, 8000, TIME '17:00:00', TIME '21:00:00', 10
FROM parking_lot WHERE name = 'Saddar';

INSERT INTO tariff (lot_id, type, rate_paisa, peak_rate_paisa, peak_start, peak_end, grace_minutes)
SELECT id, 'HOURLY', 5000, NULL, NULL, NULL, 10
FROM parking_lot WHERE name = 'Blue Area';

INSERT INTO tariff (lot_id, type, rate_paisa, peak_rate_paisa, peak_start, peak_end, grace_minutes)
SELECT id, 'FLAT', 10000, NULL, NULL, NULL, 10
FROM parking_lot WHERE name = 'F-7 Markaz';
