"""CTMS-34 runner: TC5 cases of UCs merged on main (P01-P03, P07-02, P08, A01, A02).

Usage: python -I pa5_cases_main.py <base_url> <compose_project> <repo_dir> <out_dir>
Disposable stack only (compose.yaml + combined fixtures incl. pa5_trip_demo.sql). Accounts are created
through the real P01 API; Staff/Administrator roles are then set directly in this disposable DB because
the product has no role-provisioning UI (UC: Staff/Admin accounts are provisioned separately).
"""
import json
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone

BASE, PROJECT, REPO, OUT = sys.argv[1:5]
sys.stdout.reconfigure(encoding="utf-8")
log = open(f"{OUT}/cases-run-log.txt", "a", encoding="utf-8")
results = []
RUN = uuid.uuid4().hex[:6]
P5 = "21000000-0000-4000-8000-000000000"
S0, S1, S2, S3 = (P5 + x for x in ("101", "102", "103", "104"))
TRIP501, TRIP502 = P5 + "501", P5 + "502"
SEAT = lambda n: f"21000000-0000-4000-8000-{1000 + n:012d}"   # PA5 seat n (501 uses 1..29, 502 uses 30..74)
PASSWORD = "Qa-pa5-" + RUN + "!x"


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


class Session:
    def __init__(self):
        self.cookie, self.csrf = None, None
        self.refresh_csrf()

    def call(self, method, path, body=None, headers=None, csrf=True, raw=None):
        data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
        req = urllib.request.Request(BASE + path, data=data, method=method)
        if data is not None:
            req.add_header("Content-Type", "application/json")
        if self.cookie:
            req.add_header("Cookie", self.cookie)
        if csrf and method != "GET" and self.csrf:
            req.add_header("X-CSRF-TOKEN", self.csrf)
        for k, v in (headers or {}).items():
            req.add_header(k, v)
        try:
            with urllib.request.urlopen(req, timeout=30) as res:
                status, hdrs, text = res.status, res.headers, res.read().decode()
        except urllib.error.HTTPError as err:
            status, hdrs, text = err.code, err.headers, err.read().decode()
        set_cookie = hdrs.get("Set-Cookie")
        if set_cookie and set_cookie.startswith("SESSION="):
            self.cookie = set_cookie.split(";", 1)[0]
        try:
            payload = json.loads(text) if text else None
        except ValueError:
            payload = text
        return status, payload, hdrs

    def refresh_csrf(self):
        s, b, _ = self.call("GET", "/api/session/csrf")
        self.csrf = b["token"] if s == 200 else None

    def login(self, email, password):
        s, b, h = self.call("POST", "/api/v1/auth/login", {"email": email, "password": password})
        if s == 200:
            self.refresh_csrf()
        return s, b, h

    def logout(self):
        s, b, _ = self.call("POST", "/api/v1/auth/logout")
        return s


def register(full_name, email, phone):
    s = Session()
    return s.call("POST", "/api/v1/auth/register", {"fullName": full_name, "email": email, "phone": phone,
                                                    "password": PASSWORD, "confirmPassword": PASSWORD})


def account(email):
    return psql(f"select account_id||'|'||role||'|'||status||'|'||left(password_hash,4) from identity_account "
                f"where lower(email)=lower('{email}')")


def make(role, tag):
    email = f"qa.{tag}.{RUN}@example.invalid"
    status, body, _ = register(f"QA {tag}", email, "0901000" + str(len(results)).zfill(3))
    assert status == 201, (status, body)
    if role != "PASSENGER":
        psql(f"update identity_account set role='{role}' where lower(email)=lower('{email}')")
    session = Session()
    s, b, _ = session.login(email, PASSWORD)
    assert s == 200 and b["role"] == role, (s, b)
    return email, session


def counts():
    return psql("select (select count(*) from booking)||','||(select count(*) from seat_allocation)")


say(f"== TC5 run {datetime.now(timezone.utc).isoformat()} base={BASE} run={RUN}")

# ---------------- P01 ----------------
email1 = f"qa.p01.{RUN}@example.invalid"
s, b, _ = register("QA P01 Passenger", email1, "0901000111")
anon = Session()
sess_status = anon.call("GET", "/api/v1/auth/session")[0]
acc = account(email1)
record("TC5-P01-01", s == 201 and acc.split("|")[1:3] == ["PASSENGER", "ACTIVE"] and acc.endswith("$2a$")
       and sess_status == 401, f"register {s}; DB {acc.split('|')[1:]}; no session created (GET session {sess_status})")
