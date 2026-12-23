"""CTMS-34 close-out run on the submission build: the runtime parts that were left to automated tests.

Usage: python -I pa5_cases_closeout.py <base_url> <compose_project> <repo_dir> <out_dir> <vnp_tmn> <vnp_secret> <stub_payload_file> [case,...]

Disposable stack only (team11-qa-close), started with a QA-only VNPay TMN/secret and with
GEMINI_BASE_URL pointing at gemini_stub.py (slow fake provider, fake key). Cases:
  TC5-P04-04  booking cutoff at second precision: search 1 s before cutoff and at cutoff
  TC5-P10-02  12-hour cancellation boundary at second precision; Booking with a Checked In Ticket
  TC5-S03-02  Booking Pending that has a Ticket; Trip Cancelled that still has a Valid Ticket
  TC5-P11-03  provider slower than 10 s -> fallback; what is sent to the provider
Times of the Trip, the Booking status and the Trip status are set directly in this disposable DB to reach states
the normal flow cannot reach on demand; every such step is written in the actual result.
"""
import hashlib
import hmac
import json
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone

BASE, PROJECT, REPO, OUT, TMN, SECRET, STUB = sys.argv[1:8]
sys.stdout.reconfigure(encoding="utf-8")
VN = timezone(timedelta(hours=7))
log = open(f"{OUT}/closeout-run-log.txt", "a", encoding="utf-8")
results = []
RUN = uuid.uuid4().hex[:6]
P5 = "21000000-0000-4000-8000-000000000"
S0, S1, S2, S3 = (P5 + x for x in ("101", "102", "103", "104"))
T501, T502, T503, T504 = (P5 + x for x in ("501", "502", "503", "504"))
SEAT = lambda n: f"21000000-0000-4000-8000-{1000 + n:012d}"
PASSWORD = "Qa-close-" + RUN + "!x"
TXN = [int(time.time()) % 100000 * 100 + 7]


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


def record(case, ok, actual):
    status = "Pass" if ok else "Fail"
    results.append({"case": case, "status": status, "actual": actual})
    say(f"{case}: {status.upper()} | {actual}")


def guarded(case, fn):
    try:
        fn()
    except Exception as failure:  # a runner crash is reported as Fail with the reason, never as Pass
        record(case, False, f"runner error: {type(failure).__name__}: {failure}")


class Session:
    def __init__(self):
        self.cookie, self.csrf = None, None
        self.csrf = self.call("GET", "/api/session/csrf")[1]["token"]

    def call(self, method, path, body=None, headers=None):
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(BASE + path, data=data, method=method)
        if data is not None:
            req.add_header("Content-Type", "application/json")
        if self.cookie:
            req.add_header("Cookie", self.cookie)
        if method != "GET" and self.csrf:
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
        self.csrf = self.call("GET", "/api/session/csrf")[1]["token"]


def make(role, tag):
    email = f"qa5.{tag}.{RUN}@example.invalid"
    phone = "0904" + str(abs(hash(tag + RUN)) % 1000000).zfill(6)
    name = f"QA Closeout {tag.capitalize()} {RUN}"
    s, b, _ = Session().call("POST", "/api/v1/auth/register", {"fullName": name, "email": email, "phone": phone,
                                                             "password": PASSWORD, "confirmPassword": PASSWORD})
    assert s == 201, (s, b)
    if role != "PASSENGER":
        psql(f"update identity_account set role='{role}' where lower(email)=lower('{email}')")
    sess = Session()
    sess.login(email)
    sess.email, sess.phone, sess.name = email, phone, name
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
    """Hold + real P09 attempt + simulated signed IPN (QA secret); returns the booking and its ticket codes."""
    b = book(sess, trip, frm, to, seats)
    s, att, _ = sess.call("POST", f"/api/v1/bookings/{b['bookingId']}/payment-attempts",
                          headers={"Idempotency-Key": str(uuid.uuid4())})
    assert s == 201, ("attempt", s, att)
    with urllib.request.urlopen(f"{BASE}/api/v1/payments/vnpay/ipn?{urllib.parse.urlencode(signed(att['reference'], att['amountVnd']))}") as res:
        assert json.loads(res.read())["RspCode"] == "00"
    st = sess.call("GET", f"/api/v1/bookings/{b['bookingId']}/payment-status")[1]
    assert st["bookingStatus"] == "Confirmed" and len(st["tickets"]) == len(seats), st
    b["tickets"] = [t["ticketCode"] for t in st["tickets"]]
    return b


def shift_trip(trip, first_departure_utc):
    """Move all planned times of a Trip so its first-Stop departure is at the given instant (disposable DB only)."""
    psql(f"""with base as (select min(planned_departure_time) as t0 from trip_stop where trip_id='{trip}')
             update trip_stop ts set planned_arrival_time = ts.planned_arrival_time + ('{first_departure_utc.isoformat()}'::timestamptz - base.t0),
                 planned_departure_time = ts.planned_departure_time + ('{first_departure_utc.isoformat()}'::timestamptz - base.t0)
             from base where ts.trip_id='{trip}'""")


