"""CTMS-21 smoke check against the isolated local tourism demo (no external payment call)."""
import hashlib
import hmac
import json
import uuid
from datetime import datetime, timedelta
from http.cookiejar import CookieJar
from urllib.parse import urlencode
from urllib.request import build_opener, HTTPCookieProcessor, Request
from zoneinfo import ZoneInfo

BASE = "http://127.0.0.1:18494"
VN = ZoneInfo("Asia/Ho_Chi_Minh")
day = datetime.now(VN).date() + timedelta(days=1)
client = build_opener(HTTPCookieProcessor(CookieJar()))
csrf = None


def call(path, body=None, method="GET", key=False, expected=200):
    headers = {"Accept": "application/json"}
    if body is not None:
        headers["Content-Type"] = "application/json"
    if csrf:
        headers["X-CSRF-TOKEN"] = csrf
    if key:
        headers["Idempotency-Key"] = str(uuid.uuid4())
    request = Request(BASE + path, None if body is None else json.dumps(body).encode(), headers, method=method)
    with client.open(request, timeout=20) as response:
        assert response.status == expected, (path, response.status)
        content = response.read()
        return json.loads(content) if content else None


catalogue = call("/api/v1/stops")["items"]
assert len(catalogue) == 15
stops = {s["name"].split(" - ")[0]: s["id"] for s in catalogue}
assert len(stops) == 15


def segment(origin, dest):
    return {"fromStopId": stops[origin], "toStopId": stops[dest]}


def search(origin, dest, date=day):
    result = call("/api/v1/trips?" + urlencode(dict(segment(origin, dest), boardingDate=date)))["items"]
    assert len(result) == 3, (origin, dest, date, result)
    assert all(t["fromStop"]["id"] == stops[origin] and t["toStop"]["id"] == stops[dest] for t in result)
    assert len({t["boardingTime"] for t in result}) == 3
    return result


destinations = {
    "TP.HCM": ["Bảo Lộc", "Đà Lạt", "La Gi", "Phan Thiết", "Phan Rang", "Vĩnh Hy", "Nha Trang", "Vũng Tàu"],
    "Cần Thơ": ["Long Xuyên", "Châu Đốc", "TP.HCM"],
    "Đà Nẵng": ["Huế", "Tam Kỳ", "Nha Trang"],
}
for offset in range(14):
    for origin, targets in destinations.items():
        for dest in targets:
            search(origin, dest, day + timedelta(days=offset))
print("PASS: 196 searches, 14 days, 8/3/3 destinations, 3 departures each")

trips = search("TP.HCM", "Đà Lạt")


def trip_data(trip, origin, dest, suffix=""):
    return call("/api/v1/trips/" + trip["tripId"] + suffix + "?" + urlencode(segment(origin, dest)))


def local(value):
    return datetime.fromisoformat(value).astimezone(VN)


for trip, capacity, fare in zip(trips, [29, 16, 29], [245000, 275000, 305000]):
    detail = trip_data(trip, "TP.HCM", "Đà Lạt")
    assert detail["selectedSegment"]["fareAmountVnd"] == fare
    assert len(trip_data(trip, "TP.HCM", "Đà Lạt", "/seat-availability")["layout"]["seats"]) == capacity
    print(local(trip["boardingTime"]), local(trip["alightingTime"]), fare, capacity)

overnight = trips[-1]
middle = trip_data(overnight, "Bảo Lộc", "Đà Lạt")["selectedSegment"]
assert local(middle["boardingTime"]).date() == day + timedelta(days=1)
assert local(middle["boardingTime"]).strftime("%H:%M") == "02:30"
assert middle["fareAmountVnd"] == 125000
assert overnight["tripId"] in {t["tripId"] for t in search("Bảo Lộc", "Đà Lạt", day + timedelta(days=1))}
print("PASS: overnight intermediate boarding 02:30 next day, 125000 VND")

csrf = call("/api/session/csrf")["token"]
email = "tourism." + uuid.uuid4().hex + "@example.invalid"
password = "TourismDemo!2026"
call("/api/v1/auth/register", {"fullName": "Tourism Demo", "email": email, "phone": "09" + str(uuid.uuid4().int % 100000000).zfill(8),
                              "password": password, "confirmPassword": password}, "POST", expected=201)
call("/api/v1/auth/login", {"email": email, "password": password}, "POST")
csrf = call("/api/session/csrf")["token"]
trip = trips[0]
availability = trip_data(trip, "Bảo Lộc", "Đà Lạt", "/seat-availability")
seat = next(s["physicalSeatId"] for s in availability["seats"] if s["status"] == "FREE")
selection = dict(segment("Bảo Lộc", "Đà Lạt"), tripId=trip["tripId"],
                 seats=[{"physicalSeatId": seat, "travellerName": "Tourism Demo"}])
preview = call("/api/v1/bookings/preview", selection, "POST")
assert preview["totalAmountVnd"] == 95000
booking = call("/api/v1/bookings", dict(selection, expectedTotalAmountVnd=95000), "POST", key=True, expected=201)


def seat_status(origin, dest):
    return next(s["status"] for s in trip_data(trip, origin, dest, "/seat-availability")["seats"] if s["physicalSeatId"] == seat)


assert seat_status("TP.HCM", "Đà Lạt") == "UNAVAILABLE"
assert seat_status("Bảo Lộc", "Đà Lạt") == "UNAVAILABLE"
assert seat_status("TP.HCM", "Bảo Lộc") == "FREE"
print("PASS: hold on Bảo Lộc → Đà Lạt blocks overlapping full segment; adjacent leg free")

booking_path = "/api/v1/bookings/" + booking["bookingId"]
attempt = call(booking_path + "/payment-attempts", method="POST", key=True, expected=201)
fields = {"vnp_TmnCode": "DEMOCTMS", "vnp_TxnRef": attempt["reference"], "vnp_Amount": str(attempt["amountVnd"] * 100),
          "vnp_ResponseCode": "00", "vnp_TransactionStatus": "00", "vnp_TransactionNo": str(uuid.uuid4().int % 10**12),
          "vnp_PayDate": datetime.now(VN).strftime("%Y%m%d%H%M%S")}
fields["vnp_SecureHash"] = hmac.new(b"ctms21-local-simulation", urlencode(sorted(fields.items())).encode(), hashlib.sha512).hexdigest()
assert call("/api/v1/payments/vnpay/ipn?" + urlencode(fields))["RspCode"] == "00"
history = call(booking_path)
assert history["booking"]["bookingStatus"] == "Confirmed"
assert history["booking"]["journey"]["key"] == dict(segment("Bảo Lộc", "Đà Lạt"), tripId=trip["tripId"])
assert history["booking"]["totalAmountVnd"] == 95000
assert history["seats"][0]["ticket"]["status"] == "Valid"
assert history["seats"][0]["physicalSeatId"] == seat
print("PASS: simulated signed IPN, confirmed booking and valid ticket preserve real segment/seat")
