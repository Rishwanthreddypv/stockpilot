-- Fresh seeds and in-place renames use the same ordered product families.
-- Specifications are illustrative inventory descriptions, not manufacturer SKUs.
CREATE TEMP VIEW seed_catalog AS
WITH categories (first_item, last_item, products) AS (
    VALUES
        (1, 30000, ARRAY[
            'Dell Latitude 5450 laptop, 14-inch',
            'HP ProBook 440 G11 laptop, 14-inch',
            'Lenovo ThinkPad E14 Gen 6 laptop, graphite',
            'Samsung ViewFinity S6 monitor, 27-inch',
            'Dell OptiPlex Micro desktop, black',
            'HP EliteBook 840 G11 laptop, silver',
            'Lenovo ThinkCentre Tiny desktop, black',
            'Samsung Galaxy Tab A9+ tablet, 64 GB',
            'Dell UltraSharp U2723QE monitor, 27-inch',
            'HP Pro Mini 400 desktop, black'
        ]),
        (30001, 55000, ARRAY[
            'Logitech M185 wireless mouse, grey',
            'TP-Link Archer T3U Plus USB Wi-Fi adapter',
            'SanDisk Ultra Flair USB drive, 64 GB',
            'Kingston DataTraveler Exodia USB drive, 128 GB',
            'Logitech K380s Pebble Keys 2 keyboard, graphite',
            'TP-Link UH700 USB hub, 7-port',
            'SanDisk Extreme Portable SSD, 1 TB',
            'Kingston Canvas Select Plus microSD card, 128 GB',
            'Logitech C920s HD Pro webcam'
        ]),
        (55001, 80000, ARRAY[
            'JK Copier A4 paper, 75 gsm ream',
            'Camlin whiteboard markers, assorted pack',
            'Kangaro DS-45 desktop stapler, black',
            'Classmate A4 ruled notebook, 160 pages',
            'JK Copier A3 paper, 75 gsm ream',
            'Camlin permanent markers, black pack',
            'Kangaro two-hole paper punch, blue',
            'Classmate ruled exercise notebook, 120 pages'
        ]),
        (80001, 100000, ARRAY[
            'Bosch Professional GSB 18V cordless drill',
            'Stanley FATMAX tape measure, 5 m',
            '3M Scotch heavy-duty carton sealing tape, clear',
            'Stanley SortMaster parts organizer, yellow and black',
            'Bosch Professional masonry drill bit set',
            '3M Scotch-Brite hand pads, general-purpose pack',
            'Stanley utility knife, retractable blade',
            '3M Safety-Walk anti-slip tape, black',
            'Bosch Professional screwdriver bit set'
        ]),
        (100001, 120000, ARRAY[
            'Brother HL-L2460DW laser printer, monochrome',
            'TP-Link Archer AX55 Wi-Fi router',
            'BenQ GW2480 desktop monitor, 24-inch',
            'Epson EB-FH52 meeting-room projector',
            'StarTech Cat6 Ethernet patch cable, 3 m',
            'IKEA BROR steel shelving unit, black',
            'Epson EcoTank L3250 all-in-one printer',
            'Ugreen HDMI cable, 2 m',
            'NETGEAR GS108 unmanaged network switch, 8-port',
            'Seagate Expansion portable hard drive, 2 TB'
        ])
),
numbered AS (
    SELECT n, 'SEED120K-' || lpad(n::text, 6, '0') AS sku,
           products[1 + (n - first_item) % cardinality(products)] AS product
    FROM categories
    CROSS JOIN LATERAL generate_series(first_item, last_item) AS series(n)
)
SELECT n, sku, product || ' [' || sku || ']' AS name
FROM numbered;