def wait_until(instant):
    delay = (instant - datetime.now(timezone.utc)).total_seconds()
    if delay > 0:
        time.sleep(delay)


def ms(delta):
    return f"{delta.total_seconds() * 1000:+.0f} ms"


say(f"== closeout run {datetime.now(timezone.utc).isoformat()} base={BASE} run={RUN}")
X = make("PASSENGER", "x")
Y = make("PASSENGER", "y")
STAFF = make("STAFF", "staff")


# ---------------- P04-04: cutoff at second precision ----------------
def p04_04():
    shift_trip(T501, datetime.now(timezone.utc) + timedelta(minutes=30, seconds=8))
    depart = datetime.fromisoformat(psql(f"select to_char(min(planned_departure_time) at time zone 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.US') "
                                         f"from trip_stop where trip_id='{T501}'") + "+00:00")
    day = depart.astimezone(VN).date().isoformat()
    path = f"/api/v1/trips?fromStopId={S0}&toStopId={S3}&boardingDate={day}"

    def find():
        sent = datetime.now(timezone.utc)
        s, body, _ = X.call("GET", path)
        hit = [i for i in body.get("items", []) if i["tripId"] == T501]
        return sent, s, hit

    _, s0, hit0 = find()
    cutoff = datetime.fromisoformat(hit0[0]["bookingClosesAt"].replace("Z", "+00:00")) if hit0 else None
    assert cutoff, ("T501 missing before cutoff", s0, hit0)
    wait_until(cutoff - timedelta(seconds=1))
    before_at, s1, hit1 = find()
    wait_until(cutoff + timedelta(milliseconds=20))
    at_at, s2, hit2 = find()
    detail = X.call("GET", f"/api/v1/trips/{T501}?fromStopId={S0}&toStopId={S3}")[1]
    record("TC5-P04-04", s1 == 200 and len(hit1) == 1 and s2 == 200 and not hit2
           and detail["bookingEligibility"]["allowed"] is False,
           f"giờ chạy Trip 501 dời trong DB thử để cutoff = {cutoff.astimezone(VN):%H:%M:%S} (khởi hành Stop đầu - 30 phút). "
           f"Tìm Stop0→Stop3 lúc cutoff {ms(before_at - cutoff)} → {s1}, có Trip 501; lúc cutoff {ms(at_at - cutoff)} → {s2}, "
           f"không còn Trip 501; chi tiết sau cutoff: allowed={detail['bookingEligibility']['allowed']} "
           f"{detail['bookingEligibility'].get('reasonCodes') or detail['bookingEligibility'].get('reasonCode')}")


# ---------------- P10-02: 12-hour boundary at second precision ----------------
def p10_02():
    f = paid_booking(Y, T502, S0, S1, [40])
    g = paid_booking(Y, T502, S0, S1, [41])
    psql(f"update ticket set status='CheckedIn', checked_in_at=now(), checked_in_by_staff_id="
         f"(select account_id from identity_account where role='STAFF' limit 1) where booking_id='{g['bookingId']}'")
    checked = Y.call("POST", f"/api/v1/bookings/{g['bookingId']}/cancellation-preview")[1]
    probe = datetime.now(timezone.utc) + timedelta(seconds=3)
    depart = probe + timedelta(hours=12, milliseconds=500)
    shift_trip(T502, depart)
    wait_until(probe)
    at_12 = datetime.now(timezone.utc)
    over = Y.call("POST", f"/api/v1/bookings/{f['bookingId']}/cancellation-preview")[1]
    wait_until(probe + timedelta(seconds=1))
    at_1159 = datetime.now(timezone.utc)
    under = Y.call("POST", f"/api/v1/bookings/{f['bookingId']}/cancellation-preview")[1]
    cancel = Y.call("POST", f"/api/v1/bookings/{f['bookingId']}/cancel",
                    {"confirmed": True, "expectedBookingStatus": "Confirmed", "expectedRefundAmountVnd": over["refundAmountVnd"],
                     "expectedCancellationChargeVnd": over["cancellationChargeVnd"]})
    state = psql(f"select status from booking where booking_id='{f['bookingId']}'")

    def left(t):
        d = depart - t
        return f"{int(d.total_seconds() // 3600):02d}:{int(d.total_seconds() % 3600 // 60):02d}:{d.total_seconds() % 60:06.3f}"

    record("TC5-P10-02", over["eligible"] and not under["eligible"] and cancel[0] == 409 and state == "Confirmed"
           and not checked["eligible"],
           f"giờ chạy Trip 502 dời trong DB thử. Còn {left(at_12)} trước giờ lên → eligible {over['eligible']}, hoàn "
           f"{over['refundAmountVnd']}; còn {left(at_1159)} → eligible {under['eligible']} {under.get('reasonCodes')}, hủy → "
           f"{cancel[0]} {cancel[1].get('code')}, Booking vẫn {state}; Booking có vé CheckedIn (đặt trong DB thử) → eligible "
           f"{checked['eligible']} {checked.get('reasonCodes')}")