s2, b2, _ = register("Khác", email1.upper(), "0901000999")
record("TC5-P01-02", s2 == 409 and (b2 or {}).get("code") == "EMAIL_ALREADY_REGISTERED" and account(email1) == acc,
       f"{s2} {(b2 or {}).get('code')}; original account unchanged")
bad = []
for body in ({"fullName": "", "email": f"x1.{RUN}@example.invalid", "phone": "0901", "password": PASSWORD, "confirmPassword": PASSWORD},
             {"fullName": "QA", "email": f"x2.{RUN}@example.invalid", "phone": "0901", "password": PASSWORD, "confirmPassword": PASSWORD + "z"},
             {"fullName": "QA", "email": "not-an-email", "phone": "0901", "password": PASSWORD, "confirmPassword": PASSWORD}):
    st, bd, _ = Session().call("POST", "/api/v1/auth/register", body)
    bad.append((st, (bd or {}).get("code"), [f["field"] for f in (bd or {}).get("fieldErrors", [])]))
st, bd, _ = Session().call("POST", "/api/v1/auth/register", {"fullName": "QA Role", "email": f"x3.{RUN}@example.invalid",
                                                            "phone": "0901000333", "password": PASSWORD,
                                                            "confirmPassword": PASSWORD, "role": "ADMINISTRATOR"})
role_acc = account(f"x3.{RUN}@example.invalid")
created = psql(f"select count(*) from identity_account where email in ('x1.{RUN}@example.invalid','x2.{RUN}@example.invalid')")
record("TC5-P01-03", all(x[0] == 400 for x in bad) and created == "0" and (not role_acc or role_acc.split("|")[1] == "PASSENGER"),
       f"invalid inputs {bad}; accounts created by invalid inputs={created}; body with role=ADMINISTRATOR → {st}, "
       f"role stored={role_acc.split('|')[1] if role_acc else 'none'}")

# ---------------- P02 ----------------
p_email, passenger = make("PASSENGER", "pax")
st_email, staff = make("STAFF", "staff")
ad_email, admin = make("ADMINISTRATOR", "admin")
roles = []
for sess in (passenger, staff, admin):
    s, b, _ = sess.call("GET", "/api/v1/auth/session")
    roles.append((s, b.get("role") if isinstance(b, dict) else None))
record("TC5-P02-01", roles == [(200, "PASSENGER"), (200, "STAFF"), (200, "ADMINISTRATOR")], f"session restore {roles}")
dis_email = f"qa.disabled.{RUN}@example.invalid"
register("QA Disabled", dis_email, "0901000444")
psql(f"update identity_account set status='DISABLED' where lower(email)=lower('{dis_email}')")
r = [Session().login(p_email, "wrong-password"), Session().login(f"nobody.{RUN}@example.invalid", PASSWORD),
     Session().login(dis_email, PASSWORD)]
record("TC5-P02-02", all(x[0] == 401 and x[1]["code"] == "LOGIN_FAILED" for x in r),
       f"wrong pw / unknown email / DISABLED → {[(x[0], x[1].get('code')) for x in r]} (same code, no disclosure)")

# P02-04: separate sessions per boundary; inactivity simulated in spring_session (server-authoritative timing)
def idle(sess_email, seconds):
    sess = Session()
    sess.login(sess_email, PASSWORD)
    acct = psql(f"select account_id from identity_account where lower(email)=lower('{sess_email}')")
    psql(f"update spring_session set last_access_time = (extract(epoch from now())*1000)::bigint - {seconds}*1000 "
         f"where principal_name='{acct}' and primary_id = (select primary_id from spring_session "
         f"where principal_name='{acct}' order by creation_time desc limit 1)")
    return sess.call("GET", "/api/v1/auth/session")[0]
b4 = [idle(p_email, 1795), idle(p_email, 1801), idle(st_email, 895), idle(st_email, 901)]
record("TC5-P02-04", b4 == [200, 401, 200, 401],
       f"Passenger idle 29:55 → {b4[0]}, 30:01 → {b4[1]}; Staff idle 14:55 → {b4[2]}, 15:01 → {b4[3]} (one session per boundary)")

