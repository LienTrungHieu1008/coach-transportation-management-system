"""CTMS-31 (C01 độc lập): 3 ca kiểm tra điều kiện check-in (C01) trên bản chốt PA5.

Usage: python -I pa5_cases_c01.py <base_url> <compose_project> <repo_dir> <out_dir> <vnp_tmn_code> <vnp_hash_secret>
Disposable stack only, started with VNPAY_ENABLED=true and a test-only TMN code/secret. Tickets are issued by the real
P09 code after a signed, simulated IPN. Helpers are copied from pa5-s02-s03-ui/pa5_cases_s02s03.py so this file runs alone.
C01 = GET /api/v1/staff/trips/{tripId}/tickets/{ticketCode}/check-in-eligibility (chỉ đọc).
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
log = open(f"{OUT}/c01-run-log.txt", "a", encoding="utf-8")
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


say(f"== C01 run {datetime.now(timezone.utc).isoformat()} base={BASE} run={RUN}")
X = make("PASSENGER", "x")
Y = make("PASSENGER", "y")
STAFF = make("STAFF", "staff")
ADMIN = make("ADMINISTRATOR", "admin")


def snapshot(booking_ids):
    ids = ",".join(f"'{b}'" for b in booking_ids)
    return psql(f"select md5(string_agg(x, ',' order by x)) from (select t::text x from ticket t where booking_id in ({ids}) "
                f"union all select b::text from booking b where booking_id in ({ids}) "
                f"union all select count(*)::text from ticket_check_in_audit) s")


def c01_01():
    t = paid_booking(Y, T504, S0, S2, [101])
    code = t["tickets"][0]
    before = snapshot([t["bookingId"]])
    first, second = elig(STAFF, T504, code), elig(STAFF, T504, code)
    after = snapshot([t["bookingId"]])
    record("TC5-C01-01", first[0] == second[0] == 200 and first[1]["eligible"] and second[1]["eligible"]
           and first[1]["boardingStopId"] == second[1]["boardingStopId"] == S0 and before == after,
           f"vé hợp lệ, gọi C01 2 lần → {first[0]}/{second[0]}, eligible {first[1].get('eligible')}/{second[1].get('eligible')}, "
           f"Stop lên {first[1].get('boardingStopName')}; hash vé/Booking/audit trước = sau: {before == after}")


def c01_02():
    a = paid_booking(X, T501, S0, S1, [21, 22])
    done = a["tickets"][0]
    e = elig(STAFF, T501, done)
    c = checkin(STAFF, T501, done, e[1].get("boardingStopId"))
    b = paid_booking(X, T501, S0, S1, [23])
    pv = X.call("POST", f"/api/v1/bookings/{b['bookingId']}/cancellation-preview")[1]
    X.call("POST", f"/api/v1/bookings/{b['bookingId']}/cancel", {"confirmed": True, "expectedBookingStatus": "Confirmed",
           "expectedRefundAmountVnd": pv["refundAmountVnd"], "expectedCancellationChargeVnd": pv["cancellationChargeVnd"]})
    before = snapshot([a["bookingId"], b["bookingId"]])
    got = {}
    for label, trip, code in [("vé đã check-in", T501, done), ("vé đã hủy", T501, b["tickets"][0]),
                              ("vé Trip khác", T503, a["tickets"][1])]:
        r1, r2 = elig(STAFF, trip, code), elig(STAFF, trip, code)
        got[label] = (r1[0], r1[1].get("code"), r2[0] == r1[0] and r2[1].get("code") == r1[1].get("code"))
    after = snapshot([a["bookingId"], b["bookingId"]])
    record("TC5-C01-02", c[0] == 200 and got["vé đã check-in"][:2] == (409, "ALREADY_CHECKED_IN")
           and got["vé đã hủy"][:2] == (409, "TICKET_NOT_VALID") and got["vé Trip khác"][:2] == (422, "WRONG_TRIP")
           and all(v[2] for v in got.values()) and before == after,
           f"(HTTP, mã lỗi, gọi lần 2 giống lần 1) = {got}; hash vé/Booking/audit trước = sau: {before == after} "
           f"(C01 không ghi audit, không đổi trạng thái vé)")


def c01_03():
    t = paid_booking(Y, T502, S0, S1, [44])
    code = t["tickets"][0]
    path = f"/api/v1/staff/trips/{T502}/tickets/{code}/check-in-eligibility"
    before = snapshot([t["bookingId"]])
    pax, adm, anon = Y.call("GET", path), ADMIN.call("GET", path), Session().call("GET", path)
    staff = STAFF.call("GET", path)
    after = snapshot([t["bookingId"]])
    leaked = any(("boardingStopId" in r[1] or "Hành khách" in json.dumps(r[1], ensure_ascii=False)) for r in (pax, adm, anon))
    record("TC5-C01-03", (pax[0], pax[1].get("code"), adm[0], adm[1].get("code"), anon[0]) == (403, "ACCESS_DENIED", 403, "ACCESS_DENIED", 401)
           and staff[0] == 200 and not leaked and before == after,
           f"Passenger (chủ vé) {pax[0]} {pax[1].get('code')}, Admin {adm[0]} {adm[1].get('code')}, chưa đăng nhập {anon[0]} "
           f"{anon[1].get('code')}; không lộ Stop lên/tên hành khách = {not leaked}; Staff cùng vé → {staff[0]}; "
           f"hash vé/Booking/audit trước = sau: {before == after}")


for case, fn in [("TC5-C01-01", c01_01), ("TC5-C01-02", c01_02), ("TC5-C01-03", c01_03)]:
    guarded(case, fn)
say(f"== summary: {sum(1 for r in results if r['status'].startswith('Pass'))}/{len(results)} Pass")
json.dump(results, open(f"{OUT}/c01-results.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
