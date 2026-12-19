"""CTMS-34: TC5 cases for A04 (Admin Booking overview, read-only) on main.

Usage: python -I pa5_cases_a04.py <base_url> <compose_project> <repo_dir> <out_dir> <vnp_tmn_code> <vnp_hash_secret>
Disposable stack only, started with VNPAY_ENABLED=true and a test-only TMN code/secret. Tickets are issued by the real
P09 code after a signed, simulated IPN. Some preconditions (Trip times moved so a Trip can depart, Staff session aged
past 15 minutes) are set directly in this disposable DB and are labelled in the actual result.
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
log = open(f"{OUT}/a04-run-log.txt", "a", encoding="utf-8")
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
    email = f"qa4.{tag}.{RUN}@example.invalid"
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



def free_seats(trip, lo, hi, count):
    used = set(psql(f"select bs.physical_seat_id from booking_seat bs join booking b using (booking_id) "
                    f"where b.trip_id='{trip}' and b.status in ('Pending','Confirmed')").split())
    picks = [n for n in range(lo, hi + 1) if SEAT(n) not in used][:count]
    assert len(picks) == count, ("not enough free seats", trip, picks)
    return picks


DB_OVERVIEW = """select json_build_object(
  'bookingCount', (select count(*) from booking),
  'valid', (select count(*) from ticket where status='Valid'),
  'checkedIn', (select count(*) from ticket where status='CheckedIn'),
  'cancelled', (select count(*) from ticket where status='Cancelled'),
  'paid', (select coalesce(sum(amount_vnd),0) from payment_transaction),
  'recon', (select count(distinct source_transaction_id) from reconciliation_case where status='ReviewRequired'),
  'confirmedTickets', (select count(*) from ticket t join booking b using (booking_id) where b.status='Confirmed'))"""
SNAP = ("select md5(string_agg(x, ',' order by x)) from (select b::text x from booking b union all select t::text from ticket t "
        "union all select a::text from payment_attempt a union all select r::text from refund_request r "
        "union all select bs::text from booking_seat bs) s")


say(f"== a04 run {datetime.now(timezone.utc).isoformat()} base={BASE} run={RUN}")
P = make("PASSENGER", "p")
STAFF = make("STAFF", "staff")
ADMIN = make("ADMINISTRATOR", "admin")
ctx = {}


def setup():
    seats = free_seats(T504, 91, 124, 3)
    two = paid_booking(P, T504, S1, S3, seats[:2])
    s, done, _ = checkin(STAFF, T504, two["tickets"][0], S1)
    assert s == 200, ("check-in", s, done)
    one = paid_booking(P, T504, S1, S3, seats[2:])
    s, prev, _ = P.call("POST", f"/api/v1/bookings/{one['bookingId']}/cancellation-preview")
    assert s == 200, ("preview", s, prev)
    s, can, _ = P.call("POST", f"/api/v1/bookings/{one['bookingId']}/cancel",
                       {"confirmed": True, "expectedBookingStatus": "Confirmed", "expectedRefundAmountVnd": prev["refundAmountVnd"],
                        "expectedCancellationChargeVnd": prev["cancellationChargeVnd"]})
    assert s == 200 and can["bookingStatus"] == "Cancelled", ("cancel", s, can)
    ctx.update(two=two, one=one)
    say(f"setup: booking 2 vé {two['bookingReference']} (1 CheckedIn, 1 Valid), booking 1 vé {one['bookingReference']} đã hủy qua P10")


def a04_01():
    s, ov, h = ADMIN.call("GET", "/api/v1/admin/bookings/overview")
    db = json.loads(psql(DB_OVERVIEW))
    tc = ov.get("ticketCounts", {})
    match = (s == 200 and ov["bookingCount"] == db["bookingCount"] and tc.get("valid") == db["valid"]
             and tc.get("checkedIn") == db["checkedIn"] and tc.get("cancelled") == db["cancelled"]
             and int(ov["verifiedPaymentAmountVnd"]) == int(db["paid"])
             and ov["transactionsRequiringReconciliation"] == db["recon"])
    issued = tc.get("valid", -1) + tc.get("checkedIn", -1) == db["confirmedTickets"]
    two, one = ctx["two"], ctx["one"]
    s1, lst, _ = ADMIN.call("GET", "/api/v1/admin/bookings?reference=" + urllib.parse.quote(two["bookingReference"].lower()))
    by_ref = s1 == 200 and [i["reference"] for i in lst["items"]] == [two["bookingReference"]]
    s2, lst2, _ = ADMIN.call("GET", f"/api/v1/admin/bookings?tripId={T504}&bookingStatus=Cancelled")
    cancelled_ok = s2 == 200 and one["bookingId"] in [i["bookingId"] for i in lst2["items"]] and all(
        i["status"] == "Cancelled" and i["tripId"] == T504 for i in lst2["items"])
    s3, lst3, _ = ADMIN.call("GET", f"/api/v1/admin/bookings?tripId={T504}&paymentStatus=Succeeded")
    paid_ok = s3 == 200 and two["bookingId"] in [i["bookingId"] for i in lst3["items"]]
    s4, det, _ = ADMIN.call("GET", f"/api/v1/admin/bookings/{two['bookingId']}")
    statuses = sorted(x["ticketStatus"] for x in det.get("seats", []))
    det_ok = s4 == 200 and statuses == ["CheckedIn", "Valid"] and any(p.get("status") == "Succeeded" for p in det.get("payments", []))
    s5, det2, _ = ADMIN.call("GET", f"/api/v1/admin/bookings/{one['bookingId']}")
    refund_ok = s5 == 200 and det2.get("refunds") is not None and [x["ticketStatus"] for x in det2.get("seats", [])] == ["Cancelled"]
    s6, bad, _ = ADMIN.call("GET", "/api/v1/admin/bookings?bookingStatus=Paid")
    s7, nf, _ = ADMIN.call("GET", f"/api/v1/admin/bookings/{uuid.uuid4()}")
    nostore = "no-store" in (h.get("Cache-Control") or "")
    record("TC5-A04-01", match and issued and by_ref and cancelled_ok and paid_ok and det_ok and refund_ok
           and s6 == 400 and s7 == 404 and nostore,
           f"overview {s}: bookingCount {ov.get('bookingCount')}={db['bookingCount']} DB; vé Valid/CheckedIn/Cancelled "
           f"{tc.get('valid')}/{tc.get('checkedIn')}/{tc.get('cancelled')} = DB {db['valid']}/{db['checkedIn']}/{db['cancelled']}; "
           f"tiền đã xác minh {ov.get('verifiedPaymentAmountVnd')} = DB {db['paid']}; cần đối soát {ov.get('transactionsRequiringReconciliation')} = DB {db['recon']}; "
           f"Valid+CheckedIn = {tc.get('valid', 0) + tc.get('checkedIn', 0)} = số vé của Booking Confirmed {db['confirmedTickets']}: {issued}; "
           f"lọc mã chữ thường → 1 Booking đúng: {by_ref}; lọc Trip+Cancelled: {cancelled_ok}; lọc Trip+Succeeded: {paid_ok}; "
           f"chi tiết Booking 2 vé: vé {statuses}, Payment Succeeded: {det_ok}; Booking đã hủy: vé Cancelled, refunds {len(det2.get('refunds') or [])} dòng: {refund_ok}; "
           f"bookingStatus=Paid → {s6} {bad.get('code')}; id lạ → {s7} {nf.get('code')}; Cache-Control no-store: {nostore}. "
           "Phần UI chạy tay trong trình duyệt (xem log UI).")


def a04_02():
    bid = ctx["two"]["bookingId"]
    before = psql(SNAP)
    tries = [("PUT", f"/api/v1/admin/bookings/{bid}", {"status": "Cancelled"}),
             ("PATCH", f"/api/v1/admin/bookings/{bid}", {"seats": []}),
             ("DELETE", f"/api/v1/admin/bookings/{bid}", None),
             ("POST", f"/api/v1/admin/bookings/{bid}/cancel", {}),
             ("POST", f"/api/v1/admin/bookings/{bid}/seats", {"physicalSeatId": SEAT(124)}),
             ("POST", f"/api/v1/admin/bookings/{bid}/payments/approve", {}),
             ("POST", f"/api/v1/admin/bookings/{bid}/refunds", {"amountVnd": 1000}),
             ("POST", "/api/v1/admin/bookings", {"tripId": T504})]
    got = []
    for method, path, body in tries:
        s, b, _ = ADMIN.call(method, path, body)
        got.append((method, path.replace(bid, "{id}"), s, b.get("code")))
    after = psql(SNAP)
    ok = all(not (200 <= s < 300) for _, _, s, _ in got) and before == after
    record("TC5-A04-02", ok, "; ".join(f"{m} {p} → {s} {c or ''}".strip() for m, p, s, c in got)
           + f"; hash booking/ticket/payment_attempt/refund/booking_seat trước = sau: {before == after}")


def a04_03():
    paths = ["/api/v1/admin/bookings/overview", "/api/v1/admin/bookings", f"/api/v1/admin/bookings/{ctx['two']['bookingId']}"]
    rows, leak = [], False
    anon = Session()
    for who, sess in (("Staff", STAFF), ("Passenger", P), ("Chưa đăng nhập", anon)):
        for path in paths:
            s, b, _ = sess.call("GET", path)
            text = json.dumps(b, ensure_ascii=False)
            leak |= ctx["two"]["bookingReference"] in text or "bookingCount" in text or "items" in b
            rows.append((who, path.rsplit("/", 1)[-1] or path, s, b.get("code")))
    expected = all(s == (401 if who == "Chưa đăng nhập" else 403) for who, _, s, _ in rows)
    record("TC5-A04-03", expected and not leak,
           "; ".join(f"{w} GET …/{p} → {s} {c}" for w, p, s, c in rows) + f"; body không có dữ liệu Booking/số liệu: {not leak}")


setup()
for case, fn in [("TC5-A04-01", a04_01), ("TC5-A04-02", a04_02), ("TC5-A04-03", a04_03)]:
    guarded(case, fn)
say(f"== summary: {sum(1 for r in results if r['status'].startswith('Pass'))}/{len(results)} Pass")
json.dump(results, open(f"{OUT}/a04-results.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
