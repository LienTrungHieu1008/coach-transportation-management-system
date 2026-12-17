"""CTMS-34: TC5 cases for S01 upcoming departures (#35) and P12 AI customer support (#47) on main f2850f9.

Usage: python -I pa5_cases_s01p12.py <base_url> <compose_project> <repo_dir> <out_dir> <vnp_tmn_code> <vnp_hash_secret>
Disposable stack only, started with VNPAY_ENABLED=true and a test-only TMN code/secret, without GEMINI_API_KEY. Tickets are
issued by the real P09 code after a signed, simulated IPN; one Ticket is set CheckedIn in this disposable DB because S03 is
not on main yet, and Trip times are moved in this DB. Every such step is labelled in the actual result.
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
log = open(f"{OUT}/s01p12-run-log.txt", "a", encoding="utf-8")
results = []
RUN = uuid.uuid4().hex[:6]
P5 = "21000000-0000-4000-8000-000000000"
S0, S1, S2, S3 = (P5 + x for x in ("101", "102", "103", "104"))
T501, T502, T503, T504 = (P5 + x for x in ("501", "502", "503", "504"))
SEAT = lambda n: f"21000000-0000-4000-8000-{1000 + n:012d}"
PASSWORD = "Qa-pa5-" + RUN + "!x"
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



def snapshot(booking_id):
    return psql(f"select b.status||'|'||coalesce(string_agg(t.status, ',' order by t.ticket_code), '') from booking b "
                f"left join ticket t using (booking_id) where b.booking_id='{booking_id}' group by b.status")


def cancel_p10(sess, booking):
    pv = sess.call("POST", f"/api/v1/bookings/{booking['bookingId']}/cancellation-preview")[1]
    s, res, _ = sess.call("POST", f"/api/v1/bookings/{booking['bookingId']}/cancel", {
        "confirmed": True, "expectedBookingStatus": "Confirmed", "expectedRefundAmountVnd": pv["refundAmountVnd"],
        "expectedCancellationChargeVnd": pv["cancellationChargeVnd"]})
    assert s == 200 and res["bookingStatus"] == "Cancelled", (s, res)


def ask(sess, message, booking_reference=None):
    body = {"message": message}
    if booking_reference:
        body["bookingReference"] = booking_reference
    s, b, _ = sess.call("POST", "/api/v1/ai/support", body)
    return s, b


def short(resp):
    s, b = resp
    return f"{s} {b.get('code') or b.get('status')}/{b.get('reason')}"


say(f"== s01/p12 run {datetime.now(timezone.utc).isoformat()} base={BASE} run={RUN}")
X = make("PASSENGER", "x")
Y = make("PASSENGER", "y")
STAFF = make("STAFF", "staff")
ANON = Session()
ctx = {}
now = datetime.now(timezone.utc)
today_vn = now.astimezone(VN).date()


# ---------------- S01 ----------------
def s01_01():
    # Tickets are issued while the Trip is still tomorrow, so P10 can cancel one Booking (>12 h before boarding).
    valid = paid_booking(X, T501, S0, S3, [1, 2])
    checked = paid_booking(X, T501, S0, S3, [3])
    cancelled = paid_booking(Y, T501, S0, S3, [4, 5])
    cancel_p10(Y, cancelled)
    psql(f"update ticket set status='CheckedIn', checked_in_at=now(), checked_in_by_staff_id='{STAFF.account}' "
         f"where ticket_code='{checked['tickets'][0]}'")
    ctx["x_booking"] = valid
    # Test data only: move T501 and T502 to later today (Vietnam time); T502 now leaves first.
    shift_trip(T501, now + timedelta(hours=2))
    shift_trip(T502, now + timedelta(hours=1))
    s, body, hdrs = STAFF.call("GET", "/api/v1/staff/upcoming-departures")
    items = body.get("items", [])
    ids = [i["tripId"] for i in items]
    times = [i["firstStopDepartureTime"] for i in items]
    mine = {i["tripId"]: i for i in items if i["tripId"] in (T501, T502)}
    a, b = mine.get(T501, {}), mine.get(T502, {})
    filters = body.get("filters", {})
    record("TC5-S01-01", s == 200 and filters.get("fromDate") == filters.get("toDate") == today_vn.isoformat()
           and times == sorted(times) and ids.index(T502) < ids.index(T501)
           and a.get("confirmedIssuedTicketCount") == 3 and a.get("checkedInTicketCount") == 1
           and a.get("ticketStatisticsAvailable") is True
           and b.get("confirmedIssuedTicketCount") == 0 and b.get("checkedInTicketCount") == 0
           and b.get("ticketStatisticsAvailable") is True and "no-store" in (hdrs.get("Cache-Control") or ""),
           f"không truyền ngày → 200, mặc định {filters.get('fromDate')}..{filters.get('toDate')} (hôm nay giờ VN = {today_vn}); "
           f"{len(items)} chuyến sắp theo giờ đi, T502 (giờ lùi trong DB thử, +1h) trước T501 (+2h); "
           f"T501: vé P09 thật 2 Valid + 1 CheckedIn (đặt trong DB thử vì S03 chưa có trên main) + 2 Cancelled qua P10 → "
           f"đã phát {a.get('confirmedIssuedTicketCount')}, đã check-in {a.get('checkedInTicketCount')}, "
           f"ticketStatisticsAvailable={a.get('ticketStatisticsAvailable')}; T502 không có vé → "
           f"{b.get('confirmedIssuedTicketCount')}/{b.get('checkedInTicketCount')}, ticketStatisticsAvailable="
           f"{b.get('ticketStatisticsAvailable')} (0 thật); Cache-Control {hdrs.get('Cache-Control')}. "
           f"Chưa chạy: trạng thái nguồn vé không đọc được (ticketStatisticsAvailable=false), giao diện và chuyển tripId sang S03 "
           f"(S03 chưa có trên main)", partial=True)


def s01_02():
    d = today_vn
    q = lambda f, t: STAFF.call("GET", f"/api/v1/staff/upcoming-departures?fromDate={f}&toDate={t}")
    seven = q(d, d + timedelta(days=6))
    eight = q(d, d + timedelta(days=7))
    reversed_ = q(d + timedelta(days=1), d)
    bad = q("2026-02-30", "2026-03-01")
    one_side = STAFF.call("GET", f"/api/v1/staff/upcoming-departures?fromDate={d}")
    unknown = STAFF.call("GET", f"/api/v1/staff/upcoming-departures?date={d}")
    record("TC5-S01-02", seven[0] == 200 and seven[1]["filters"]["toDate"] == (d + timedelta(days=6)).isoformat()
           and eight[0] == 422 and eight[1].get("code") == "INVALID_DATE_RANGE"
           and reversed_[0] == 422 and bad[0] == 400 and bad[1].get("code") == "INVALID_REQUEST"
           and one_side[0] == 400 and unknown[0] == 400,
           f"7 ngày ({d}..{d + timedelta(days=6)}) → {seven[0]}, {len(seven[1].get('items', []))} chuyến; "
           f"8 ngày → {eight[0]} {eight[1].get('code')}; fromDate sau toDate → {reversed_[0]} {reversed_[1].get('code')}; "
           f"ngày sai 2026-02-30 → {bad[0]} {bad[1].get('code')}; chỉ có fromDate → {one_side[0]} {one_side[1].get('code')}; "
           f"tham số lạ → {unknown[0]} {unknown[1].get('code')}")


def s01_03():
    pax = X.call("GET", "/api/v1/staff/upcoming-departures")
    anon = ANON.call("GET", "/api/v1/staff/upcoming-departures")
    leaked = any("items" in r[1] for r in (pax, anon))
    record("TC5-S01-03", pax[0] == 403 and anon[0] == 401 and not leaked,
           f"Passenger → {pax[0]} {pax[1].get('code')}; chưa đăng nhập → {anon[0]} {anon[1].get('code')}; "
           f"không có items trong response = {not leaked}")


# ---------------- P12 ----------------
def p12_02():
    x_ref = ctx["x_booking"]["bookingReference"]
    before = snapshot(ctx["x_booking"]["bookingId"])
    anon = ask(ANON, "Cho tôi xem đặt chỗ này", x_ref)
    other = ask(Y, "Cho tôi xem đặt chỗ này", x_ref)
    missing = ask(Y, "Cho tôi xem đặt chỗ này", "BK-" + uuid.uuid4().hex[:10].upper())
    staff = ask(STAFF, "Cho tôi xem đặt chỗ này", x_ref)
    action = ask(X, "Hủy vé này giúp tôi", x_ref)
    after = snapshot(ctx["x_booking"]["bookingId"])
    leaked = [r for r in (anon, other, missing, staff, action) if x_ref in json.dumps(r[1], ensure_ascii=False)
              or r[1].get("bookingFacts")]
    record("TC5-P12-02", anon[0] == 401 and anon[1].get("code") == "AI_LOGIN_REQUIRED"
           and other[0] == missing[0] == 404 and other[1].get("code") == missing[1].get("code") == "AI_BOOKING_INACCESSIBLE"
           and other[1].get("message") == missing[1].get("message")
           and staff[0] == 403 and action[0] == 200 and action[1].get("reason") == "ACTION_NOT_ALLOWED"
           and not leaked and before == after,
           f"ẩn danh hỏi Booking của X → {short(anon)}; Y hỏi Booking của X → {short(other)}, giống hệt mã không tồn tại → "
           f"{short(missing)}; Staff → {short(staff)}; X nhờ AI \"Hủy vé này giúp tôi\" → {short(action)}; "
           f"không response nào chứa mã/facts Booking ngoài chủ sở hữu = {not leaked}; Booking/vé trước = sau = {after}")


def p12_04():
    b = paid_booking(X, T503, S0, S3, [75])
    shift_trip(T503, now - timedelta(hours=6))  # test data only: the whole Trip is in the past
    dep = STAFF.call("PATCH", f"/api/v1/staff/trips/{T503}/status", {"reviewedStatus": "Scheduled", "nextStatus": "Departed"})
    done = STAFF.call("PATCH", f"/api/v1/staff/trips/{T503}/status", {"reviewedStatus": "Departed", "nextStatus": "Completed"})
    s, body = ask(X, "Chuyến đi của tôi thế nào?", b["bookingReference"])
    facts = body.get("bookingFacts") or {}
    text = json.dumps(facts, ensure_ascii=False)
    record("TC5-P12-04", dep[0] == 200 and done[0] == 200 and s == 200 and body.get("sourceType") == "BOOKING_QUERY_PORT"
           and b["bookingReference"] in text and X.email not in json.dumps(body, ensure_ascii=False),
           f"Booking P09 thật của X trên T503; T503 lùi giờ trong DB thử rồi Staff đổi Departed {dep[0]} → Completed {done[0]}; "
           f"X hỏi kèm mã Booking → {s} {body.get('status')}, nguồn {body.get('sourceType')}, facts: {text[:300]}; "
           f"stack không có GEMINI_API_KEY mà vẫn trả 200 → nhánh này không gọi Gemini, facts không rời backend",
           partial=False)


def p12_free_text():
    # P12-01/03 need the provider to classify free text; the QA stack has no GEMINI_API_KEY.
    s, body = ask(ANON, "Giữ ghế được bao lâu?")
    say(f"TC5-P12-01/03 (quan sát, không tính kết quả): câu tự do không kèm mã → {s} {body.get('code')} "
        f"reason={body.get('reason')} suggestedUseCase={body.get('suggestedUseCase')}; message: {body.get('message')}")


for name, fn in [("TC5-S01-01", s01_01), ("TC5-S01-02", s01_02), ("TC5-S01-03", s01_03),
                 ("TC5-P12-02", p12_02), ("TC5-P12-04", p12_04)]:
    guarded(name, fn)
p12_free_text()
json.dump(results, open(f"{OUT}/s01p12-results.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
met = sum(r["status"] != "Fail" for r in results)
say(f"== summary: {met}/{len(results)} đạt Expected trong phạm vi đã chạy; Fail = {len(results) - met}")
