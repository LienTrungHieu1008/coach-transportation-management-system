"""CTMS-34 round 2: TC5 cases for UCs merged on 17/12 (P06, P09, P10, S04, A03, P11 fallback).

Usage: python -I pa5_cases_round2.py <base_url> <compose_project> <repo_dir> <out_dir> <vnp_tmn_code> <vnp_hash_secret>
Disposable stack only, started with VNPAY_ENABLED=true and a test-only TMN code/secret. VNPay IPN/return calls are
simulated by signing parameters with that test secret, exactly like PaymentWorkflowIT; no real VNPay Sandbox merchant
is used. Some preconditions (Trip times near the 12-hour boundary, a Checked In Ticket, a fare of 100.005) are set
directly in this disposable DB and are labelled in the actual result.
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

BASE, PROJECT, REPO, OUT, TMN, SECRET = sys.argv[1:7]
sys.stdout.reconfigure(encoding="utf-8")
VN = timezone(timedelta(hours=7))
log = open(f"{OUT}/round2-run-log.txt", "a", encoding="utf-8")
results = []
RUN = uuid.uuid4().hex[:6]
P5 = "21000000-0000-4000-8000-000000000"
S0, S1, S2, S3 = (P5 + x for x in ("101", "102", "103", "104"))
T501, T502, T503, T504 = (P5 + x for x in ("501", "502", "503", "504"))
R5 = P5 + "001"
SEAT = lambda n: f"21000000-0000-4000-8000-{1000 + n:012d}"
PASSWORD = "Qa-pa5-" + RUN + "!x"
TXN = [int(time.time()) % 100000 * 100]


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
        self.cookie, self.csrf = None, None
        s, b, _ = self.call("GET", "/api/session/csrf")
        self.csrf = b["token"]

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
    email = f"qa2.{tag}.{RUN}@example.invalid"
    s, b, _ = Session().call("POST", "/api/v1/auth/register", {"fullName": f"QA {tag}", "email": email,
                                                             "phone": "0902" + str(abs(hash(tag)) % 1000000).zfill(6),
                                                             "password": PASSWORD, "confirmPassword": PASSWORD})
    assert s == 201, (s, b)
    if role != "PASSENGER":
        psql(f"update identity_account set role='{role}' where lower(email)=lower('{email}')")
    sess = Session()
    sess.login(email)
    return sess


def book(sess, trip, frm, to, seat_numbers, seat_ids=None):
    ids = seat_ids or [SEAT(n) for n in seat_numbers]
    sel = {"tripId": trip, "fromStopId": frm, "toStopId": to,
           "seats": [{"physicalSeatId": sid, "travellerName": f"Hành khách {i + 1}"} for i, sid in enumerate(ids)]}
    s, preview, _ = sess.call("POST", "/api/v1/bookings/preview", sel)
    assert s == 200, ("preview", s, preview)
    s, conf, _ = sess.call("POST", "/api/v1/bookings", dict(sel, expectedTotalAmountVnd=preview["totalAmountVnd"]),
                           headers={"Idempotency-Key": str(uuid.uuid4())})
    assert s == 201, ("confirm", s, conf)
    return conf


def attempt(sess, booking_id):
    return sess.call("POST", f"/api/v1/bookings/{booking_id}/payment-attempts", headers={"Idempotency-Key": str(uuid.uuid4())})


def signed(reference, amount_vnd, response="00", status="00", tamper=False):
    TXN[0] += 1
    fields = {"vnp_TmnCode": TMN, "vnp_TxnRef": reference, "vnp_Amount": str(amount_vnd * 100),
              "vnp_ResponseCode": response, "vnp_TransactionStatus": status, "vnp_TransactionNo": str(TXN[0]),
              "vnp_PayDate": datetime.now(VN).strftime("%Y%m%d%H%M%S")}
    canonical = "&".join(f"{urllib.parse.quote_plus(k)}={urllib.parse.quote_plus(v)}" for k, v in sorted(fields.items()))
    digest = hmac.new(SECRET.encode(), canonical.encode(), hashlib.sha512).hexdigest()
    fields["vnp_SecureHash"] = ("0" * 128) if tamper else digest
    return fields


def ipn(fields):
    with urllib.request.urlopen(f"{BASE}/api/v1/payments/vnpay/ipn?{urllib.parse.urlencode(fields)}", timeout=30) as res:
        return json.loads(res.read().decode())["RspCode"]


def pay(sess, booking):
    s, a, _ = attempt(sess, booking["bookingId"])
    assert s in (200, 201), ("attempt", s, a)
    code = ipn(signed(a["reference"], a["amountVnd"]))
    return a, code


def status(sess, booking_id):
    return sess.call("GET", f"/api/v1/bookings/{booking_id}/payment-status")[1]


def shift_trip(trip, first_departure_utc):
    """Move all planned times of a Trip so its first-Stop departure is at the given instant (disposable DB only)."""
    psql(f"""with base as (select min(planned_departure_time) as t0 from trip_stop where trip_id='{trip}')
             update trip_stop ts set planned_arrival_time = ts.planned_arrival_time + ('{first_departure_utc.isoformat()}'::timestamptz - base.t0),
                 planned_departure_time = ts.planned_departure_time + ('{first_departure_utc.isoformat()}'::timestamptz - base.t0)
             from base where ts.trip_id='{trip}'""")


say(f"== round2 run {datetime.now(timezone.utc).isoformat()} base={BASE} run={RUN}")
X = make("PASSENGER", "x")
Y = make("PASSENGER", "y")
STAFF = make("STAFF", "staff")
ADMIN = make("ADMINISTRATOR", "admin")
ctx = {}


# ---------------- P09 ----------------
def p09_01():
    a = book(X, T501, S0, S1, [1, 2])
    s, att, _ = attempt(X, a["bookingId"])
    url = att.get("checkoutUrl") or ""
    first_ipn = signed(att["reference"], att["amountVnd"])
    code = ipn(first_ipn)
    st = status(X, a["bookingId"])
    codes = [t["ticketCode"] for t in st.get("tickets", [])]
    ret = urllib.request.urlopen(f"{BASE}/api/v1/payments/vnpay/return?{urllib.parse.urlencode(signed(att['reference'], att['amountVnd']))}").read().decode()
    st2 = status(X, a["bookingId"])
    ctx.update(paidA=a, attA=att, ticketsA=codes, ipnA=first_ipn)
    record("TC5-P09-01", s == 201 and url.startswith("https://sandbox.vnpayment.vn/") and code == "00"
           and st["bookingStatus"] == "Confirmed" and st["paymentStatus"] == "Succeeded" and len(set(codes)) == 2
           and all(t["status"] == "Valid" for t in st["tickets"]) and "CHECK_PAYMENT_STATUS" in ret and len(st2["tickets"]) == 2,
           f"attempt {s} checkout {url.split('?')[0]}; IPN (giả lập, ký secret thử) → {code}; Booking {st['bookingStatus']}, "
           f"payment {st['paymentStatus']}, vé {codes} đều Valid; return URL → CHECK_PAYMENT_STATUS, không phát thêm vé")


def p09_02():
    a, att = ctx["paidA"], ctx["attA"]
    replay = ipn(ctx["ipnA"])
    duplicate = ipn(signed(att["reference"], att["amountVnd"]))
    bad_sig = ipn(signed(att["reference"], att["amountVnd"], tamper=True))
    b = book(X, T501, S0, S1, [3])
    s, attb, _ = attempt(X, b["bookingId"])
    wrong_amount = ipn(signed(attb["reference"], attb["amountVnd"] + 1000))
    forged = signed(attb["reference"], attb["amountVnd"], tamper=True)
    try:
        urllib.request.urlopen(f"{BASE}/api/v1/payments/vnpay/return?{urllib.parse.urlencode(forged)}")
        forged_status = 200
    except urllib.error.HTTPError as err:
        forged_status = err.code
    stA, stB = status(X, a["bookingId"]), status(X, b["bookingId"])
    ctx.update(pendingB=b, attB=attb)
    record("TC5-P09-02", replay == "02" and duplicate in ("00", "02") and len(stA["tickets"]) == 2
           and sorted(t["ticketCode"] for t in stA["tickets"]) == sorted(ctx["ticketsA"]) and bad_sig == "97" and wrong_amount == "04"
           and stB["bookingStatus"] == "Pending" and not stB["tickets"],
           f"gửi lại đúng IPN cũ → {replay}; IPN thành công thứ hai (mã giao dịch khác) cùng lượt → {duplicate}; vẫn đúng 2 vé cũ; sai chữ ký → {bad_sig}; sai số tiền → {wrong_amount}; redirect giả chữ ký → HTTP {forged_status}; "
           f"Booking khác vẫn {stB['bookingStatus']}, 0 vé")


def p09_03():
    c = book(Y, T501, S0, S1, [5])
    s, attc, _ = attempt(Y, c["bookingId"])
    cancel = Y.call("POST", f"/api/v1/bookings/{c['bookingId']}/cancel", {"confirmed": True, "expectedBookingStatus": "Pending",
                                                                          "expectedRefundAmountVnd": 0, "expectedCancellationChargeVnd": 0})
    late = ipn(signed(attc["reference"], attc["amountVnd"]))
    stc = status(Y, c["bookingId"])
    d = book(Y, T501, S0, S1, [6])
    first = attempt(Y, d["bookingId"])
    parallel = attempt(Y, d["bookingId"])
    outcomes = [first[0], parallel[0]]
    ipn(signed(first[1]["reference"], first[1]["amountVnd"], response="24", status="02"))
    for _ in range(2):
        nxt = attempt(Y, d["bookingId"])
        outcomes.append(nxt[0])
        ipn(signed(nxt[1]["reference"], nxt[1]["amountVnd"], response="24", status="02"))
    fourth = attempt(Y, d["bookingId"])
    ctx.update(lateC=c)
    record("TC5-P09-03", cancel[0] == 200 and late in ("00", "02") and stc["bookingStatus"] == "Cancelled" and not stc["tickets"]
           and stc["paymentStatus"] == "Succeeded" and stc["reconciliation"] and fourth[0] == 409
           and parallel[1].get("attemptId") in (None, first[1]["attemptId"]),
           f"hủy Booking Pending {cancel[0]}, IPN thành công đến sau → {late}: Booking {stc['bookingStatus']}, payment "
           f"{stc['paymentStatus']}, 0 vé, đối soát {[r.get('reason') for r in stc['reconciliation']]}; lượt song song → "
           f"{parallel[0]} (cùng attempt={parallel[1].get('attemptId') == first[1]['attemptId']}); 3 lượt thất bại rồi lượt 4 → "
           f"{fourth[0]} {fourth[1].get('code')}")


# ---------------- P06 ----------------
def p06_all():
    a = ctx["paidA"]
    s, lst, _ = X.call("GET", "/api/v1/bookings")
    s2, det, _ = X.call("GET", f"/api/v1/bookings/{a['bookingId']}")
    seats = det.get("seats", [])
    codes = [x["ticket"]["ticketCode"] for x in seats if x.get("ticket")]
    leak = any(k in json.dumps(det, ensure_ascii=False) for k in ("vnp_", "secureHash", "password"))
    record("TC5-P06-01", s == 200 and any(i["bookingId"] == a["bookingId"] for i in lst["items"]) and s2 == 200
           and len(set(codes)) == 2 and all(x["travellerName"] and x["label"] and x["fareAmountVnd"] == 70000 for x in seats)
           and det["booking"]["paymentStatus"] == "Succeeded" and not leak,
           f"list {s} ({len(lst.get('items', []))} Booking); detail {s2}: 2 ghế {[x['label'] for x in seats]}, vé {codes}, "
           f"trạng thái Booking/Payment/Ticket tách riêng ({det['booking']['bookingStatus']}/{det['booking']['paymentStatus']}/"
           f"{[x['ticket']['status'] for x in seats]}), không có dữ liệu VNPay")
    other = Y.call("GET", f"/api/v1/bookings/{a['bookingId']}")
    missing = Y.call("GET", f"/api/v1/bookings/{uuid.uuid4()}")
    record("TC5-P06-02", other[0] == 404 and other[0] == missing[0] and other[1].get("code") == missing[1].get("code")
           and a["bookingReference"] not in json.dumps(other[1]),
           f"Y đọc Booking của X → {other[0]} {other[1].get('code')}; Booking không tồn tại → {missing[0]} {missing[1].get('code')} (giống nhau)")
    fresh = make("PASSENGER", "empty")
    empty = fresh.call("GET", "/api/v1/bookings")
    c = Y.call("GET", f"/api/v1/bookings/{ctx['lateC']['bookingId']}")[1]
    usable = [x for x in c.get("seats", []) if x.get("ticket") and x["ticket"]["status"] == "Valid"]
    record("TC5-P06-03", empty[0] == 200 and empty[1]["items"] == [] and c["booking"]["paymentStatus"] == "Succeeded" and not usable,
           f"lịch sử rỗng → {empty[0]} items=[]; Booking bị hủy có thanh toán thành công đến muộn: payment "
           f"{c['booking']['paymentStatus']}, Booking {c['booking']['bookingStatus']}, vé dùng được = {len(usable)}. Trạng thái lỗi đọc dữ liệu chưa thử")


# ---------------- P10 ----------------
def p10_01():
    e = book(X, T501, S0, S1, [7])
    pay(X, e)
    s, pv, _ = X.call("POST", f"/api/v1/bookings/{e['bookingId']}/cancellation-preview")
    s2, res, _ = X.call("POST", f"/api/v1/bookings/{e['bookingId']}/cancel", {"confirmed": True, "expectedBookingStatus": "Confirmed",
                        "expectedRefundAmountVnd": pv["refundAmountVnd"], "expectedCancellationChargeVnd": pv["cancellationChargeVnd"]})
    seat = json.loads(urllib.request.urlopen(f"{BASE}/api/v1/trips/{T501}/seat-availability?fromStopId={S0}&toStopId={S1}").read())
    free = {x["physicalSeatId"]: x["status"] for x in seat["seats"]}[SEAT(7)]
    tickets = status(X, e["bookingId"])["tickets"]
    record("TC5-P10-01", s == 200 and pv["eligible"] and pv["refundAmountVnd"] == 63000 and pv["cancellationChargeVnd"] == 7000
           and s2 == 200 and res["bookingStatus"] == "Cancelled" and res["refundStatus"] == "Pending" and free == "FREE"
           and all(t["status"] == "Cancelled" for t in tickets),
           f"đã trả 70.000, còn ~19 giờ: preview hoàn {pv['refundAmountVnd']}, phí {pv['cancellationChargeVnd']}; hủy {s2} → "
           f"{res['bookingStatus']}, refund {res['refundStatus']}; ghế {free}; vé {[t['status'] for t in tickets]}")


def p10_02():
    f = book(Y, T502, S0, S1, [30])
    pay(Y, f)
    g = book(Y, T502, S0, S1, [31])
    pay(Y, g)
    psql(f"update ticket set status='CheckedIn', checked_in_at=now(), checked_in_by_staff_id="
         f"(select account_id from identity_account where role='STAFF' limit 1) where booking_id='{g['bookingId']}'")
    checked = Y.call("POST", f"/api/v1/bookings/{g['bookingId']}/cancellation-preview")[1]
    now = datetime.now(timezone.utc)
    shift_trip(T502, now + timedelta(hours=12, minutes=2))
    over = Y.call("POST", f"/api/v1/bookings/{f['bookingId']}/cancellation-preview")[1]
    shift_trip(T502, now + timedelta(hours=11, minutes=58))
    under = Y.call("POST", f"/api/v1/bookings/{f['bookingId']}/cancellation-preview")[1]
    try_cancel = Y.call("POST", f"/api/v1/bookings/{f['bookingId']}/cancel", {"confirmed": True, "expectedBookingStatus": "Confirmed",
                        "expectedRefundAmountVnd": over["refundAmountVnd"], "expectedCancellationChargeVnd": over["cancellationChargeVnd"]})
    one_seat = Y.call("POST", f"/api/v1/bookings/{f['bookingId']}/cancel", {"confirmed": True, "expectedBookingStatus": "Confirmed",
                      "expectedRefundAmountVnd": 0, "expectedCancellationChargeVnd": 0, "seats": [SEAT(30)]})
    record("TC5-P10-02", over["eligible"] and not under["eligible"] and try_cancel[0] == 409 and not checked["eligible"]
           and one_seat[0] == 400,
           f"còn 12:02 → eligible {over['eligible']}; còn 11:58 → eligible {under['eligible']} {under.get('reasonCodes')}, hủy → "
           f"{try_cancel[0]} {try_cancel[1].get('code')}; Booking có vé CheckedIn → eligible {checked['eligible']} {checked.get('reasonCodes')}; "
           f"hủy một ghế → {one_seat[0]}. Mốc đúng 12:00:00 chưa thử (cần đồng hồ điều khiển); giờ chuyến và vé CheckedIn đặt trực tiếp trong DB thử",
           partial=True)


def p10_03():
    psql(f"update leg_fare set fare_amount_vnd=100005 where trip_id='{T503}' and from_stop_id='{S0}' and to_stop_id='{S1}'")
    h = book(X, T503, S0, S1, [75])
    pay(X, h)
    pv = X.call("POST", f"/api/v1/bookings/{h['bookingId']}/cancellation-preview")[1]
    body = {"confirmed": True, "expectedBookingStatus": "Confirmed", "expectedRefundAmountVnd": pv["refundAmountVnd"],
            "expectedCancellationChargeVnd": pv["cancellationChargeVnd"]}
    first = X.call("POST", f"/api/v1/bookings/{h['bookingId']}/cancel", body)
    again = X.call("POST", f"/api/v1/bookings/{h['bookingId']}/cancel", body)
    refunds = psql(f"select count(*)||'|'||sum(requested_amount_vnd) from refund_request where booking_id='{h['bookingId']}'")
    record("TC5-P10-03", pv["paidFareAmountVnd"] == 100005 and pv["refundAmountVnd"] == 90005 and pv["cancellationChargeVnd"] == 10000
           and first[0] == 200 and again[0] in (200, 409) and refunds == "1|90005",
           f"tổng đã trả 100.005 (leg fare đặt trong DB thử): hoàn {pv['refundAmountVnd']}, phí {pv['cancellationChargeVnd']}; hủy {first[0]}, "
           f"hủy lặp {again[0]} {again[1].get('code', again[1].get('bookingStatus'))}; refund_request (số dòng|tổng) = {refunds}")


# ---------------- S04 ----------------
def s04_all():
    pend = book(Y, T504, S0, S1, [91])
    s, att_pend, _ = attempt(Y, pend["bookingId"])
    paid = book(X, T504, S0, S1, [92, 93])
    pay(X, paid)
    psql(f"update ticket set status='CheckedIn', checked_in_at=now(), checked_in_by_staff_id="
         f"(select account_id from identity_account where role='STAFF' limit 1) where ticket_id="
         f"(select ticket_id from ticket where booking_id='{paid['bookingId']}' limit 1)")
    no_reason = STAFF.call("PATCH", f"/api/v1/staff/trips/{T504}/status", {"reviewedStatus": "Scheduled", "nextStatus": "Cancelled",
                           "operationId": str(uuid.uuid4())})
    unchanged_after_reject = psql(f"select status from trip where trip_id='{T504}'")
    too_early = STAFF.call("PATCH", f"/api/v1/staff/trips/{T503}/status", {"reviewedStatus": "Scheduled", "nextStatus": "Departed"})
    stale = STAFF.call("PATCH", f"/api/v1/staff/trips/{T503}/status", {"reviewedStatus": "Departed", "nextStatus": "Completed"})
    pax = X.call("PATCH", f"/api/v1/staff/trips/{T504}/status", {"reviewedStatus": "Scheduled", "nextStatus": "Cancelled",
                 "operationId": str(uuid.uuid4()), "cancellationReason": "x"})
    op = str(uuid.uuid4())
    body = {"reviewedStatus": "Scheduled", "nextStatus": "Cancelled", "operationId": op, "cancellationReason": "Xe hỏng (QA)"}
    cancel = STAFF.call("PATCH", f"/api/v1/staff/trips/{T504}/status", body)
    trip_status = psql(f"select status from trip where trip_id='{T504}'")
    bookings = psql(f"select string_agg(status, ',' order by status) from booking where trip_id='{T504}'")
    tickets = psql(f"select string_agg(status, ',' order by status) from ticket where trip_id='{T504}'")
    live = psql(f"select count(*) from seat_allocation where trip_id='{T504}' and released_at is null")
    refunds = psql(f"select coalesce(string_agg(requested_amount_vnd::text, ','), '') from refund_request where booking_id='{paid['bookingId']}'")
    back = STAFF.call("PATCH", f"/api/v1/staff/trips/{T504}/status", {"reviewedStatus": "Cancelled", "nextStatus": "Scheduled"})
    history = psql(f"select count(*)||'|'||bool_and(staff_id is not null and changed_at is not null)||'|'||max(cancellation_reason) "
                   f"from trip_status_history where trip_id='{T504}' and next_status='Cancelled'")
    shift_trip(T503, datetime.now(timezone.utc) - timedelta(hours=10))
    departed = STAFF.call("PATCH", f"/api/v1/staff/trips/{T503}/status", {"reviewedStatus": "Scheduled", "nextStatus": "Departed"})
    completed = STAFF.call("PATCH", f"/api/v1/staff/trips/{T503}/status", {"reviewedStatus": "Departed", "nextStatus": "Completed"})
    snap = f"select md5(string_agg(t::text, ',')) from (select status from trip where trip_id='{T503}' union all select count(*)::text from trip_status_history where trip_id='{T503}') t"
    before_reopen = psql(snap)
    reopen = STAFF.call("PATCH", f"/api/v1/staff/trips/{T503}/status", {"reviewedStatus": "Completed", "nextStatus": "Scheduled"})
    after_reopen = psql(snap)
    record("TC5-S04-02", no_reason[0] == 422 and no_reason[1].get("code") == "CANCELLATION_REASON_REQUIRED"
           and too_early[0] == 422 and too_early[1].get("code") == "DEPARTURE_TOO_EARLY" and stale[0] == 409
           and back[0] == 422 and back[1].get("code") == "INVALID_TRANSITION" and pax[0] == 403 and unchanged_after_reject == "Scheduled"
           and departed[0] == 200 and completed[0] == 200 and reopen[0] == 422 and reopen[1].get("code") == "INVALID_TRANSITION"
           and before_reopen == after_reopen,
           f"hủy không lý do → {no_reason[0]} {no_reason[1].get('code')}; Departed trước giờ → {too_early[0]} {too_early[1].get('code')}; "
           f"reviewedStatus cũ → {stale[0]} {stale[1].get('code')}; Cancelled→Scheduled → {back[0]} {back[1].get('code')}; Passenger → {pax[0]}; "
           f"Trip vẫn {unchanged_after_reject} sau các lệnh bị từ chối; Trip khác (giờ lùi trong DB thử) Departed {departed[0]} → Completed "
           f"{completed[0]} → Completed→Scheduled {reopen[0]} {reopen[1].get('code')}, trạng thái/lịch sử không đổi = {before_reopen == after_reopen}")
    record("TC5-S04-01", cancel[0] == 200 and trip_status == "Cancelled" and set(bookings.split(",")) == {"Cancelled"}
           and set(tickets.split(",")) == {"Cancelled"} and live == "0" and refunds == str(paid["totalAmountVnd"])
           and history == "1|true|Xe hỏng (QA)",
           f"hủy chuyến có Booking Pending + Confirmed (1 vé đã CheckedIn, đặt trong DB thử) → {cancel[0]}; Trip {trip_status}; "
           f"Booking {bookings}; vé {tickets}; allocation còn hiệu lực {live}; yêu cầu hoàn 100% = {refunds} (tổng đã trả {paid['totalAmountVnd']}); "
           f"lịch sử trạng thái (số dòng|có Staff+giờ|lý do) = {history}")
    replay = STAFF.call("PATCH", f"/api/v1/staff/trips/{T504}/status", body)
    refunds2 = psql(f"select count(*) from refund_request where booking_id='{paid['bookingId']}'")
    late = ipn(signed(att_pend["reference"], att_pend["amountVnd"]))
    late_status = status(Y, pend["bookingId"])
    record("TC5-S04-03", replay[0] == 200 and refunds2 == "1" and late in ("00", "02") and not late_status["tickets"]
           and late_status["bookingStatus"] == "Cancelled" and late_status["reconciliation"],
           f"gửi lại cùng operationId → {replay[0]}, refund_request vẫn {refunds2}; IPN thành công đến sau khi hủy → {late}: Booking "
           f"{late_status['bookingStatus']}, 0 vé, đối soát {[r.get('reason') for r in late_status['reconciliation']]}")


# ---------------- A03 ----------------
def a03_all():
    veh = ADMIN.call("POST", "/api/v1/admin/vehicles", {"vehicleCode": f"QA2-{RUN}", "licensePlate": f"77R-{int(RUN, 16) % 900 + 100}.21",
                                                       "templateCode": "SEATED_29"})[1]["vehicleId"]
    start = (datetime.now(VN).date() + timedelta(days=5))
    sched = ADMIN.call("POST", "/api/v1/admin/schedules", {"routeId": R5, "startDate": str(start), "endDate": str(start + timedelta(days=40)),
                       "operatingDays": ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"],
                       "firstDepartureTime": "07:15"})
    sid = sched[1].get("scheduleId")
    stops = [{"stopId": S0, "arrivalOffsetMinutes": None, "departureOffsetMinutes": 0},
             {"stopId": S1, "arrivalOffsetMinutes": 100, "departureOffsetMinutes": 110},
             {"stopId": S2, "arrivalOffsetMinutes": 190, "departureOffsetMinutes": 200},
             {"stopId": S3, "arrivalOffsetMinutes": 360, "departureOffsetMinutes": None}]
    fares = [{"fromStopId": S0, "toStopId": S1, "amountVnd": 60000}, {"fromStopId": S1, "toStopId": S2, "amountVnd": 0},
             {"fromStopId": S2, "toStopId": S3, "amountVnd": 90000}]
    gen = {"scheduleId": sid, "vehicleId": veh, "startDate": str(start), "endDate": str(start + timedelta(days=29)),
           "stops": stops, "fares": fares}
    before = psql("select count(*) from trip")
    pv = ADMIN.call("POST", "/api/v1/admin/trip-generations/preview", gen)
    after_preview = psql("select count(*) from trip")
    conf = ADMIN.call("POST", "/api/v1/admin/trip-generations", gen)
    created = conf[1] if conf[0] == 201 else []
    detail = ADMIN.call("GET", f"/api/v1/trips/{created[0]['tripId']}?fromStopId={S0}&toStopId={S3}")[1] if created else {}
    record("TC5-A03-01", sched[0] == 201 and pv[0] == 200 and len(pv[1].get("departureDates", [])) == 30 and before == after_preview
           and conf[0] == 201 and len(created) == 30 and (detail.get("selectedSegment") or {}).get("fareAmountVnd") == 150000,
           f"Schedule {sched[0]}; preview 30 ngày → {pv[0]} ({len(pv[1].get('departureDates', []))} ngày), không ghi Trip ({before}→{after_preview}); "
           f"xác nhận → {conf[0]}, {len(created)} Trip; giá Stop0→3 của Trip sinh ra = {(detail.get('selectedSegment') or {}).get('fareAmountVnd')} "
           f"(60.000 + 0 + 90.000, giá 0 hợp lệ)")
    n0 = psql("select count(*) from trip")
    bad = {
        "31 ngày": dict(gen, startDate=str(start + timedelta(days=31)), endDate=str(start + timedelta(days=61))),
        "giá âm": dict(gen, startDate=str(start + timedelta(days=35)), endDate=str(start + timedelta(days=36)),
                        fares=[dict(fares[0], amountVnd=-1)] + fares[1:]),
        "thiếu giá": dict(gen, startDate=str(start + timedelta(days=35)), endDate=str(start + timedelta(days=36)), fares=fares[:2]),
        "giờ không tăng": dict(gen, startDate=str(start + timedelta(days=35)), endDate=str(start + timedelta(days=36)),
                                stops=[stops[0], dict(stops[1], arrivalOffsetMinutes=500, departureOffsetMinutes=510)] + stops[2:]),
        "xe trùng khung giờ / tạo lặp": gen,
    }
    out = {k: ADMIN.call("POST", "/api/v1/admin/trip-generations", v) for k, v in bad.items()}
    n1 = psql("select count(*) from trip")
    record("TC5-A03-02", all(v[0] in (400, 409, 422) for v in out.values()) and n0 == n1,
           f"{ {k: (v[0], v[1].get('code')) for k, v in out.items()} }; số Trip {n0}→{n1}, không tạo một phần")
    target = created[0]["tripId"]
    layout = json.loads(urllib.request.urlopen(f"{BASE}/api/v1/trips/{target}/seat-availability?fromStopId={S0}&toStopId={S1}").read())
    book(X, target, S0, S1, [], seat_ids=[layout["layout"]["seats"][0]["physicalSeatId"]])
    edit = ADMIN.call("PUT", f"/api/v1/admin/trips/{target}", {"routeId": R5, "vehicleId": veh, "firstDepartureTime": "08:00",
                      "stops": stops, "fares": fares})
    free_target = created[1]["tripId"]
    edit_free = ADMIN.call("PUT", f"/api/v1/admin/trips/{free_target}", {"routeId": R5, "vehicleId": veh, "firstDepartureTime": "08:00",
                           "stops": stops, "fares": fares})
    expired_target = created[2]["tripId"]
    hold = book(Y, expired_target, S0, S1, [], seat_ids=[json.loads(urllib.request.urlopen(
        f"{BASE}/api/v1/trips/{expired_target}/seat-availability?fromStopId={S0}&toStopId={S1}").read())["layout"]["seats"][0]["physicalSeatId"]])
    psql(f"with s as (update seat_allocation set expires_at=expires_at-interval '11 minutes' where booking_id='{hold['bookingId']}' returning 1) "
         f"update booking set hold_created_at=hold_created_at-interval '11 minutes', expires_at=expires_at-interval '11 minutes' "
         f"where booking_id='{hold['bookingId']}'")
    edit_expired = ADMIN.call("PUT", f"/api/v1/admin/trips/{expired_target}", {"routeId": R5, "vehicleId": veh, "firstDepartureTime": "08:00",
                              "stops": stops, "fares": fares})
    sched_edit = ADMIN.call("PUT", f"/api/v1/admin/schedules/{sid}", {"routeId": R5, "startDate": str(start), "endDate": str(start + timedelta(days=40)),
                            "operatingDays": ["MONDAY"], "firstDepartureTime": "09:45"})
    kept = psql(f"select count(*) from trip where schedule_id='{sid}'")
    held_time = ADMIN.call("GET", f"/api/v1/admin/trips/{target}")[1]["stops"][0]["departure"]
    record("TC5-A03-03", edit[0] == 409 and edit_free[0] == 200 and edit_expired[0] == 200 and sched_edit[0] == 200 and kept == "30",
           f"Trip có Hold còn hiệu lực: đổi giờ → {edit[0]} {edit[1].get('code')} (giờ vẫn {held_time}); Trip không có Hold: đổi giờ → {edit_free[0]}; "
           f"Trip chỉ có Hold đã hết hạn (expires_at lùi trong DB thử, job dọn tắt) → {edit_expired[0]}; "
           f"sửa Schedule → {sched_edit[0]}, số Trip đã sinh vẫn {kept}. Chưa thử đổi xe/Route/giá riêng và kiểm tra dưới khóa song song", partial=True)


# ---------------- P11 (no Gemini key on this machine) ----------------
def p11_03():
    anon = Session()
    clean = {"message": "Tìm xe từ Bến xe Nước Ngầm đi Bến xe Bắc Vinh ngày mai"}
    pii = {"message": "Tìm xe từ Bến xe Nước Ngầm đi Bến xe Bắc Vinh ngày mai, email qa@example.invalid, SĐT 0909123456"}
    t0 = time.time()
    first = anon.call("POST", "/api/v1/ai/trip-recommendations", clean)
    elapsed = time.time() - t0
    second = anon.call("POST", "/api/v1/ai/trip-recommendations", pii)
    codes = [first[0], second[0]] + [anon.call("POST", "/api/v1/ai/trip-recommendations", clean)[0] for _ in range(4)]
    record("TC5-P11-03", elapsed < 10 and first[0] != 200 and first[1].get("suggestedUseCase") and second[0] == 422
           and codes[5] == 429 and all(c != 429 for c in codes[:5]),
           f"không có GEMINI_API_KEY: câu hợp lệ → {first[0]} {first[1].get('code')} sau {elapsed:.1f}s, gợi ý {first[1].get('suggestedUseCase')}; "
           f"câu có email/SĐT → {second[0]} {second[1].get('code')} (bị chặn trước khi gửi provider); 6 yêu cầu/phút → {codes}. "
           f"Chưa ép timeout >10 giây với provider thật", partial=True)


for case, fn in [("TC5-P09-01", p09_01), ("TC5-P09-02", p09_02), ("TC5-P09-03", p09_03), ("TC5-P06-*", p06_all),
                 ("TC5-P10-01", p10_01), ("TC5-P10-02", p10_02), ("TC5-P10-03", p10_03), ("TC5-S04-*", s04_all),
                 ("TC5-A03-*", a03_all), ("TC5-P11-03", p11_03)]:
    guarded(case, fn)
say(f"== summary: {sum(1 for r in results if r['status'].startswith('Pass'))}/{len(results)} Pass")
json.dump(results, open(f"{OUT}/round2-results.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
