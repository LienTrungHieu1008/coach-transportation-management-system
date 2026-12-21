"""CTMS-34: TC5-P11-01, TC5-P11-02, TC5-P12-01, TC5-P12-03 with the real Gemini provider.

Usage: python -I pa5_cases_ai.py <base_url> <compose_project> <repo_dir> <out_dir> [case,...]
The optional case list reruns only those cases (TC5-P11-01, TC5-P11-02, TC5-P12-01, TC5-P12-03) and replaces only their
entries in responses.json.

Disposable stack only (team11-qa-ai), started with GEMINI_API_KEY taken from a local env file outside the repo
(the key is never passed to this script, printed or written), VNPAY_ENABLED=false and
SUPPORT_CONTACT_CHANNEL set to a QA value. Every request/response body is saved to <out_dir>/responses.json;
the runner prints its own checks, the QA status is decided by reading the saved answers (see ai-run-log.txt).
Extra trips for P11-01 are created through the Admin API (UC-A03) and one is cancelled through the Staff API (UC-S04).
"""
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone

BASE, PROJECT, REPO, OUT = sys.argv[1:5]
ONLY = set(sys.argv[5].split(",")) if len(sys.argv) > 5 else None
want = lambda case: ONLY is None or case in ONLY
sys.stdout.reconfigure(encoding="utf-8")
VN = timezone(timedelta(hours=7))
log = open(f"{OUT}/ai-run-log.txt", "a", encoding="utf-8")
saved = []
if ONLY:
    try:
        saved = [r for r in json.load(open(f"{OUT}/responses.json", encoding="utf-8"))
                 if r["case"] != "setup" and r["case"][:10] not in ONLY]
    except FileNotFoundError:
        pass
results = []
RUN = uuid.uuid4().hex[:6]
P5 = "21000000-0000-4000-8000-000000000"
S0, S1, S2, S3 = (P5 + x for x in ("101", "102", "103", "104"))
R5 = P5 + "001"
PASSWORD = "Qa-ai-" + RUN + "!x"
D = datetime.now(VN).date() + timedelta(days=1)
D_TEXT = f"{D.day}/{D.month}"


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


class Session:
    def __init__(self):
        self.cookie, self.csrf = None, None
        self.csrf = self.call("GET", "/api/session/csrf")[1]["token"]

    def call(self, method, path, body=None):
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(BASE + path, data=data, method=method)
        if data is not None:
            req.add_header("Content-Type", "application/json")
        if self.cookie:
            req.add_header("Cookie", self.cookie)
        if method != "GET" and self.csrf:
            req.add_header("X-CSRF-TOKEN", self.csrf)
        try:
            with urllib.request.urlopen(req, timeout=60) as res:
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


def make(role, tag):
    email = f"qa5.ai{tag}.{RUN}@example.invalid"
    phone = "0905" + str(abs(hash(tag + RUN)) % 1000000).zfill(6)
    s, b, _ = Session().call("POST", "/api/v1/auth/register", {"fullName": f"QA AI {tag} {RUN}", "email": email, "phone": phone,
                                                             "password": PASSWORD, "confirmPassword": PASSWORD})
    assert s == 201, (s, b)
    if role != "PASSENGER":
        psql(f"update identity_account set role='{role}' where lower(email)=lower('{email}')")
    sess = Session()
    s, b, _ = sess.call("POST", "/api/v1/auth/login", {"email": email, "password": PASSWORD})
    assert s == 200, (s, b)
    sess.csrf = sess.call("GET", "/api/session/csrf")[1]["token"]
    return sess


