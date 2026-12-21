"""CTMS-34 (bản chốt): phần còn mở của TC5-A03-02 và TC5-A03-03.

Usage: python -I pa5_cases_a03.py <base_url> <compose_project> <repo_dir> <out_dir> <vnp_tmn_code> <vnp_hash_secret>
Disposable stack only, started with VNPAY_ENABLED=true and a test-only TMN code/secret. Tickets are issued by the real
P09 code after a signed, simulated IPN. Helpers are copied from pa5-s02-s03-ui/pa5_cases_s02s03.py so this file runs alone.
A03 = /api/v1/admin/schedules, trip-generations, PUT /api/v1/admin/trips/{id}.
"""
import hashlib
import hmac
import json
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone

BASE, PROJECT, REPO, OUT, TMN, SECRET = sys.argv[1:7]
sys.stdout.reconfigure(encoding="utf-8")
VN = timezone(timedelta(hours=7))
log = open(f"{OUT}/a03-run-log.txt", "a", encoding="utf-8")
results = []
RUN = uuid.uuid4().hex[:6]
P5 = "21000000-0000-4000-8000-000000000"
S0, S1, S2, S3 = (P5 + x for x in ("101", "102", "103", "104"))
T501, T502, T503, T504 = (P5 + x for x in ("501", "502", "503", "504"))
SEAT = lambda n: f"21000000-0000-4000-8000-{1000 + n:012d}"
PASSWORD = "Qa-" + __import__("secrets").token_urlsafe(18) + "!9"  # random per run, never logged
TXN = [int(time.time()) % 100000 * 100 + 7]
PHONES = {}


def say(line):
    print(line)
    log.write(line + "\n")
    log.flush()


def psql(sql):
    done = subprocess.run(["docker", "compose", "-p", PROJECT, "exec", "-T", "db", "psql", "-X", "-v", "ON_ERROR_STOP=1",
                           "-At", "-U", "team11_local", "-d", "team11_coach", "-c", sql],
                          cwd=REPO, capture_output=True, text=True, encoding="utf-8")
    if done.returncode != 0:
        raise RuntimeError(done.stderr.strip())
    return done.stdout.strip()


def record(case, ok, actual, partial=False):
    status = ("Pass (một phần)" if partial else "Pass") if ok else "Fail"
    results.append({"case": case, "status": status, "actual": actual})
    say(f"{case}: {status.upper()} | {actual}")


def guarded(case, fn):
    try:
        fn()
    except Exception as failure:  # a crash in the runner is reported as Fail with the reason, never as Pass
        record(case, False, f"runner error: {type(failure).__name__}: {failure}")


class Session:
    def __init__(self):
        self.cookie, self.csrf, self.account = None, None, None
        self.csrf = self.call("GET", "/api/session/csrf")[1]["token"]

    def call(self, method, path, body=None, headers=None, csrf=True):
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(BASE + path, data=data, method=method)
        if data is not None:
            req.add_header("Content-Type", "application/json")
        if self.cookie:
            req.add_header("Cookie", self.cookie)
        if method != "GET" and self.csrf and csrf:
            req.add_header("X-CSRF-TOKEN", self.csrf)
        for k, v in (headers or {}).items():
            req.add_header(k, v)
        try:
            with urllib.request.urlopen(req, timeout=40) as res:
                status, hdrs, text = res.status, res.headers, res.read().decode()
        except urllib.error.HTTPError as err:
            status, hdrs, text = err.code, err.headers, err.read().decode()
        cookie = hdrs.get("Set-Cookie")
        if cookie and cookie.startswith("SESSION="):
            self.cookie = cookie.split(";", 1)[0]
        try:
            payload = json.loads(text) if text else {}
        except ValueError:
            payload = {"raw": text}
        return status, payload, hdrs

    def login(self, email):
        s, b, _ = self.call("POST", "/api/v1/auth/login", {"email": email, "password": PASSWORD})
        assert s == 200, (s, b)
        self.account = b.get("accountId")
        self.csrf = self.call("GET", "/api/session/csrf")[1]["token"]


def make(role, tag, phone=None):
    email = f"qa5.{tag}.{RUN}@example.invalid"
    phone = phone or "0903" + str(abs(hash(tag + RUN)) % 1000000).zfill(6)
    s, b, _ = Session().call("POST", "/api/v1/auth/register", {"fullName": f"QA {tag}", "email": email, "phone": phone,
                                                             "password": PASSWORD, "confirmPassword": PASSWORD})
    assert s == 201, (s, b)
    if role != "PASSENGER":
        psql(f"update identity_account set role='{role}' where lower(email)=lower('{email}')")
    sess = Session()
    sess.login(email)
    sess.email, sess.phone = email, phone
    return sess


