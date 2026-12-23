"""CTMS-30/31: data for the S02/S03 UI walk-through on a disposable stack.

Usage: python -I pa5_ui_setup.py <base_url> <compose_project> <repo_dir> <out_json> <vnp_tmn_code> <vnp_hash_secret> <creds_file>
Creates one Staff and one Passenger (random password written only to <creds_file>, outside the repo) and two Bookings
paid through the real P09 code (signed, simulated IPN) that share the Passenger's phone: T501 (2 tickets) and T504
(1 ticket, S1 to S2). Writes booking references, ticket codes and trip IDs to <out_json>.
"""
import hashlib
import hmac
import json
import secrets
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone

BASE, PROJECT, REPO, OUT, TMN, SECRET, CREDS = sys.argv[1:8]
sys.stdout.reconfigure(encoding="utf-8")
VN = timezone(timedelta(hours=7))
RUN = uuid.uuid4().hex[:6]
P5 = "21000000-0000-4000-8000-000000000"
S0, S1, S2, S3 = (P5 + x for x in ("101", "102", "103", "104"))
T501, T504 = P5 + "501", P5 + "504"
SEAT = lambda n: f"21000000-0000-4000-8000-{1000 + n:012d}"
PASSWORD = "Qa-ui-" + secrets.token_urlsafe(9) + "!1"
TXN = [int(time.time()) % 100000 * 100 + 31]


def psql(sql):
    done = subprocess.run(["docker", "compose", "-p", PROJECT, "exec", "-T", "db", "psql", "-X", "-v", "ON_ERROR_STOP=1",
                           "-At", "-U", "team11_local", "-d", "team11_coach", "-c", sql],
                          cwd=REPO, capture_output=True, text=True, encoding="utf-8")
    if done.returncode != 0:
        raise RuntimeError(done.stderr.strip())
    return done.stdout.strip()


class Session:
    def __init__(self):
        self.cookie = None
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
        return status, (json.loads(text) if text else {}), hdrs


def make(role, tag, phone):
    email = f"qa.ui.{tag}.{RUN}@example.invalid"
    s, b, _ = Session().call("POST", "/api/v1/auth/register", {"fullName": f"QA UI {tag}", "email": email, "phone": phone,
                                                             "password": PASSWORD, "confirmPassword": PASSWORD})
    assert s == 201, (s, b)
    if role != "PASSENGER":
        psql(f"update identity_account set role='{role}' where lower(email)=lower('{email}')")
    sess = Session()
    s, b, _ = sess.call("POST", "/api/v1/auth/login", {"email": email, "password": PASSWORD})
    assert s == 200, (s, b)
    sess.csrf = sess.call("GET", "/api/session/csrf")[1]["token"]
    return sess, email


def signed(reference, amount_vnd):
    TXN[0] += 1
    fields = {"vnp_TmnCode": TMN, "vnp_TxnRef": reference, "vnp_Amount": str(amount_vnd * 100),
              "vnp_ResponseCode": "00", "vnp_TransactionStatus": "00", "vnp_TransactionNo": str(TXN[0]),
              "vnp_PayDate": datetime.now(VN).strftime("%Y%m%d%H%M%S")}
    canonical = "&".join(f"{urllib.parse.quote_plus(k)}={urllib.parse.quote_plus(v)}" for k, v in sorted(fields.items()))
    fields["vnp_SecureHash"] = hmac.new(SECRET.encode(), canonical.encode(), hashlib.sha512).hexdigest()
    return fields


def paid_booking(sess, trip, frm, to, candidates, count, names):
    for start in range(0, len(candidates) - count + 1):
        seats = candidates[start:start + count]
        sel = {"tripId": trip, "fromStopId": frm, "toStopId": to,
               "seats": [{"physicalSeatId": SEAT(n), "travellerName": name} for n, name in zip(seats, names)]}
        s, preview, _ = sess.call("POST", "/api/v1/bookings/preview", sel)
        if s != 200:
            continue
        s, conf, _ = sess.call("POST", "/api/v1/bookings", dict(sel, expectedTotalAmountVnd=preview["totalAmountVnd"]),
                               headers={"Idempotency-Key": str(uuid.uuid4())})
        if s != 201:
            continue
        s, att, _ = sess.call("POST", f"/api/v1/bookings/{conf['bookingId']}/payment-attempts",
                              headers={"Idempotency-Key": str(uuid.uuid4())})
        assert s == 201, ("attempt", s, att)
        query = urllib.parse.urlencode(signed(att["reference"], att["amountVnd"]))
        with urllib.request.urlopen(f"{BASE}/api/v1/payments/vnpay/ipn?{query}") as res:
            assert json.loads(res.read())["RspCode"] == "00"
        st = sess.call("GET", f"/api/v1/bookings/{conf['bookingId']}/payment-status")[1]
        assert st["bookingStatus"] == "Confirmed" and len(st["tickets"]) == count, st
        return {"bookingReference": conf["bookingReference"], "tripId": trip,
                "tickets": [t["ticketCode"] for t in st["tickets"]]}
    raise RuntimeError(f"no free seats on {trip}")


phone = "0915" + str(secrets.randbelow(1000000)).zfill(6)
staff, staff_email = make("STAFF", "staff", "0916" + str(secrets.randbelow(1000000)).zfill(6))
passenger, passenger_email = make("PASSENGER", "pax", phone)
first = paid_booking(passenger, T501, S0, S3, list(range(10, 30)), 2, ["Nguyễn Minh An", "Trần Thu Bình"])
second = paid_booking(passenger, T504, S1, S3, list(range(100, 124)), 1, ["Lê Quốc Cường"])
with open(CREDS, "w", encoding="utf-8") as f:
    json.dump({"staff": staff_email, "passenger": passenger_email, "password": PASSWORD}, f)
with open(OUT, "w", encoding="utf-8") as f:
    json.dump({"run": RUN, "phone": phone, "bookings": [first, second]}, f, ensure_ascii=False, indent=1)
print(json.dumps({"run": RUN, "phoneSpaced": f"{phone[:4]} {phone[4:7]}-{phone[7:]}", "bookings": [first, second]},
                 ensure_ascii=False))