# ---------------- P03 ----------------
out_email, outgoing = make("PASSENGER", "logout")
old_cookie, old_csrf = outgoing.cookie, outgoing.csrf
lo = outgoing.logout()
replay = Session()
replay.cookie, replay.csrf = old_cookie, old_csrf
after = replay.call("GET", "/api/v1/auth/session")[0]
record("TC5-P03-01", lo == 204 and after == 401, f"logout {lo}; replay old cookie GET session {after}")
before_stale = counts()
stale = replay.call("POST", "/api/v1/bookings/preview", {"tripId": TRIP501, "fromStopId": S0, "toStopId": S1,
                                                         "seats": [{"physicalSeatId": SEAT(1), "travellerName": "X"}]})
record("TC5-P03-03", stale[0] in (401, 403) and counts() == before_stale, f"POST with old cookie+CSRF → {stale[0]} {stale[1].get('code') if isinstance(stale[1], dict) else ''}")

# ---------------- P08 ----------------
before = counts()
sel = {"tripId": TRIP501, "fromStopId": S0, "toStopId": S1,
       "seats": [{"physicalSeatId": SEAT(1), "travellerName": "Nguyễn Văn An"},
                 {"physicalSeatId": SEAT(2), "travellerName": "Trần Thị Bình"}]}
s, preview, _ = passenger.call("POST", "/api/v1/bookings/preview", sel)
after_preview = counts()
key = str(uuid.uuid4())
s2, conf, _ = passenger.call("POST", "/api/v1/bookings", dict(sel, expectedTotalAmountVnd=preview["totalAmountVnd"]),
                             headers={"Idempotency-Key": key})
seats = urllib.request.urlopen(f"{BASE}/api/v1/trips/{TRIP501}/seat-availability?fromStopId={S0}&toStopId={S1}").read()
seat_state = {x["physicalSeatId"]: x["status"] for x in json.loads(seats)["seats"]}
exp_ok = False
if s2 == 201:
    exp_ok = (datetime.fromisoformat(conf["expiresAt"].replace("Z", "+00:00"))
              - datetime.fromisoformat(conf["serverTime"].replace("Z", "+00:00"))) == timedelta(minutes=10)
record("TC5-P08-01", s == 200 and before == after_preview and s2 == 201 and conf["status"] == "Pending"
       and conf["totalAmountVnd"] == 140000 and exp_ok and seat_state[SEAT(1)] == seat_state[SEAT(2)] == "UNAVAILABLE",
       f"preview {s} total={preview.get('totalAmountVnd')} DB unchanged={before == after_preview}; confirm {s2} "
       f"{conf.get('status')} {conf.get('bookingReference')} expiresAt-serverTime=10m:{exp_ok}; P07 seats 1,2 UNAVAILABLE")
booking_id = conf.get("bookingId")
# P07-02: half-open Segment
s12 = json.loads(urllib.request.urlopen(f"{BASE}/api/v1/trips/{TRIP501}/seat-availability?fromStopId={S1}&toStopId={S2}").read())
st12 = {x["physicalSeatId"]: x["status"] for x in s12["seats"]}
record("TC5-P07-02", seat_state[SEAT(1)] == "UNAVAILABLE" and st12[SEAT(1)] == "FREE",
       f"hold Stop0→1 on seat S01: Stop0→1 {seat_state[SEAT(1)]}, Stop1→2 {st12[SEAT(1)]}")
# P08-04 idempotency
s3, again, _ = passenger.call("POST", "/api/v1/bookings", dict(sel, expectedTotalAmountVnd=preview["totalAmountVnd"]),
                              headers={"Idempotency-Key": key})
n_same = psql(f"select count(*) from booking where booking_reference='{conf.get('bookingReference')}'")
s4, diff, _ = passenger.call("POST", "/api/v1/bookings", dict(sel, seats=[sel["seats"][0]], expectedTotalAmountVnd=70000),
                             headers={"Idempotency-Key": key})