# ---------------- S03-02: states the normal flow cannot create ----------------
def s03_02():
    def elig(trip, code):
        return STAFF.call("GET", f"/api/v1/staff/trips/{trip}/tickets/{code}/check-in-eligibility")

    def checkin(trip, code, stop):
        return STAFF.call("POST", f"/api/v1/staff/trips/{trip}/check-ins", {"ticketCode": code, "reviewedBoardingStopId": stop})

    def row(code):
        return psql(f"select t.status||'|'||(t.checked_in_at is not null)||'|'||(select count(*) from ticket_check_in_audit a "
                    f"where a.ticket_id=t.ticket_id) from ticket t where t.ticket_code='{code}'")

    pend = paid_booking(X, T503, S0, S1, [77])
    psql(f"update booking set status='Pending' where booking_id='{pend['bookingId']}'")
    p_e, p_c, p_row = elig(T503, pend["tickets"][0]), checkin(T503, pend["tickets"][0], S0), row(pend["tickets"][0])
    canc = paid_booking(X, T504, S0, S1, [96])
    psql(f"update trip set status='Cancelled' where trip_id='{T504}'")
    c_e, c_c, c_row = elig(T504, canc["tickets"][0]), checkin(T504, canc["tickets"][0], S0), row(canc["tickets"][0])
    record("TC5-S03-02", (p_e[0], p_e[1].get("code")) == (409, "BOOKING_NOT_CONFIRMED") and p_c[0] == 409
           and (c_e[0], c_e[1].get("code")) == (409, "TRIP_NOT_ACTIVE") and c_c[0] == 409
           and p_row == "Valid|false|0" and c_row == "Valid|false|0",
           f"Booking có vé, đổi sang Pending trong DB thử: eligibility → {p_e[0]} {p_e[1].get('code')}, check-in → {p_c[0]} "
           f"{p_c[1].get('code')}; Trip đổi Cancelled trong DB thử, vé vẫn Valid: eligibility → {c_e[0]} {c_e[1].get('code')}, "
           f"check-in → {c_c[0]} {c_c[1].get('code')}; vé sau đó (trạng thái|đã check-in|số audit) = {p_row} / {c_row}")


# ---------------- P11-03: slow provider and payload ----------------
def p11_03():
    def lines():
        try:
            return [json.loads(x) for x in open(STUB, encoding="utf-8") if x.strip()]
        except FileNotFoundError:
            return []

    start_lines = len(lines())
    clean = {"message": "Tìm xe từ Bến xe Nước Ngầm đi Bến xe Bắc Vinh ngày mai, đi buổi sáng"}
    t0 = time.time()
    s1, b1, _ = X.call("POST", "/api/v1/ai/trip-recommendations", clean)
    elapsed = time.time() - t0
    sent = lines()[start_lines:]
    pii = {"message": f"Tìm xe từ Bến xe Nước Ngầm đi Bến xe Bắc Vinh ngày mai, email {X.email}, SĐT {X.phone}"}
    s2, b2, _ = X.call("POST", "/api/v1/ai/trip-recommendations", pii)
    after_pii = len(lines()) - start_lines
    bodies = " ".join(x["body"] for x in sent)
    leaks = [label for label, value in (("email", X.email), ("SĐT", X.phone), ("họ tên tài khoản", X.name), ("mã Booking", "BK-"))
             if value.lower() in bodies.lower()]
    json.dump(sent, open(f"{OUT}/p11-03-provider-payload.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    record("TC5-P11-03", s1 != 200 and b1.get("suggestedUseCase") and 8.5 <= elapsed <= 10.9 and len(sent) == 1
           and not leaks and s2 == 422 and b2.get("code") == "AI_UNSAFE_INPUT" and after_pii == 1,
           f"provider giả trả lời sau 15 giây: câu hợp lệ → {s1} {b1.get('code')} sau {elapsed:.1f} giây, gợi ý "
           f"{b1.get('suggestedUseCase')}; provider nhận {len(sent)} request, không chứa email/SĐT/họ tên tài khoản/mã Booking "
           f"(rò: {leaks or 'không'}); câu có email/SĐT → {s2} {b2.get('code')}, provider không nhận thêm request "
           f"(tổng {after_pii}). Giới hạn 6 request/phút đã chạy ở lượt round2 cùng commit")


CASES = {"TC5-P04-04": p04_04, "TC5-P10-02": p10_02, "TC5-S03-02": s03_02, "TC5-P11-03": p11_03}
ONLY = sys.argv[8].split(",") if len(sys.argv) > 8 else list(CASES)  # optional 8th argument: rerun only these cases
for case in ONLY:
    guarded(case, CASES[case])
say(f"== summary: {sum(1 for r in results if r['status'] == 'Pass')}/{len(results)} Pass")
path = f"{OUT}/closeout-results.json"
try:
    previous = [r for r in json.load(open(path, encoding="utf-8")) if r["case"] not in ONLY]
except FileNotFoundError:
    previous = []
json.dump(previous + results, open(path, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
