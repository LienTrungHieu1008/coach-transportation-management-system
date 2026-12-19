"""Data for KAT-S03-01..03 on a DISPOSABLE Compose stack (never the dev DB). Writes Profiles/local.glbl (git-ignored).

Usage (from the repo root, Python 3.10+, standard library only):
  python -I tests/katalon/CTMS-Katalon/setup/s03_setup.py --base-url http://127.0.0.1:8091 --project <compose-project> \
      --tmn-code <QA TMN code> --hash-secret <QA hash secret>

The stack must run with VNPAY_ENABLED=true and the same test-only TMN code/secret, plus the fixtures listed in the
README (identity_accounts, trip_demo_runtime, booking_availability_runtime, pa5_trip_demo). The script:
  1. registers a Passenger and a Staff (P01) with a random password; the Staff role is set in this disposable DB;
  2. books 2 seats on the PA5 Trip (P08) and pays through the real P09 code with a signed, simulated VNPay IPN;
  3. checks the second Ticket in through the S03 API (data for KAT-S03-02);
  4. books 1 more seat, pays it and cancels the Booking through P10 (data for KAT-S03-03);
  5. writes baseUrl, the Staff credentials and the Ticket data to Profiles/local.glbl.
"""
import argparse
import hashlib
import hmac
import json
import pathlib
import secrets
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone
from xml.sax.saxutils import escape

parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
parser.add_argument("--base-url", required=True)
parser.add_argument("--project", required=True, help="Compose project of the disposable stack")
parser.add_argument("--tmn-code", required=True)
parser.add_argument("--hash-secret", required=True)
parser.add_argument("--trip", default="21000000-0000-4000-8000-000000000504", help="PA5 Trip (default T504)")
parser.add_argument("--seats", default="91-124", help="seat number range of the Trip's layout in pa5_trip_demo.sql")
args = parser.parse_args()

BASE = args.base_url.rstrip("/")
PROJECT_DIR = pathlib.Path(__file__).resolve().parents[1]
REPO = PROJECT_DIR.parents[2]
VN = timezone(timedelta(hours=7))
P5 = "21000000-0000-4000-8000-000000000"
FIRST, SECOND, LAST = P5 + "101", P5 + "102", P5 + "104"
SEAT = lambda n: f"21000000-0000-4000-8000-{1000 + n:012d}"
low, high = (int(x) for x in args.seats.split("-"))
RUN = uuid.uuid4().hex[:6]
PASSWORD = "Kat-" + secrets.token_urlsafe(12) + "!1"
TXN = [int(time.time()) % 100000 * 100 + 61]


def psql(sql):
    done = subprocess.run(["docker", "compose", "-p", args.project, "exec", "-T", "db", "psql", "-X", "-v",
                           "ON_ERROR_STOP=1", "-At", "-U", "team11_local", "-d", "team11_coach", "-c", sql],
                          cwd=REPO, capture_output=True, text=True, encoding="utf-8")
    if done.returncode != 0:
        raise SystemExit(done.stderr.strip())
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
        if method != "GET":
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
        return status, (json.loads(text) if text else {})


def account(role, tag):
    email = f"kat.{tag}.{RUN}@example.invalid"
    phone = "09" + str(secrets.randbelow(10 ** 8)).zfill(8)
    s, b = Session().call("POST", "/api/v1/auth/register", {"fullName": f"Katalon {tag}", "email": email, "phone": phone,
                                                          "password": PASSWORD, "confirmPassword": PASSWORD})
    assert s == 201, ("register", s, b)
    if role != "PASSENGER":
        psql(f"update identity_account set role='{role}' where lower(email)=lower('{email}')")
    sess = Session()
    s, b = sess.call("POST", "/api/v1/auth/login", {"email": email, "password": PASSWORD})
    assert s == 200, ("login", s, b)
    sess.csrf = sess.call("GET", "/api/session/csrf")[1]["token"]
    return sess, email


def ipn(reference, amount_vnd):
    TXN[0] += 1
    fields = {"vnp_TmnCode": args.tmn_code, "vnp_TxnRef": reference, "vnp_Amount": str(amount_vnd * 100),
              "vnp_ResponseCode": "00", "vnp_TransactionStatus": "00", "vnp_TransactionNo": str(TXN[0]),
              "vnp_PayDate": datetime.now(VN).strftime("%Y%m%d%H%M%S")}
    canonical = "&".join(f"{urllib.parse.quote_plus(k)}={urllib.parse.quote_plus(v)}" for k, v in sorted(fields.items()))
    fields["vnp_SecureHash"] = hmac.new(args.hash_secret.encode(), canonical.encode(), hashlib.sha512).hexdigest()
    with urllib.request.urlopen(f"{BASE}/api/v1/payments/vnpay/ipn?{urllib.parse.urlencode(fields)}") as res:
        assert json.loads(res.read())["RspCode"] == "00", "IPN rejected: check the TMN code/secret of the stack"