record("TC5-P08-04", s3 == 201 and again.get("bookingId") == booking_id and again.get("expiresAt") == conf.get("expiresAt")
       and n_same == "1" and s4 == 409 and diff.get("code") == "IDEMPOTENCY_CONFLICT",
       f"resend same key/body → {s3} same bookingId={again.get('bookingId') == booking_id} same expiresAt="
       f"{again.get('expiresAt') == conf.get('expiresAt')}; DB bookings={n_same}; same key other body → {s4} {diff.get('code')}")
# P08-02 invalid selections
before = counts()
def seats_of(*ns, name="QA"):
    return [{"physicalSeatId": SEAT(n), "travellerName": name} for n in ns]
cases = {
    "0 ghế": dict(sel, seats=[]),
    "7 ghế": dict(sel, seats=seats_of(3, 4, 5, 6, 7, 8, 9)),
    "trùng ghế": dict(sel, seats=seats_of(3, 3)),
    "thiếu tên": dict(sel, seats=[{"physicalSeatId": SEAT(3), "travellerName": " "}]),
    "ghế xe khác (502)": dict(sel, seats=seats_of(40)),
}
res = {k: passenger.call("POST", "/api/v1/bookings/preview", v) for k, v in cases.items()}
unauth = Session().call("POST", "/api/v1/bookings/preview", dict(sel, seats=seats_of(3)))
staff_try = staff.call("POST", "/api/v1/bookings/preview", dict(sel, seats=seats_of(3)))
summary = {k: (v[0], v[1].get("code")) for k, v in res.items()}
record("TC5-P08-02", all(v[0] in (400, 422) for v in res.values()) and summary["ghế xe khác (502)"][1] == "SEAT_NOT_IN_LAYOUT"
       and unauth[0] == 401 and staff_try[0] == 403 and counts() == before,
       f"{summary}; anonymous {unauth[0]}; Staff {staff_try[0]}; no Booking/hold written")
# P08-03 concurrent same seat + stale price
p2_email, passenger2 = make("PASSENGER", "pax2")
race = dict(tripId=TRIP501, fromStopId=S0, toStopId=S2, seats=seats_of(10, name="Race"))
total = passenger.call("POST", "/api/v1/bookings/preview", race)[1]["totalAmountVnd"]
outcomes = []
def go(sess):
    outcomes.append(sess.call("POST", "/api/v1/bookings", dict(race, expectedTotalAmountVnd=total),
                              headers={"Idempotency-Key": str(uuid.uuid4())}))
threads = [threading.Thread(target=go, args=(x,)) for x in (passenger, passenger2)]
[t.start() for t in threads]
[t.join() for t in threads]
codes = sorted((o[0], o[1].get("code") if o[0] != 201 else "created") for o in outcomes)
price = passenger2.call("POST", "/api/v1/bookings", dict(tripId=TRIP501, fromStopId=S0, toStopId=S1,
                        seats=seats_of(11), expectedTotalAmountVnd=1), headers={"Idempotency-Key": str(uuid.uuid4())})
record("TC5-P08-03", codes == [(201, "created"), (409, "SEAT_CONFLICT")] and price[0] == 409 and price[1].get("code") == "PRICE_CHANGED",
       f"concurrent same seat Stop0→2: {codes}; stale expectedTotal → {price[0]} {price[1].get('code')}")

# P03-02: logout/login keeps Pending hold and expiry
exp_before = psql(f"select status||'|'||expires_at from booking where booking_id='{booking_id}'")
passenger.logout()
passenger = Session()
passenger.login(p_email, PASSWORD)
exp_after = psql(f"select status||'|'||expires_at from booking where booking_id='{booking_id}'")
record("TC5-P03-02", exp_before == exp_after and exp_before.startswith("Pending|"),
       f"before logout {exp_before}; after re-login {exp_after}; no new hold")

# ---------------- A01 ----------------
anon_admin = Session().call("GET", "/api/v1/admin/vehicles")[0]
pax_admin = passenger.call("GET", "/api/v1/admin/vehicles")[0]
s, cat, _ = admin.call("GET", "/api/v1/admin/vehicle-layout-templates")
caps = {t["templateCode"]: t["capacity"] for t in cat} if s == 200 else {}
made = {}
for i, (tpl, cap) in enumerate(sorted(caps.items())):
    sc, det, _ = admin.call("POST", "/api/v1/admin/vehicles", {"vehicleCode": f"QA-{RUN}-{i}", "licensePlate": f" 99q-{int(RUN, 16) % 900 + 100}.{i}{i} ",
                                                               "templateCode": tpl})
    made[tpl] = (sc, len(det.get("seats", [])) if sc == 201 else det.get("code"), det.get("licensePlate"), det.get("vehicleId"))