def book(sess, trip, frm, to, seat_numbers):
    sel = {"tripId": trip, "fromStopId": frm, "toStopId": to,
           "seats": [{"physicalSeatId": SEAT(n), "travellerName": f"Hành khách {n}"} for n in seat_numbers]}
    s, preview, _ = sess.call("POST", "/api/v1/bookings/preview", sel)
    assert s == 200, ("preview", s, preview)
    s, conf, _ = sess.call("POST", "/api/v1/bookings", dict(sel, expectedTotalAmountVnd=preview["totalAmountVnd"]),
                           headers={"Idempotency-Key": str(uuid.uuid4())})
    assert s == 201, ("confirm", s, conf)
    return conf


def signed(reference, amount_vnd):
    TXN[0] += 1
    fields = {"vnp_TmnCode": TMN, "vnp_TxnRef": reference, "vnp_Amount": str(amount_vnd * 100),
              "vnp_ResponseCode": "00", "vnp_TransactionStatus": "00", "vnp_TransactionNo": str(TXN[0]),
              "vnp_PayDate": datetime.now(VN).strftime("%Y%m%d%H%M%S")}
    canonical = "&".join(f"{urllib.parse.quote_plus(k)}={urllib.parse.quote_plus(v)}" for k, v in sorted(fields.items()))
    fields["vnp_SecureHash"] = hmac.new(SECRET.encode(), canonical.encode(), hashlib.sha512).hexdigest()
    return fields


def paid_booking(sess, trip, frm, to, seats):
    """Hold + real P09 attempt + simulated signed IPN; returns the booking and its real ticket codes."""
    b = book(sess, trip, frm, to, seats)
    s, att, _ = sess.call("POST", f"/api/v1/bookings/{b['bookingId']}/payment-attempts", headers={"Idempotency-Key": str(uuid.uuid4())})
    assert s == 201, ("attempt", s, att)
    with urllib.request.urlopen(f"{BASE}/api/v1/payments/vnpay/ipn?{urllib.parse.urlencode(signed(att['reference'], att['amountVnd']))}") as res:
        assert json.loads(res.read())["RspCode"] == "00"
    st = sess.call("GET", f"/api/v1/bookings/{b['bookingId']}/payment-status")[1]
    assert st["bookingStatus"] == "Confirmed" and len(st["tickets"]) == len(seats), st
    b["tickets"] = [t["ticketCode"] for t in st["tickets"]]
    return b


def shift_trip(trip, first_departure_utc):
    psql(f"""with base as (select min(planned_departure_time) as t0 from trip_stop where trip_id='{trip}')
             update trip_stop ts set planned_arrival_time = ts.planned_arrival_time + ('{first_departure_utc.isoformat()}'::timestamptz - base.t0),
                 planned_departure_time = ts.planned_departure_time + ('{first_departure_utc.isoformat()}'::timestamptz - base.t0)
             from base where ts.trip_id='{trip}'""")


def age_session(sess, minutes=16):
    ms = minutes * 60 * 1000
    psql(f"update spring_session set last_access_time=last_access_time-{ms}, expiry_time=expiry_time-{ms} "
         f"where principal_name='{sess.account}'")


def elig(sess, trip, code):
    return sess.call("GET", f"/api/v1/staff/trips/{trip}/tickets/{code}/check-in-eligibility")


def checkin(sess, trip, code, stop, csrf=True):
    return sess.call("POST", f"/api/v1/staff/trips/{trip}/check-ins", {"ticketCode": code, "reviewedBoardingStopId": stop}, csrf=csrf)


def ticket_row(code):
    return psql(f"select status||'|'||coalesce(checked_in_by_staff_id::text,'-')||'|'||(checked_in_at is not null) from ticket where ticket_code='{code}'")


def audits(code):
    return psql(f"select count(*) from ticket_check_in_audit a join ticket t using (ticket_id) where t.ticket_code='{code}'")

say(f"== A03 run {datetime.now(timezone.utc).isoformat()} base={BASE} run={RUN}")
X = make("PASSENGER", "x")
Y = make("PASSENGER", "y")
ADMIN = make("ADMINISTRATOR", "admin")
R5 = P5 + "001"
STOPS = [{"stopId": S0, "arrivalOffsetMinutes": None, "departureOffsetMinutes": 0},
         {"stopId": S1, "arrivalOffsetMinutes": 100, "departureOffsetMinutes": 110},
         {"stopId": S2, "arrivalOffsetMinutes": 190, "departureOffsetMinutes": 200},
         {"stopId": S3, "arrivalOffsetMinutes": 360, "departureOffsetMinutes": None}]
