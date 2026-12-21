"""CTMS-30/31: TC5 cases for S02 lookup, S03 check-in and C01 eligibility on PR #27 (adapter + main).

Usage: python -I pa5_cases_s02s03.py <base_url> <compose_project> <repo_dir> <out_dir> <vnp_tmn_code> <vnp_hash_secret>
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
log = open(f"{OUT}/s02s03-run-log.txt", "a", encoding="utf-8")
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
    email = f"qa3.{tag}.{RUN}@example.invalid"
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


say(f"== s02/s03 run {datetime.now(timezone.utc).isoformat()} base={BASE} run={RUN}")
X = make("PASSENGER", "x", phone="0912345678")
Y = make("PASSENGER", "y")
STAFF = make("STAFF", "staff")
STAFF2 = make("STAFF", "staff2")
ADMIN = make("ADMINISTRATOR", "admin")
ctx = {}


def s02_01():
    a = paid_booking(X, T501, S0, S2, [1, 2])
    ctx["A"] = a
    by_ref = STAFF.call("GET", f"/api/v1/staff/booking-lookup?bookingReference={a['bookingReference'].lower()}")
    by_ticket = STAFF.call("GET", f"/api/v1/staff/booking-lookup?ticketCode={a['tickets'][0].lower()}")
    item = (by_ref[1].get("items") or [{}])[0]
    text = json.dumps(by_ref[1], ensure_ascii=False) + json.dumps(by_ticket[1], ensure_ascii=False)
    leak = any(k in text for k in (X.email, "password", "vnp_", "secureHash", "\"email\""))
    record("TC5-S02-01", by_ref[0] == 200 and by_ticket[0] == 200 and len(by_ref[1]["items"]) == 1
           and by_ticket[1]["items"][0]["bookingId"] == a["bookingId"] and item["bookingStatus"] == "Confirmed"
           and item["paymentStatus"] == "Succeeded" and item["boardingStopId"] == S0 and item["alightingStopId"] == S2
           and sorted(t["ticketCode"] for t in item["tickets"]) == sorted(a["tickets"])
           and all(t["ticketStatus"] == "Valid" and t["seatCode"] and t["travellerName"] for t in item["tickets"]) and not leak,
           f"mã Booking chữ thường → {by_ref[0]}, mã vé chữ thường → {by_ticket[0]}, cùng Booking; Booking {item.get('bookingStatus')}, "
           f"Payment {item.get('paymentStatus')}, Segment {item.get('boardingStopName')} → {item.get('alightingStopName')}, "
           f"vé {[(t['ticketCode'][:11] + '…', t['seatCode'], t['ticketStatus']) for t in item.get('tickets', [])]}; "
           f"không có email/mật khẩu/dữ liệu VNPay = {not leak}. Vé phát qua P09 thật (IPN giả lập ký HMAC)")


def s02_02():
    b = paid_booking(X, T503, S0, S1, [76])
    formatted = "0912 345-678"
    s, body, _ = STAFF.call("GET", f"/api/v1/staff/booking-lookup?contactPhone={urllib.parse.quote(formatted)}")
    items = body.get("items", [])
    times = [i["plannedBoardingTime"] for i in items]
    ids = {i["bookingId"] for i in items}
    unchanged = all(ticket_row(c).startswith("Valid|") for c in ctx["A"]["tickets"] + b["tickets"])
    record("TC5-S02-02", s == 200 and len(items) == 2 and ids == {ctx["A"]["bookingId"], b["bookingId"]} and times == sorted(times)
           and unchanged,
           f"SĐT '{formatted}' → {s}, {len(items)} Booking riêng {[i['bookingReference'][:9] + '…' for i in items]}, "
           f"giờ lên tăng dần {times}; vé vẫn Valid (lookup không check-in) = {unchanged}. Giao diện S02 chưa có trên nhánh",
           partial=True)


def s02_03():
    cases = {
        "không khóa": "",
        "2 khóa": f"bookingReference={ctx['A']['bookingReference']}&ticketCode={ctx['A']['tickets'][0]}",
        "SĐT 5 số": "contactPhone=09123",
        "mã ký tự lạ": "ticketCode=" + urllib.parse.quote("TK-<script>"),
        "tham số lạ": "email=x@example.invalid",
    }
    out = {k: STAFF.call("GET", "/api/v1/staff/booking-lookup" + ("?" + q if q else "")) for k, q in cases.items()}
    missing = STAFF.call("GET", "/api/v1/staff/booking-lookup?bookingReference=BK-00000000000000000000000000000000")
    record("TC5-S02-03", all(v[0] == 400 and v[1].get("code") == "INVALID_REQUEST" and v[1].get("fieldErrors") for v in out.values())
           and missing[0] == 200 and missing[1].get("items") == [],
           f"{ {k: (v[0], v[1].get('code'), [f['field'] for f in v[1].get('fieldErrors', [])]) for k, v in out.items()} }; "
           f"mã không tồn tại → {missing[0]} items={missing[1].get('items')}")


def s02_04():
    q = f"/api/v1/staff/booking-lookup?bookingReference={ctx['A']['bookingReference']}"
    pax, adm, anon = X.call("GET", q), ADMIN.call("GET", q), Session().call("GET", q)
    expiring = make("STAFF", "staff-exp")
    before = expiring.call("GET", q)[0]
    age_session(expiring)
    after = expiring.call("GET", q)
    leaked = any(ctx["A"]["bookingReference"] in json.dumps(r[1]) for r in (pax, adm, anon, after))
    record("TC5-S02-04", (pax[0], adm[0], anon[0], after[0]) == (403, 403, 401, 401) and before == 200 and not leaked,
           f"Passenger {pax[0]}, Admin {adm[0]}, chưa đăng nhập {anon[0]}; Staff trước khi hết hạn {before}, sau khi phiên quá 15 phút "
           f"(lùi last_access_time trong DB thử) {after[0]}; không lộ bản ghi = {not leaked}. Phần UI xóa kết quả: chưa có giao diện S02",
           partial=True)


def s03_01():
    a = ctx["A"]
    t1, t2 = a["tickets"]
    e = elig(STAFF, T501, t1)
    c = checkin(STAFF, T501, t1, e[1].get("boardingStopId"))
    row1, row2 = ticket_row(t1), ticket_row(t2)
    record("TC5-S03-01", e[0] == 200 and e[1]["eligible"] and e[1]["boardingStopId"] == S0 and c[0] == 200
           and c[1]["ticketStatus"] == "CheckedIn" and row1 == f"CheckedIn|{STAFF.account}|true" and row2.startswith("Valid|")
           and audits(t1) == "1" and audits(t2) == "0",
           f"eligibility {e[0]} Stop lên {e[1].get('boardingStopName')}; check-in {c[0]}; vé 1 = {row1.replace(STAFF.account, '<staff>')}, "
           f"vé 2 = {row2}; audit vé 1/2 = {audits(t1)}/{audits(t2)}")


def s03_02():
    a = ctx["A"]
    checked = elig(STAFF, T501, a["tickets"][0])
    wrong = elig(STAFF, T503, a["tickets"][1])
    missing = elig(STAFF, T501, "TK-00000000000000000000000000000000")
    c = paid_booking(Y, T504, S0, S1, [95])
    pv = Y.call("POST", f"/api/v1/bookings/{c['bookingId']}/cancellation-preview")[1]
    Y.call("POST", f"/api/v1/bookings/{c['bookingId']}/cancel", {"confirmed": True, "expectedBookingStatus": "Confirmed",
           "expectedRefundAmountVnd": pv["refundAmountVnd"], "expectedCancellationChargeVnd": pv["cancellationChargeVnd"]})
    cancelled = elig(STAFF, T504, c["tickets"][0])
    d = paid_booking(Y, T502, S0, S1, [41])
    shift_trip(T502, datetime.now(timezone.utc) - timedelta(hours=10))
    dep = STAFF.call("PATCH", f"/api/v1/staff/trips/{T502}/status", {"reviewedStatus": "Scheduled", "nextStatus": "Departed"})[0]
    comp = STAFF.call("PATCH", f"/api/v1/staff/trips/{T502}/status", {"reviewedStatus": "Departed", "nextStatus": "Completed"})[0]
    completed = elig(STAFF, T502, d["tickets"][0])
    got = {"đã check-in": checked, "Trip khác": wrong, "không tồn tại": missing, "vé đã hủy": cancelled, "Trip Completed": completed}
    record("TC5-S03-02", (checked[0], checked[1].get("code")) == (409, "ALREADY_CHECKED_IN") and checked[1].get("checkedInAt")
           and (wrong[0], wrong[1].get("code")) == (422, "WRONG_TRIP") and (missing[0], missing[1].get("code")) == (404, "TICKET_NOT_FOUND")
           and (cancelled[0], cancelled[1].get("code")) == (409, "TICKET_NOT_VALID")
           and (completed[0], completed[1].get("code")) == (409, "TRIP_NOT_ACTIVE"),
           f"{ {k: (v[0], v[1].get('code')) for k, v in got.items()} }; ALREADY_CHECKED_IN kèm checkedInAt={checked[1].get('checkedInAt')}; "
           f"Trip Completed qua S04 (Departed {dep} → Completed {comp}, giờ chuyến lùi trong DB thử). **Chưa chạy:** Booking Pending có vé "
           f"(luồng thật chỉ phát vé khi Confirmed) và Trip Cancelled còn vé Valid (S04 hủy vé trước nên trả TICKET_NOT_VALID)", partial=True)


def s03_03():
    first = paid_booking(X, T503, S0, S1, [77])
    middle = paid_booking(X, T503, S1, S2, [78])
    shift_trip(T503, datetime.now(timezone.utc) - timedelta(minutes=5))
    dep = STAFF.call("PATCH", f"/api/v1/staff/trips/{T503}/status", {"reviewedStatus": "Scheduled", "nextStatus": "Departed"})
    a = checkin(STAFF, T503, first["tickets"][0], S0)
    b = checkin(STAFF, T503, middle["tickets"][0], S1)
    record("TC5-S03-03", dep[0] == 200 and (a[0], a[1].get("code")) == (409, "FIRST_STOP_AFTER_DEPARTURE") and b[0] == 200
           and ticket_row(first["tickets"][0]).startswith("Valid|") and ticket_row(middle["tickets"][0]).startswith("CheckedIn|"),
           f"Trip Departed qua S04 → {dep[0]} (giờ chuyến lùi trong DB thử); vé lên Stop đầu → {a[0]} {a[1].get('code')}; "
           f"vé lên Stop giữa → {b[0]}")


def s03_04():
    race = paid_booking(X, T504, S0, S1, [96])
    code = race["tickets"][0]
    outcomes = []
    barrier = threading.Barrier(2)

    def go(sess):
        barrier.wait()
        outcomes.append(checkin(sess, T504, code, S0))
    threads = [threading.Thread(target=go, args=(s,)) for s in (STAFF, STAFF2)]
    [t.start() for t in threads]
    [t.join() for t in threads]
    codes = sorted((o[0], o[1].get("code")) for o in outcomes)
    victim = paid_booking(Y, T504, S0, S1, [97])
    seen = elig(STAFF, T504, victim["tickets"][0])
    pv = Y.call("POST", f"/api/v1/bookings/{victim['bookingId']}/cancellation-preview")[1]
    cancel = Y.call("POST", f"/api/v1/bookings/{victim['bookingId']}/cancel", {"confirmed": True, "expectedBookingStatus": "Confirmed",
                    "expectedRefundAmountVnd": pv["refundAmountVnd"], "expectedCancellationChargeVnd": pv["cancellationChargeVnd"]})
    after_cancel = checkin(STAFF, T504, victim["tickets"][0], seen[1].get("boardingStopId"))
    other = paid_booking(Y, T504, S0, S1, [98])
    mismatch = checkin(STAFF, T504, other["tickets"][0], S1)
    record("TC5-S03-04", codes == [(200, None), (409, "ALREADY_CHECKED_IN")] and audits(code) == "1" and seen[0] == 200
           and cancel[0] == 200 and (after_cancel[0], after_cancel[1].get("code")) == (409, "TICKET_NOT_VALID")
           and audits(victim["tickets"][0]) == "0" and (mismatch[0], mismatch[1].get("code")) == (422, "BOARDING_STOP_MISMATCH")
           and ticket_row(other["tickets"][0]).startswith("Valid|"),
           f"2 Staff xác nhận cùng lúc → {codes}, audit = {audits(code)}; xem eligibility {seen[0]} rồi Passenger hủy (P10) {cancel[0]} → "
           f"lưu check-in {after_cancel[0]} {after_cancel[1].get('code')}, audit 0; reviewedBoardingStopId khác → {mismatch[0]} "
           f"{mismatch[1].get('code')}, vé vẫn Valid")


def s03_05():
    t = paid_booking(X, T504, S0, S1, [99])
    code = t["tickets"][0]
    no_csrf = checkin(STAFF, T504, code, S0, csrf=False)
    sess = make("STAFF", "staff-mid")
    seen = elig(sess, T504, code)
    age_session(sess)
    late = checkin(sess, T504, code, S0)
    # shared frontend httpClient: on 403 CSRF_INVALID fetch a fresh token once and retry the same request
    sess.csrf = sess.call("GET", "/api/session/csrf")[1].get("token")
    retried = checkin(sess, T504, code, S0)
    declined = paid_booking(X, T504, S0, S1, [100])
    view = elig(STAFF, T504, declined["tickets"][0])
    record("TC5-S03-05", no_csrf[0] == 403 and seen[0] == 200 and (late[0], late[1].get("code")) == (403, "CSRF_INVALID")
           and (retried[0], retried[1].get("code")) == (401, "UNAUTHENTICATED") and ticket_row(code).startswith("Valid|")
           and audits(code) == "0" and view[0] == 200 and ticket_row(declined["tickets"][0]).startswith("Valid|"),
           f"POST thiếu CSRF → {no_csrf[0]} {no_csrf[1].get('code')}; xem {seen[0]} rồi phiên quá 15 phút (lùi trong DB thử) → lưu "
           f"{late[0]} {late[1].get('code')} (token CSRF nằm trong phiên đã hết), client lấy token mới và gửi lại như httpClient → "
           f"{retried[0]} {retried[1].get('code')}; vé vẫn Valid, audit 0; Staff chỉ xem ({view[0]}) không xác nhận → vé vẫn Valid")


def c01_01():
    t = paid_booking(Y, T504, S0, S2, [101])
    code = t["tickets"][0]
    snap = (f"select md5(string_agg(x, ',')) from (select t::text x from ticket t where booking_id='{t['bookingId']}' "
            f"union all select b::text from booking b where booking_id='{t['bookingId']}' "
            f"union all select count(*)::text from ticket_check_in_audit) s")
    before = psql(snap)
    first, second = elig(STAFF, T504, code), elig(STAFF, T504, code)
    after = psql(snap)
    record("TC5-C01-01", first[0] == second[0] == 200 and first[1]["eligible"] and second[1]["eligible"]
           and first[1]["boardingStopId"] == second[1]["boardingStopId"] == S0 and before == after,
           f"eligibility 2 lần → {first[0]}/{second[0]}, eligible {first[1].get('eligible')}/{second[1].get('eligible')}, Stop lên "
           f"{first[1].get('boardingStopName')}; hash ticket/booking/audit trước = sau: {before == after}")


for case, fn in [("TC5-S02-01", s02_01), ("TC5-S02-02", s02_02), ("TC5-S02-03", s02_03), ("TC5-S02-04", s02_04),
                 ("TC5-S03-01", s03_01), ("TC5-S03-02", s03_02), ("TC5-S03-03", s03_03), ("TC5-S03-04", s03_04),
                 ("TC5-S03-05", s03_05), ("TC5-C01-01", c01_01)]:
    guarded(case, fn)
say(f"== summary: {sum(1 for r in results if r['status'].startswith('Pass'))}/{len(results)} Pass")
json.dump(results, open(f"{OUT}/s02s03-results.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