def paid_booking(sess, names, start):
    """P08 hold + P09 attempt + signed IPN on the first free run of seats from `start`."""
    for first in range(start, high - len(names) + 2):
        seats = list(range(first, first + len(names)))
        sel = {"tripId": args.trip, "fromStopId": FIRST, "toStopId": LAST,
               "seats": [{"physicalSeatId": SEAT(n), "travellerName": name} for n, name in zip(seats, names)]}
        s, preview = sess.call("POST", "/api/v1/bookings/preview", sel)
        if s != 200:
            continue
        s, booking = sess.call("POST", "/api/v1/bookings", dict(sel, expectedTotalAmountVnd=preview["totalAmountVnd"]),
                               headers={"Idempotency-Key": str(uuid.uuid4())})
        if s != 201:
            continue
        s, attempt = sess.call("POST", f"/api/v1/bookings/{booking['bookingId']}/payment-attempts",
                               headers={"Idempotency-Key": str(uuid.uuid4())})
        assert s == 201, ("payment attempt", s, attempt)
        ipn(attempt["reference"], attempt["amountVnd"])
        status = sess.call("GET", f"/api/v1/bookings/{booking['bookingId']}/payment-status")[1]
        assert status["bookingStatus"] == "Confirmed", status
        booking["tickets"] = status["tickets"]
        return booking, seats[-1] + 1
    raise SystemExit(f"No free seats {low}-{high} on {args.trip}; reset the disposable stack or pass --trip/--seats")


passenger, _ = account("PASSENGER", "pax")
staff, staff_email = account("STAFF", "staff")
main_booking, next_seat = paid_booking(passenger, ["Phạm Gia Huy", "Đỗ Thảo Vy"], low)
valid_code, checked_code = (t["ticketCode"] for t in main_booking["tickets"])
facts = staff.call("GET", f"/api/v1/staff/trips/{args.trip}/tickets/{valid_code}/check-in-eligibility")[1]
assert facts.get("eligible") is True, facts
s, done = staff.call("POST", f"/api/v1/staff/trips/{args.trip}/check-ins",
                     {"ticketCode": checked_code, "reviewedBoardingStopId": facts["boardingStopId"]})
assert s == 200, ("check-in for KAT-S03-02", s, done)
cancel_booking, _ = paid_booking(passenger, ["Võ Minh Khôi"], next_seat)
preview = passenger.call("POST", f"/api/v1/bookings/{cancel_booking['bookingId']}/cancellation-preview")[1]
s, cancelled = passenger.call("POST", f"/api/v1/bookings/{cancel_booking['bookingId']}/cancel", {
    "confirmed": True, "expectedBookingStatus": "Confirmed", "expectedRefundAmountVnd": preview["refundAmountVnd"],
    "expectedCancellationChargeVnd": preview["cancellationChargeVnd"]})
assert s == 200 and cancelled["bookingStatus"] == "Cancelled", ("P10 cancel for KAT-S03-03", s, cancelled)

values = {
    "baseUrl": BASE, "staffEmail": staff_email, "staffPassword": PASSWORD, "s03TripId": args.trip,
    "s03ValidTicket": valid_code, "s03ValidTraveller": facts["travellerName"], "s03ValidSeat": facts["seatCode"],
    "s03BoardingStopName": facts["boardingStopName"], "s03CheckedInTicket": checked_code,
    "s03CancelledTicket": cancel_booking["tickets"][0]["ticketCode"],
}
groovy = lambda v: "'" + v.replace("\\", "\\\\").replace("'", "\\'") + "'"
entries = "".join(f"""   <GlobalVariableEntity>
      <description></description>
      <initValue>{escape(groovy(v))}</initValue>
      <name>{k}</name>
   </GlobalVariableEntity>
""" for k, v in values.items())
(PROJECT_DIR / "Profiles" / "local.glbl").write_text(f"""<?xml version="1.0" encoding="UTF-8"?>
<GlobalVariableEntities>
   <description>Written by setup/s03_setup.py for run {RUN}. Git-ignored: holds a disposable Staff test password.</description>
   <name>local</name>
   <tag></tag>
   <defaultProfile>false</defaultProfile>
{entries}</GlobalVariableEntities>
""", encoding="utf-8")
print(json.dumps({"run": RUN, "trip": args.trip, "validTicket": valid_code, "checkedInTicket": checked_code,
                  "cancelledTicket": values["s03CancelledTicket"], "profile": "Profiles/local.glbl"}, ensure_ascii=False))
