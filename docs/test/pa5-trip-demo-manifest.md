# PA5 CTMS-21 Demo Data Manifest

Status: implementation in `CTMS-21-demo-data`; schedules, fares, vehicle identities,
layouts and seat IDs are synthetic demo data, not a live operator timetable or offer.
Public terminal names and current administrative addresses were checked against
the public sources below on 2026-11-29. No Account, Booking, Payment or Ticket rows
are seeded.

## Route and public place sources

The route order is a demo path through existing terminals; it does not claim that a
real operator currently sells this through-service.

| Stop index | Stop name | Stable Stop UUID | Public address | Source |
|---:|---|---|---|---|
| 0 | Bến xe Nước Ngầm | `21000000-0000-4000-8000-000000000101` | Số 1, đường Ngọc Hồi, Hà Nội | [Bến xe Nước Ngầm - contact](http://benxenuocngam.vn/lien-he); [Nghị quyết 1656](https://xaydungchinhsach.chinhphu.vn/toan-van-nghi-quyet-so-1656-nq-ubtvqh15-sap-xep-cac-dvhc-cap-xa-cua-thanh-pho-ha-noi-nam-2025-119250616192433872.htm) |
| 1 | Bến xe Phủ Lý | `21000000-0000-4000-8000-000000000102` | Quốc lộ 1A, phường Phù Vân, tỉnh Ninh Bình | [Khai Nam Transport - Bến xe Phủ Lý (địa chỉ cũ)](https://khainamtransport.com/ben-xe-phu-ly-ha-nam-2026-dia-chi-gio-hoat-dong-tuyen-xe-noi-bat-kinh-nghiem-di-chuyen/); [UBND phường Phù Vân](https://phuvan.ninhbinh.gov.vn/ban-do-hanh-chinh); [Nghị quyết 1674](https://xaydungchinhsach.chinhphu.vn/toan-van-nghi-quyet-so-1674-nq-ubtvqh15-sap-xep-cac-dvhc-cap-xa-cua-tinh-ninh-binh-nam-2025-119250616203223135.htm) |
| 2 | Bến xe trung tâm Ninh Bình | `21000000-0000-4000-8000-000000000103` | 207 Lê Đại Hành, phường Hoa Lư, tỉnh Ninh Bình | [Visit Ninh Bình - Bến xe Ninh Bình](https://visitninhbinh.com.vn/vi/ben-xe-ninh-binh-phuc-vu-nhu-cau-di-chuyen-cua-du-khach-13239); [Nghị quyết 1674](https://xaydungchinhsach.chinhphu.vn/toan-van-nghi-quyet-so-1674-nq-ubtvqh15-sap-xep-cac-dvhc-cap-xa-cua-tinh-ninh-binh-nam-2025-119250616203223135.htm) |
| 3 | Bến xe Bắc Vinh | `21000000-0000-4000-8000-000000000104` | Phường Vinh Hưng, tỉnh Nghệ An | [Công ty CP Bến xe Nghệ An - Bến xe Bắc Vinh (địa chỉ cũ)](http://benxenghean.com.vn/chi-tiet/don-vi-thanh-vien/1/6/ben-xe-bac-vinh); [Nghị quyết 1678](https://xaydungchinhsach.chinhphu.vn/toan-van-nghi-quyet-so-1678-nq-ubtvqh15-sap-xep-cac-dvhc-cap-xa-cua-tinh-nghe-an-nam-2025-119250616202221533.htm) |

Address notes checked 2026-11-29:

- Nghị quyết 1656, Điều 1 khoản 16, moves only part of former Hoàng Liệt into
  phường Hoàng Mai. The official text does not locate the bus-station parcel
  relative to the new boundary. The seed therefore keeps only the verified
  street and city for Nước Ngầm; it intentionally omits ward and district rather
  than guessing.
- The former Lê Hồng Phong ward, where the Phủ Lý station address is published,
  was merged into phường Phù Vân by Nghị quyết 1674, Điều 1 khoản 110. The Phù
  Vân ward portal confirms that mapping and the new province name is Ninh Bình.
- Nghị quyết 1678, Điều 1 khoản 118, merges former xã Nghi Kim into phường Vinh
  Hưng. The seed omits the former hamlet wording and uses the new ward/province.
- The Ninh Bình station address is normalized to the requested current form:
  `207 Lê Đại Hành, phường Hoa Lư, tỉnh Ninh Bình`.

The route UUID is `21000000-0000-4000-8000-000000000001` and its code is
`PA5-DEMO-NORTH-SOUTH`. The route name and each public vehicle type contain
`DEMO ONLY` so generated times/prices are not presented as an operating service.

## Vehicles, layouts and seat UUIDs

| Template | Vehicle UUID | Layout UUID | Capacity | Physical-seat UUID suffix range |
|---|---|---|---:|---|
| `SEATED_29` | `21000000-0000-4000-8000-000000000201` | `21000000-0000-4000-8000-000000000301` | 29 | 1001-1029 |
| `SEATED_45` | `21000000-0000-4000-8000-000000000202` | `21000000-0000-4000-8000-000000000302` | 45 | 1030-1074 |
| `LIMO_16` | `21000000-0000-4000-8000-000000000203` | `21000000-0000-4000-8000-000000000303` | 16 | 1075-1090 |
| `SLEEPER_34` | `21000000-0000-4000-8000-000000000204` | `21000000-0000-4000-8000-000000000304` | 34 | 1091-1124 |

Each physical-seat UUID is `21000000-0000-4000-8000-` plus its listed suffix
left-padded to 12 digits. Thus every bus has distinct stable seat IDs; capacity
sum is 124. Coordinates are zero-based and ordered by deck, row, column. The
sleeping coach has decks `L` and `U`, 17 seats per deck. Seat labels are `S01...`
for one-deck layouts and `L01...L17` / `U01...U17` for the sleeping coach.

## Schedules, Trips and fares

Schedule UUIDs use the same UUID prefix with suffixes 401-404; Trip UUIDs use
suffixes 501-504. Vehicle-to-Trip assignment follows the table order above.
All Trip dates are `D = tomorrow in Asia/Ho_Chi_Minh` when the seed executes.
Stop times are generated relative to the first departure:

| Trip UUID | First-stop departure | Stop 1 arrival/departure | Stop 2 arrival/departure | Final arrival | Segment fares per consecutive leg (VND) |
|---|---|---|---|---|---|
| `21000000-0000-4000-8000-000000000501` | D 06:00 | +110 / +120 min | +195 / +205 min | +375 min | 70,000 / 55,000 / 100,000 |
| `21000000-0000-4000-8000-000000000502` | D 09:00 | +110 / +120 min | +195 / +205 min | +375 min | 65,000 / 50,000 / 95,000 |
| `21000000-0000-4000-8000-000000000503` | D 13:00 | +110 / +120 min | +195 / +205 min | +375 min | 95,000 / 85,000 / 145,000 |
| `21000000-0000-4000-8000-000000000504` | D 22:30 | D+1 00:20 / 00:30 | D+1 01:45 / 01:55 | D+1 04:45 | 80,000 / 65,000 / 120,000 |

The schedules use `DAILY` only as a database fixture value. Only the four
generated Trip instances exist; the recurrence is not a service promise. Fare
rows contain only adjacent stops; Segment prices are calculated from those rows.
The first-stop cutoff is 30 minutes before that Trip's first departure, including
for a passenger boarding after midnight on the overnight Trip.

## Source of IDs and data

Seed file: `src/backend/src/test/resources/fixtures/pa5_trip_demo.sql`.
It is a local/test runtime seed, not a Flyway migration. The existing PA4 fixture
`trip_demo.sql` and its A/B/C IDs remain unchanged.