record("TC5-A01-01", caps == {"SEATED_29": 29, "SEATED_45": 45, "LIMO_16": 16, "SLEEPER_34": 34}
       and all(v[0] == 201 and v[1] == caps[k] for k, v in made.items()) and anon_admin == 401 and pax_admin == 403,
       f"catalog {caps}; created {{tpl: (status, seats, plate)}} = { {k: v[:3] for k, v in made.items()} }; anonymous {anon_admin}; Passenger {pax_admin}")
first = made.get("SEATED_29", (0, 0, "", None))
dup = admin.call("POST", "/api/v1/admin/vehicles", {"vehicleCode": f"QA-{RUN}-dup", "licensePlate": first[2].lower() + " ",
                                                    "templateCode": "SEATED_29"})
owned = admin.call("POST", "/api/v1/admin/vehicles", {"vehicleCode": f"QA-{RUN}-cap", "licensePlate": f"88Q-{int(RUN, 16) % 900 + 100}.77",
                                                      "templateCode": "SEATED_29", "capacity": 40})
unknown = admin.call("PATCH", f"/api/v1/admin/vehicles/{first[3]}", {"templateCode": "BUS_99"})
record("TC5-A01-02", dup[0] == 409 and dup[1].get("code") == "VEHICLE_LICENSE_PLATE_CONFLICT" and owned[0] == 400
       and unknown[0] == 422,
       f"duplicate plate (other case/space) → {dup[0]} {dup[1].get('code')}; server-owned capacity → {owned[0]} "
       f"{owned[1].get('code')}; unknown template → {unknown[0]} {unknown[1].get('code')}")
V16 = P5 + "203"   # LIMO_16 assigned to Trip 503
d0 = admin.call("GET", f"/api/v1/admin/vehicles/{V16}")[1]
ids0 = (d0.get("seatLayoutId"), sorted(x["physicalSeatId"] for x in d0.get("seats", [])))
st_patch = admin.call("PATCH", f"/api/v1/admin/vehicles/{V16}", {"templateCode": "SEATED_29"})
st_del = admin.call("DELETE", f"/api/v1/admin/vehicles/{V16}")
deact = admin.call("PATCH", f"/api/v1/admin/vehicles/{V16}", {"isActive": False})
d1 = admin.call("GET", f"/api/v1/admin/vehicles/{V16}")[1]
ids1 = (d1.get("seatLayoutId"), sorted(x["physicalSeatId"] for x in d1.get("seats", [])))
hold_inactive = passenger2.call("POST", "/api/v1/bookings/preview", {"tripId": P5 + "503", "fromStopId": S0, "toStopId": S1,
                                "seats": [{"physicalSeatId": SEAT(75), "travellerName": "QA"}]})
existing = psql(f"select status from booking where booking_id='{booking_id}'")
admin.call("PATCH", f"/api/v1/admin/vehicles/{V16}", {"isActive": True})
unused = made.get("LIMO_16", (0, 0, "", None))[3]
del_unused = admin.call("DELETE", f"/api/v1/admin/vehicles/{unused}")[0] if unused else None
record("TC5-A01-03", st_patch[0] == 409 and st_del[0] == 409 and deact[0] == 200 and ids0 == ids1
       and hold_inactive[0] in (409, 422) and existing == "Pending" and del_unused == 204,
       f"assigned vehicle: structural PATCH {st_patch[0]} {st_patch[1].get('code')}, DELETE {st_del[0]} {st_del[1].get('code')}; "
       f"deactivate {deact[0]}, layout/seat IDs stable={ids0 == ids1}; new hold on its Trip → {hold_inactive[0]} "
       f"{hold_inactive[1].get('code')}; existing Booking still {existing}; delete never-used vehicle → {del_unused}")

# ---------------- A02 ----------------
stops = [admin.call("POST", "/api/v1/admin/stops", {"name": f"QA Stop {RUN} {i}", "address": f"{i} Đường QA, TP.HCM", "active": True})
         for i in (1, 2)]
