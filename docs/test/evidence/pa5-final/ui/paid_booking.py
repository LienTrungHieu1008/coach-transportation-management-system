"""Create a paid Booking for an existing test account on a disposable stack (precondition for UI checks).
Usage: QA_PW=... python -I paid_booking.py <base> <project> <email> <trip> <from> <to> <seat_numbers comma>
The VNPay TMN/secret are the QA-only values the stack was started with (read from the container, never printed)."""
import hashlib, hmac, json, os, subprocess, sys, time, urllib.parse, urllib.request, urllib.error, uuid
from datetime import datetime, timedelta, timezone
BASE, PROJECT, EMAIL, TRIP, FRM, TO, SEATS = sys.argv[1:8]
env = lambda k: subprocess.run(["docker", "compose", "-p", PROJECT, "exec", "-T", "backend", "printenv", k], capture_output=True, text=True).stdout.strip()
TMN, SECRET = env("VNPAY_TMN_CODE"), env("VNPAY_HASH_SECRET")
cookie = [None]; csrf = [None]
def call(m, p, body=None, headers=None):
    req = urllib.request.Request(BASE + p, data=json.dumps(body).encode() if body is not None else None, method=m)
    if body is not None: req.add_header("Content-Type", "application/json")
    if cookie[0]: req.add_header("Cookie", cookie[0])
    if m != "GET" and csrf[0]: req.add_header("X-CSRF-TOKEN", csrf[0])
    for k, v in (headers or {}).items(): req.add_header(k, v)
    try:
        with urllib.request.urlopen(req) as r: s, h, t = r.status, r.headers, r.read().decode()
    except urllib.error.HTTPError as e: s, h, t = e.code, e.headers, e.read().decode()
    c = h.get("Set-Cookie")
    if c and c.startswith("SESSION="): cookie[0] = c.split(";", 1)[0]
    return s, (json.loads(t) if t else {})
csrf[0] = call("GET", "/api/session/csrf")[1]["token"]
assert call("POST", "/api/v1/auth/login", {"email": EMAIL, "password": os.environ["QA_PW"]})[0] == 200
csrf[0] = call("GET", "/api/session/csrf")[1]["token"]
P5 = "21000000-0000-4000-8000-000000000"
sel = {"tripId": P5 + TRIP, "fromStopId": P5 + FRM, "toStopId": P5 + TO,
       "seats": [{"physicalSeatId": f"21000000-0000-4000-8000-{1000 + int(n):012d}", "travellerName": f"Hành khách {n}"} for n in SEATS.split(",")]}
s, pv = call("POST", "/api/v1/bookings/preview", sel); assert s == 200, (s, pv)
s, b = call("POST", "/api/v1/bookings", dict(sel, expectedTotalAmountVnd=pv["totalAmountVnd"]), {"Idempotency-Key": str(uuid.uuid4())}); assert s == 201, (s, b)
s, a = call("POST", f"/api/v1/bookings/{b['bookingId']}/payment-attempts", headers={"Idempotency-Key": str(uuid.uuid4())}); assert s == 201, (s, a)
f = {"vnp_TmnCode": TMN, "vnp_TxnRef": a["reference"], "vnp_Amount": str(a["amountVnd"] * 100), "vnp_ResponseCode": "00",
     "vnp_TransactionStatus": "00", "vnp_TransactionNo": str(int(time.time())), "vnp_PayDate": datetime.now(timezone(timedelta(hours=7))).strftime("%Y%m%d%H%M%S")}
canon = "&".join(f"{urllib.parse.quote_plus(k)}={urllib.parse.quote_plus(v)}" for k, v in sorted(f.items()))
f["vnp_SecureHash"] = hmac.new(SECRET.encode(), canon.encode(), hashlib.sha512).hexdigest()
with urllib.request.urlopen(f"{BASE}/api/v1/payments/vnpay/ipn?{urllib.parse.urlencode(f)}") as r: print("IPN", json.loads(r.read())["RspCode"])
st = call("GET", f"/api/v1/bookings/{b['bookingId']}/payment-status")[1]
print(json.dumps({"bookingReference": b.get("bookingReference"), "bookingStatus": st["bookingStatus"], "tickets": [t["ticketCode"] for t in st["tickets"]], "total": pv["totalAmountVnd"]}, ensure_ascii=False))