FARES = [{"fromStopId": S0, "toStopId": S1, "amountVnd": 60000}, {"fromStopId": S1, "toStopId": S2, "amountVnd": 40000},
         {"fromStopId": S2, "toStopId": S3, "amountVnd": 90000}]
DAYS = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"]
START = datetime.now(VN).date() + timedelta(days=9)


def vehicle(tag, tpl="SEATED_29"):
    s, b, _ = ADMIN.call("POST", "/api/v1/admin/vehicles", {"vehicleCode": f"QA3{tag}-{RUN}",
                         "licensePlate": f"78{tag[0]}-{int(RUN, 16) % 900 + 100}.{len(tag)}{ord(tag[-1]) % 10}", "templateCode": tpl})
    assert s == 201, (s, b)
    return b["vehicleId"]


def schedule(first, start=START, days=10):
    s, b, _ = ADMIN.call("POST", "/api/v1/admin/schedules", {"routeId": R5, "startDate": str(start), "endDate": str(start + timedelta(days=days)),
                         "operatingDays": DAYS, "firstDepartureTime": first})
    assert s == 201, (s, b)
    return b["scheduleId"]


def generate(sid, veh, start=START, days=2):
    return ADMIN.call("POST", "/api/v1/admin/trip-generations", {"scheduleId": sid, "vehicleId": veh, "startDate": str(start),
                      "endDate": str(start + timedelta(days=days - 1)), "stops": STOPS, "fares": FARES})


def trip_count():
    return psql("select count(*) from trip")


def first_seat(trip):
    return json.loads(urllib.request.urlopen(f"{BASE}/api/v1/trips/{trip}/seat-availability?fromStopId={S0}&toStopId={S1}").read())["layout"]["seats"][0]["physicalSeatId"]


def paid_on_new_vehicle(sess, trip):
    """Như paid_booking nhưng ghế lấy từ sơ đồ của xe mới tạo (ID ghế fixture PA5 không thuộc xe này)."""
    global SEAT
    real, sid = SEAT, first_seat(trip)
    SEAT = lambda _n: sid
    try:
        return paid_booking(sess, trip, S0, S1, [1])
    finally:
        SEAT = real


def a03_02():
    veh = vehicle("A")
    first = generate(schedule("07:15"), veh)
    assert first[0] == 201, first
    n0 = trip_count()
    # Schedule khác, cùng xe, giờ chồng lên Trip đã sinh (07:15–13:15 vs 09:00–15:00)
    overlap = generate(schedule("09:00"), veh)
    # Cùng xe, ngày đầu không chồng nhưng ngày thứ 2 chồng → phải từ chối toàn bộ, không tạo Trip ngày đầu
    partial_sched = schedule("10:00", start=START - timedelta(days=1))
    partial = ADMIN.call("POST", "/api/v1/admin/trip-generations", {"scheduleId": partial_sched, "vehicleId": veh,
                         "startDate": str(START - timedelta(days=1)), "endDate": str(START), "stops": STOPS, "fares": FARES})
    n1 = trip_count()
    # Đối chứng: Schedule thứ 3 cùng xe nhưng sau khi Trip trước kết thúc (14:00 > 13:15) → được tạo
    ok = generate(schedule("14:00"), veh)
    record("TC5-A03-02", overlap[0] == 409 and overlap[1].get("code") == "VEHICLE_TIME_CONFLICT"
           and partial[0] == 409 and partial[1].get("code") == "VEHICLE_TIME_CONFLICT" and n0 == n1 and ok[0] == 201,
           f"xe đã có Trip 07:15–13:15 hai ngày; Schedule khác cùng xe 09:00 → {overlap[0]} {overlap[1].get('code')}; "
           f"khoảng 2 ngày mà chỉ ngày sau chồng giờ → {partial[0]} {partial[1].get('code')}; số Trip {n0}→{n1} (không tạo một phần); "
           f"đối chứng cùng xe 14:00 (sau giờ kết thúc 13:15) → {ok[0]}")