sids = [x[1].get("id") for x in stops]
route = admin.call("POST", "/api/v1/admin/routes", {"code": f"QA-{RUN}", "name": f"QA route {RUN}", "stopIds": sids, "active": True})
orders = [x.get("order") for x in route[1].get("stops", [])] if route[0] == 201 else []
record("TC5-A02-01", all(x[0] == 201 for x in stops) and route[0] == 201 and orders == [0, 1],
       f"stops {[x[0] for x in stops]}; route {route[0]} orders {orders}")
one = admin.call("POST", "/api/v1/admin/routes", {"code": f"QA-{RUN}-1", "name": "one", "stopIds": sids[:1], "active": True})
rep = admin.call("POST", "/api/v1/admin/routes", {"code": f"QA-{RUN}-2", "name": "rep", "stopIds": [sids[0], sids[0]], "active": True})
dupc = admin.call("POST", "/api/v1/admin/routes", {"code": f"QA-{RUN}", "name": "dup", "stopIds": sids, "active": True})
record("TC5-A02-02", one[0] == 422 and rep[0] == 422 and dupc[0] == 409 and dupc[1].get("code") == "ROUTE_CODE_CONFLICT",
       f"1 stop {one[0]} {one[1].get('code')}; repeated stop {rep[0]} {rep[1].get('code')}; duplicate code {dupc[0]} {dupc[1].get('code')}")
R5 = "21000000-0000-4000-8000-000000000001"
r5 = admin.call("GET", f"/api/v1/admin/routes/{R5}")[1]
r5_ids = [x["id"] for x in r5.get("stops", [])]
reorder = admin.call("PUT", f"/api/v1/admin/routes/{R5}", {"code": r5.get("code"), "name": r5.get("name"),
                                                         "stopIds": list(reversed(r5_ids)), "active": True})
rdel = admin.call("DELETE", f"/api/v1/admin/routes/{R5}")
record("TC5-A02-03", reorder[0] == 409 and rdel[0] == 409,
       f"PA5 route used by Trips: reorder {reorder[0]} {reorder[1].get('code')}; delete {rdel[0]} {rdel[1].get('code')}")
used = admin.call("GET", f"/api/v1/admin/stops/{sids[0]}")[1]
rename = admin.call("PUT", f"/api/v1/admin/stops/{sids[0]}", {"name": used["name"] + " X", "address": used["address"], "active": True})
sdel = admin.call("DELETE", f"/api/v1/admin/stops/{sids[0]}")
retire = admin.call("PUT", f"/api/v1/admin/stops/{sids[0]}", {"name": used["name"], "address": used["address"], "active": False})
record("TC5-A02-04", used.get("everUsed") is True and rename[0] == 409 and rename[1].get("code") == "STOP_ALREADY_USED"
       and sdel[0] == 409 and retire[0] == 200,
       f"everUsed={used.get('everUsed')}; rename {rename[0]} {rename[1].get('code')}; delete {sdel[0]} {sdel[1].get('code')}; "
       f"set inactive {retire[0]}")

# ---------------- P02-03 lockout (last: waits 5 minutes) ----------------
lock_email = f"qa.lock.{RUN}@example.invalid"
register("QA Lock", lock_email, "0901000555")
attempts = [Session().login(lock_email, "wrong-" + str(i)) for i in range(5)]
codes = [a[0] for a in attempts]
during = Session().login(lock_email, PASSWORD)
retry_after = during[2].get("Retry-After")
say(f"P02-03 waiting {int(retry_after or 300) + 2}s for restriction to end")
time.sleep(int(retry_after or 300) + 2)
after = Session().login(lock_email, PASSWORD)
fresh = [Session().login(lock_email, "wrong-again")[0]]
record("TC5-P02-03", codes == [401, 401, 401, 401, 429] and during[0] == 429 and after[0] == 200 and fresh == [401],
       f"5 wrong → {codes}; correct password during restriction → {during[0]} Retry-After={retry_after}; "
       f"after restriction → {after[0]}; next wrong after success → {fresh[0]} (counter reset, not locked)")

say(f"== summary: {sum(1 for r in results if r['status'].startswith('Pass'))}/{len(results)} Pass")
json.dump(results, open(f"{OUT}/cases-results.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