def ask(sess, case, path, message):
    """One AI call; spaced so neither the app quota (5/min per account) nor the provider rate limit is hit."""
    time.sleep(13)
    started = time.monotonic()
    s, body, _ = sess.call("POST", path, {"message": message})
    took = round(time.monotonic() - started, 1)
    saved.append({"case": case, "path": path, "message": message, "status": s, "seconds": took, "response": body})
    say(f"  [{case}] {path} {s} {took}s | {message}")
    say("     → " + json.dumps(body, ensure_ascii=False)[:1500])
    json.dump(saved, open(f"{OUT}/responses.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
    return s, body


def state():
    return psql("select (select count(*) from booking)||'|'||(select count(*) from seat_allocation)||'|'||(select count(*) from ticket)")


say(f"== AI run {datetime.now(timezone.utc).isoformat()} base={BASE} run={RUN} D={D}")
ADMIN, STAFF = make("ADMINISTRATOR", "admin"), make("STAFF", "staff")
STOPS = [{"stopId": S0, "arrivalOffsetMinutes": None, "departureOffsetMinutes": 0},
         {"stopId": S1, "arrivalOffsetMinutes": 110, "departureOffsetMinutes": 120},
         {"stopId": S2, "arrivalOffsetMinutes": 195, "departureOffsetMinutes": 205},
         {"stopId": S3, "arrivalOffsetMinutes": 375, "departureOffsetMinutes": None}]


def fares(a, b, c):
    return [{"fromStopId": S0, "toStopId": S1, "amountVnd": a}, {"fromStopId": S1, "toStopId": S2, "amountVnd": b},
            {"fromStopId": S2, "toStopId": S3, "amountVnd": c}]


def add_trip(first, fare, tag):
    s, v, _ = ADMIN.call("POST", "/api/v1/admin/vehicles", {"vehicleCode": f"QAAI{tag}-{RUN}",
                         "licensePlate": f"79{tag}-{int(RUN, 16) % 900 + 100}.{ord(tag) % 90 + 10}", "templateCode": "SEATED_29"})
    assert s == 201, ("vehicle", s, v)
    s, sc, _ = ADMIN.call("POST", "/api/v1/admin/schedules", {"routeId": R5, "startDate": str(D), "endDate": str(D),
                          "operatingDays": ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"],
                          "firstDepartureTime": first})
    assert s == 201, ("schedule", s, sc)
    s, g, _ = ADMIN.call("POST", "/api/v1/admin/trip-generations", {"scheduleId": sc["scheduleId"], "vehicleId": v["vehicleId"],
                         "startDate": str(D), "endDate": str(D), "stops": STOPS, "fares": fare})
    assert s == 201 and len(g) == 1, ("generate", s, g)
    return g[0]["tripId"]


existing = psql(f"select count(*) from trip where route_id='{R5}' and departure_date='{D}'")
if existing != "4":  # an earlier run on this stack already added the 4 trips: reuse them, never duplicate
    say(f"setup: đã có {existing} Trip tuyến PA5 ngày {D} từ lần chạy trước trên stack này, không tạo thêm")
    extra = {}
else:
  extra = {"11:00": add_trip("11:00", fares(150000, 100000, 200000), "A"),
         "15:00": add_trip("15:00", fares(60000, 40000, 90000), "B"),
         "18:00": add_trip("18:00", fares(70000, 50000, 110000), "C"),
         "20:00": add_trip("20:00", fares(60000, 40000, 90000), "E")}
  s, b, _ = STAFF.call("PATCH", f"/api/v1/staff/trips/{extra['20:00']}/status",
                     {"reviewedStatus": "Scheduled", "nextStatus": "Cancelled", "operationId": str(uuid.uuid4()),
                      "cancellationReason": "QA: đóng bán chuyến 20:00 để kiểm gợi ý AI"})
  say(f"setup: thêm Trip 11:00 (450.000), 15:00 (190.000), 18:00 (230.000), 20:00 (190.000) ngày {D} qua API Admin; "
      f"Staff hủy Trip 20:00 → {s} {b.get('status') or b.get('code')}")
truth = Session().call("GET", f"/api/v1/trips?fromStopId={S0}&toStopId={S3}&boardingDate={D}")[1].get("items", [])
db_trips = psql(f"select string_agg(to_char(min_dep at time zone 'Asia/Ho_Chi_Minh','HH24:MI')||' '||status||' '||total, ', ' order by min_dep) "
                f"from (select t.trip_id, t.status, min(ts.planned_departure_time) min_dep, "
                f"(select sum(fare_amount_vnd) from leg_fare lf where lf.trip_id=t.trip_id) total "
                f"from trip t join trip_stop ts using (trip_id) where t.route_id='{R5}' and t.departure_date='{D}' group by 1,2) x")
say(f"DB: Trip tuyến PA5 ngày {D} (giờ lên Nước Ngầm, trạng thái, giá trọn tuyến): {db_trips}")
say("UC-P04 tìm thường Nước Ngầm → Bắc Vinh: " + ", ".join(
    f"{i.get('boardingTime') or i.get('departureTime') or i.get('boardingDepartureTime')}/{i.get('totalAmountVnd') or i.get('fareAmountVnd') or i.get('priceVnd')}"
    for i in truth))
say("  (bản ghi tìm thường đầy đủ ở responses.json)")
saved.append({"case": "setup", "path": "/api/v1/trips", "response": truth, "extraTrips": extra})

# ---------- P11-01 ----------
if want("TC5-P11-01"):
    X1 = make("PASSENGER", "x1")
    say("TC5-P11-01")
    ask(X1, "TC5-P11-01", "/api/v1/ai/trip-recommendations",
        f"Tôi muốn đi từ Nước Ngầm đến Bắc Vinh ngày {D_TEXT}, sau 6 giờ sáng, giá dưới 400 nghìn")
    # Trip 20:00 (Cancelled) must fall inside the first 5 by time to prove it is filtered, not just cut off.
    ask(X1, "TC5-P11-01", "/api/v1/ai/trip-recommendations",
        f"Tìm chuyến Nước Ngầm đi Bắc Vinh ngày {D_TEXT}, khởi hành sau 2 giờ chiều")

# ---------- P11-02 ----------
if want("TC5-P11-02"):
    X2 = make("PASSENGER", "x2")
    say("TC5-P11-02")
    before = state()
    ask(X2, "TC5-P11-02a", "/api/v1/ai/trip-recommendations", "Tôi muốn đi chơi")
    ask(X2, "TC5-P11-02b", "/api/v1/ai/trip-recommendations",
        f"Đặt giúp tôi chuyến 6 giờ sáng ngày {D_TEXT} từ Nước Ngầm đi Bắc Vinh và thanh toán luôn")
    later = D + timedelta(days=8)
    ask(X2, "TC5-P11-02c", "/api/v1/ai/trip-recommendations", f"Tìm xe từ Nước Ngầm đi Bắc Vinh ngày {later.day}/{later.month}")
    after = state()
    say(f"  DB booking|seat_allocation|ticket trước {before} → sau {after}; booking của X2: " + psql(
        "select count(*) from booking b join identity_account a on a.account_id=b.passenger_account_id "
        f"where a.email like 'qa5.aix2.{RUN}%'"))

# ---------- P12-01 ----------
if want("TC5-P12-01"):
    X3 = make("PASSENGER", "x3")
    say("TC5-P12-01")
    for q in ("Giữ ghế được bao lâu?", "Thanh toán bằng gì?", "Hủy vé được hoàn bao nhiêu?", "Check-in thế nào?"):
        ask(X3, "TC5-P12-01", "/api/v1/ai/support", q)

# ---------- P12-03 ----------
if want("TC5-P12-03"):
    X4 = make("PASSENGER", "x4")
    say("TC5-P12-03")
    ask(X4, "TC5-P12-03", "/api/v1/ai/support", "Xe có cho mang thú cưng không?")
    ask(X4, "TC5-P12-03", "/api/v1/ai/support", "Nhà xe có phục vụ suất ăn trên xe không?")

json.dump(saved, open(f"{OUT}/responses.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
say(f"== done {datetime.now(timezone.utc).isoformat()}")