def a03_03():
    veh, veh2 = vehicle("B"), vehicle("C")
    gen = generate(schedule("06:45"), veh, days=3)
    assert gen[0] == 201, gen
    confirmed, free, race = (t["tripId"] for t in gen[1][:3])
    paid = paid_on_new_vehicle(X, confirmed)  # Booking Confirmed, vé Valid
    hold_after = psql(f"select count(*) from seat_allocation where booking_id='{paid['bookingId']}'")
    body = lambda **kw: dict({"routeId": R5, "vehicleId": veh, "firstDepartureTime": "06:45", "stops": STOPS, "fares": FARES}, **kw)
    before = ADMIN.call("GET", f"/api/v1/admin/trips/{confirmed}")[1]
    tries = {
        "đổi xe": ADMIN.call("PUT", f"/api/v1/admin/trips/{confirmed}", body(vehicleId=veh2)),
        "đổi giá": ADMIN.call("PUT", f"/api/v1/admin/trips/{confirmed}", body(fares=[dict(FARES[0], amountVnd=65000)] + FARES[1:])),
        "đổi giờ": ADMIN.call("PUT", f"/api/v1/admin/trips/{confirmed}", body(firstDepartureTime="07:30")),
        "đổi Route": ADMIN.call("PUT", f"/api/v1/admin/trips/{confirmed}", body(routeId="44444444-4444-4444-8444-444444444444")),
    }
    after = ADMIN.call("GET", f"/api/v1/admin/trips/{confirmed}")[1]
    status_after = X.call("GET", f"/api/v1/bookings/{paid['bookingId']}/payment-status")[1]
    free_veh = ADMIN.call("PUT", f"/api/v1/admin/trips/{free}", body(vehicleId=veh2))
    free_price = ADMIN.call("PUT", f"/api/v1/admin/trips/{free}", body(vehicleId=veh2, fares=[dict(FARES[0], amountVnd=65000)] + FARES[1:]))
    price_now = ADMIN.call("GET", f"/api/v1/trips/{free}?fromStopId={S0}&toStopId={S1}")[1].get("selectedSegment", {}).get("fareAmountVnd")
    # Tranh chấp: Passenger giữ ghế và Admin đổi giá cùng lúc trên Trip chưa có Booking; không được có cả hai thành công
    sel = {"tripId": race, "fromStopId": S0, "toStopId": S1, "seats": [{"physicalSeatId": None, "travellerName": "Hành khách đua"}]}
    sel["seats"][0]["physicalSeatId"] = first_seat(race)
    pv = Y.call("POST", "/api/v1/bookings/preview", sel)[1]
    out = {}
    go = threading.Barrier(2)

    def hold():
        go.wait()
        out["hold"] = Y.call("POST", "/api/v1/bookings", dict(sel, expectedTotalAmountVnd=pv["totalAmountVnd"]),
                             headers={"Idempotency-Key": str(uuid.uuid4())})

    def edit():
        go.wait()
        out["edit"] = ADMIN.call("PUT", f"/api/v1/admin/trips/{race}", body(fares=[dict(FARES[0], amountVnd=61000)] + FARES[1:]))

    threads = [threading.Thread(target=hold), threading.Thread(target=edit)]
    [t.start() for t in threads]
    [t.join() for t in threads]
    h, e = out["hold"][0], out["edit"][0]
    held_price = psql(f"select coalesce(sum(bs.fare_amount_vnd),0) from booking b join booking_seat bs on bs.booking_id=b.booking_id "
                      f"where b.trip_id='{race}'") if h == 201 else "-"
    race_fare = psql(f"select fare_amount_vnd from leg_fare where trip_id='{race}' and from_stop_id='{S0}'")
    consistent = not (h == 201 and e == 200) and (h == 201 or e == 200)
    record("TC5-A03-03", all(v[0] == 409 for v in tries.values()) and before.get("stops") == after.get("stops")
           and status_after.get("bookingStatus") == "Confirmed" and hold_after != "0"
           and free_veh[0] == 200 and free_price[0] == 200 and price_now == 65000 and consistent,
           f"Trip có Booking Confirmed (vé thật P09): "
           f"{ {k: (v[0], v[1].get('code')) for k, v in tries.items()} }; Trip giữ nguyên = {before.get('stops') == after.get('stops')}, "
           f"Booking vẫn {status_after.get('bookingStatus')}; Trip không có Booking: đổi xe → {free_veh[0]}, đổi giá → {free_price[0]} "
           f"(giá Stop0→1 mới {price_now}); song song giữ ghế + đổi giá trên cùng Trip → giữ ghế {h} "
           f"{out['hold'][1].get('code', '')}, đổi giá {e} {out['edit'][1].get('code', '')}; giá leg hiện tại {race_fare}, tổng giá của Booking giữ được {held_price}; "
           f"đúng một bên thành công = {consistent}")


for case, fn in [("TC5-A03-02", a03_02), ("TC5-A03-03", a03_03)]:
    guarded(case, fn)
say(f"== summary: {sum(1 for r in results if r['status'].startswith('Pass'))}/{len(results)} Pass")
json.dump(results, open(f"{OUT}/a03-results.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
