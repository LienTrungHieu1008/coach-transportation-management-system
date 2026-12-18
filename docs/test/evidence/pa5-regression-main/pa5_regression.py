"""CTMS-32 regression runner: PA4 P04/P05/P07 cases + PR #24 PA5 cases against an integrated build.

Usage: python -I pa5_regression.py <base_url> <compose_project> <repo_dir> <out_dir>
Requires a disposable stack started from the repo with compose.yaml and the combined fixture seed
(identity_accounts, trip_demo_runtime, booking_availability_runtime, pa5_trip_demo).
Mutations (status/fare/seat) are applied and restored in that disposable DB only.
"""
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import date, datetime, timedelta, timezone

BASE, PROJECT, REPO, OUT = sys.argv[1:5]
VN = timezone(timedelta(hours=7))
A = "22222222-2222-4222-8222-222222222222"
B = "33333333-3333-4333-8333-333333333333"
C = "99999999-9999-4999-8999-999999999999"
DAY = "11111111-1111-4111-8111-111111111111"
NIGHT = "11111111-1111-4111-8111-111111111112"
P5 = "21000000-0000-4000-8000-000000000"
results = []
log = open(f"{OUT}/run-log.txt", "a", encoding="utf-8")
sys.stdout.reconfigure(encoding="utf-8")


def say(line):
    print(line)
    log.write(line + "\n")
    log.flush()


def psql(sql):
    cmd = ["docker", "compose", "-p", PROJECT, "exec", "-T", "db", "psql", "-X", "-v", "ON_ERROR_STOP=1",
           "-At", "-U", "team11_local", "-d", "team11_coach", "-c", sql]
    done = subprocess.run(cmd, cwd=REPO, capture_output=True, text=True, encoding="utf-8")
    if done.returncode != 0:
        raise RuntimeError(done.stderr.strip())
    return done.stdout.strip()


def get(path, name):
    req = urllib.request.Request(BASE + path)
    try:
        with urllib.request.urlopen(req, timeout=20) as res:
            status, headers, body = res.status, res.headers, res.read().decode("utf-8")
    except urllib.error.HTTPError as err:
        status, headers, body = err.code, err.headers, err.read().decode("utf-8")
    with open(f"{OUT}/{name}.json", "w", encoding="utf-8") as fh:
        fh.write(json.dumps({"url": path, "status": status, "cacheControl": headers.get("Cache-Control"),
                             "body": json.loads(body) if body else None}, ensure_ascii=False, indent=1))
    return status, headers.get("Cache-Control") or "", json.loads(body) if body else None


def record(case, ok, actual):
    results.append({"case": case, "status": "Pass" if ok else "Fail", "actual": actual})
    say(f"{case}: {'PASS' if ok else 'FAIL'} | {actual}")


def vn(ts):
    return datetime.fromisoformat(ts.replace("Z", "+00:00")).astimezone(VN).strftime("%Y-%m-%d %H:%M")


def search(fr, to, d, name, extra=""):
    return get(f"/api/v1/trips?fromStopId={fr}&toStopId={to}&boardingDate={d}{extra}", name)


def seats_of(body):
    labels = {s["physicalSeatId"]: s["label"] for s in body["layout"]["seats"]}
    return {labels[s["physicalSeatId"]]: (s["status"], s.get("expiresAt")) for s in body["seats"]}


def counts():
    return psql("select (select count(*) from booking)||','||(select count(*) from booking_seat)||','||"
                "(select count(*) from seat_allocation)")


D = date.fromisoformat(psql("select (now() at time zone 'Asia/Ho_Chi_Minh')::date + 1"))
seed_time = psql("select max(hold_created_at) + interval '8 minutes' from booking")
say(f"== regression run {datetime.now(timezone.utc).isoformat()} base={BASE} D={D} seedTime~{seed_time}")
before_counts = counts()

# ---------------- P07 time-sensitive first (B2 hold expires seed+2min) ----------------
s, cc, b = get(f"/api/v1/trips/{DAY}/seat-availability?fromStopId={A}&toStopId={B}", "TC-P07-01__AB")
st = seats_of(b) if s == 200 else {}
exp = {"A1": "FREE", "A2": "UNAVAILABLE", "B1": "UNAVAILABLE", "B2": "FREE", "C1": "FREE", "C2": "FREE"}
record("TC-P07-01", s == 200 and {k: v[0] for k, v in st.items()} == exp and "no-store" in cc,
       f"{s} A→B {dict((k, v[0]) for k, v in sorted(st.items()))} cache={cc}")
s, cc, b = get(f"/api/v1/trips/{DAY}/seat-availability?fromStopId={B}&toStopId={C}", "TC-P07-02__BC")
st = seats_of(b) if s == 200 else {}
s2, _, b2 = get(f"/api/v1/trips/{DAY}/seat-availability?fromStopId={A}&toStopId={C}", "TC-P07-02__AC")
st2 = seats_of(b2) if s2 == 200 else {}
ok = (s == 200 and st["A2"][0] == "FREE" and st["B1"][0] == "UNAVAILABLE" and st["B2"][0] == "UNAVAILABLE"
      and st["B2"][1] is not None and s2 == 200 and st2["A2"][0] == "UNAVAILABLE" and st2["B2"][0] == "UNAVAILABLE")
record("TC-P07-02", ok, f"B→C {dict((k, v[0]) for k, v in sorted(st.items()))} B2.expiresAt={st.get('B2', (0, 0))[1]}; "
       f"A→C A2={st2.get('A2', ('?',))[0]}")
b2_expiry = st.get("B2", (None, None))[1]

# ---------------- P04 ----------------
s, cc, b = search(A, B, D, "TC-P04-01__AB-D")
items = b.get("items", []) if s == 200 else []
record("TC-P04-01", s == 200 and [i["tripId"] for i in items] == [DAY, NIGHT]
       and [vn(i["boardingTime"])[-5:] for i in items] == ["09:00", "22:30"] and "no-store" in cc,
       f"{s} trips={[i['tripId'][-3:] for i in items]} boarding={[vn(i['boardingTime']) for i in items]} cache={cc}")
s, cc, b = search(A, C, D, "TC-P04-02__AC-D")
items = b.get("items", []) if s == 200 else []
record("TC-P04-02", s == 200 and len(items) == 2 and all(i["fareAmountVnd"] == 250000 for i in items),
       f"{s} fares={[i['fareAmountVnd'] for i in items]}")
s1, _, b1 = search(B, C, D + timedelta(days=1), "TC-P04-03__BC-D+1")
s2, _, b2 = search(B, C, D, "TC-P04-03__BC-D")
i1 = b1.get("items", []) if s1 == 200 else []
i2 = b2.get("items", []) if s2 == 200 else []
record("TC-P04-03", [i["tripId"] for i in i1] == [NIGHT] and [i["tripId"] for i in i2] == [DAY]
       and vn(i1[0]["boardingTime"])[-5:] == "00:30" and i1[0]["fareAmountVnd"] == 150000,
       f"D+1={[(i['tripId'][-3:], vn(i['boardingTime'])) for i in i1]} D={[i['tripId'][-3:] for i in i2]}")
s, _, b = search(A, B, D - timedelta(days=2), "TC-P04-04__AB-yesterday")
record("TC-P04-04", s == 422 and b.get("code") == "PAST_BOARDING_DATE", f"{s} {b.get('code')}")
r = [search(A, A, D, "TC-P04-05__AA"), search(C, A, D, "TC-P04-05__CA"),
     search("aaaaaaaa-0000-4000-8000-000000000000", B, D, "TC-P04-05__unknown-stop")]
record("TC-P04-05", r[0][0] == 422 and r[0][2]["code"] == "INVALID_SEGMENT" and r[1][0] == 422
       and r[1][2]["code"] == "INVALID_SEGMENT" and r[2][0] == 422 and r[2][2]["code"] == "STOP_NOT_SERVED",
       f"AA={r[0][0]} {r[0][2].get('code')}; CA={r[1][0]} {r[1][2].get('code')}; unknown={r[2][0]} {r[2][2].get('code')}")
s, _, b = search(A, B, D + timedelta(days=5), "TC-P04-06__AB-D+5")
record("TC-P04-06", s == 200 and b["items"] == [] and b["totalElements"] == 0, f"{s} total={b.get('totalElements')}")
r = [get(f"/api/v1/trips?fromStopId=abc&toStopId={B}&boardingDate={D}", "TC-P04-09__from-abc"),
     get(f"/api/v1/trips?fromStopId={A}&toStopId={B}", "TC-P04-09__missing-date"),
     search(A, B, D, "TC-P04-09__size-101", "&size=101")]
record("TC-P04-09", all(x[0] == 400 and x[2]["code"] == "INVALID_REQUEST" for x in r), f"{[x[0] for x in r]}")

# ---------------- P05 ----------------
s, cc, b = get(f"/api/v1/trips/{DAY}?fromStopId={A}&toStopId={C}", "TC-P05-01__day-AC")
seg = (b or {}).get("selectedSegment") or {}
record("TC-P05-01", s == 200 and seg.get("fareAmountVnd") == 250000 and b["bookingEligibility"]["allowed"]
       and len(b["stops"]) == 3, f"{s} fare={seg.get('fareAmountVnd')} allowed={b['bookingEligibility']} stops={len(b['stops'])}")
s, _, b = get(f"/api/v1/trips/{DAY}", "TC-P05-02__day-no-segment")
record("TC-P05-02", s == 200 and b["selectedSegment"] is None and b["bookingEligibility"]["allowed"],
       f"{s} selectedSegment={b.get('selectedSegment')}")
s, _, b = get(f"/api/v1/trips/{DAY}?fromStopId={A}", "TC-P05-03__from-only")
record("TC-P05-03", s == 400 and b["code"] == "INVALID_REQUEST", f"{s} {b.get('code')}")
s, _, b = get("/api/v1/trips/11111111-1111-4111-8111-000000000000", "TC-P05-04__unknown-trip")
record("TC-P05-04", s == 404 and b["code"] == "TRIP_NOT_FOUND", f"{s} {b.get('code')}")
s, _, b = get(f"/api/v1/trips/{DAY}", "TC-P05-08__day")
record("TC-P05-08", s == 200 and b.get("description") is None and b["bookingEligibility"]["allowed"],
       f"{s} description={b.get('description')} allowed={b['bookingEligibility']['allowed']}")
s, _, b = get(f"/api/v1/trips/{DAY}?fromStopId={B}&toStopId={A}", "TC-P05-09__BA")
record("TC-P05-09", s == 422 and b["code"] == "INVALID_SEGMENT", f"{s} {b.get('code')}")

# ---------------- P07 negative/no-store ----------------
r = [get(f"/api/v1/trips/{DAY}/seat-availability?fromStopId={B}&toStopId={A}", "TC-P07-05__BA"),
     get(f"/api/v1/trips/{DAY}/seat-availability?toStopId={B}", "TC-P07-05__missing-from"),
     get(f"/api/v1/trips/11111111-1111-4111-8111-000000000000/seat-availability?fromStopId={A}&toStopId={B}",
         "TC-P07-05__unknown-trip")]
record("TC-P07-05", r[0][0] == 422 and r[0][2]["code"] == "INVALID_SEGMENT" and r[1][0] == 400 and r[2][0] == 404,
       f"BA={r[0][0]} {r[0][2].get('code')}; missing={r[1][0]}; unknown={r[2][0]} {r[2][2].get('code')}")

# ---------------- P07-03 hold expiry (no cleanup) ----------------
if b2_expiry:
    expiry = datetime.fromisoformat(b2_expiry.replace("Z", "+00:00"))
    wait = (expiry - datetime.now(timezone.utc)).total_seconds() + 2
    if wait > 0:
        say(f"waiting {wait:.0f}s for B2 hold expiry {b2_expiry}")
        time.sleep(wait)
s, _, b = get(f"/api/v1/trips/{DAY}/seat-availability?fromStopId={B}&toStopId={C}", "TC-P07-03__BC-after-expiry")
st = seats_of(b) if s == 200 else {}
db_state = psql("select status from booking where booking_id='dddddddd-dddd-4ddd-8ddd-dddddddddd03'")
record("TC-P07-03", s == 200 and st["B2"] == ("FREE", None) and db_state == "Pending",
       f"B2 after expiry={st.get('B2')} DB booking still {db_state} (cleanup disabled)")

# ---------------- mutations: status ----------------
for status in ("Cancelled", "Departed", "Completed"):
    psql(f"update trip set status='{status}' where trip_id='{DAY}'")
    s, _, b = search(A, C, D, f"TC-P04-08__{status}-AC-D")
    sd, _, bd = get(f"/api/v1/trips/{DAY}?fromStopId={A}&toStopId={C}", f"TC-P05-05__{status}-day-AC")
    ss, _, bs = get(f"/api/v1/trips/{DAY}/seat-availability?fromStopId={A}&toStopId={C}", f"TC-P07-06__{status}-day-AC")
    psql(f"update trip set status='Scheduled' where trip_id='{DAY}'")
    record(f"TC-P04-08[{status}]", s == 200 and [i["tripId"] for i in b["items"]] == [NIGHT],
           f"{s} trips={[i['tripId'][-3:] for i in b['items']]}")
    record(f"TC-P05-05[{status}]", sd == 200 and not bd["bookingEligibility"]["allowed"]
           and "TRIP_NOT_SCHEDULED" in bd["bookingEligibility"]["reasons"],
           f"{sd} eligibility={bd.get('bookingEligibility')}")
    record(f"TC-P07-06[{status}]", ss == 409 and bs["code"] == "TRIP_NOT_BOOKABLE", f"{ss} {bs.get('code')}")

# ---------------- mutations: missing leg fare B→C ----------------
psql(f"delete from leg_fare where trip_id='{DAY}' and from_stop_id='{B}' and to_stop_id='{C}'")
s, _, b = search(A, B, D, "TC-P04-10__fare-bc-missing-AB-D")
sd, _, bd = get(f"/api/v1/trips/{DAY}?fromStopId={A}&toStopId={B}", "TC-P05-07__fare-bc-missing-AB")
ss, _, bs = get(f"/api/v1/trips/{DAY}/seat-availability?fromStopId={A}&toStopId={B}", "TC-P07-07__fare-bc-missing-AB")
psql(f"insert into leg_fare (trip_id, from_stop_id, to_stop_id, fare_amount_vnd) values ('{DAY}','{B}','{C}',150000)")
record("TC-P04-10", s == 503 and b["code"] == "TRIP_DATA_UNAVAILABLE", f"{s} {b.get('code')}")
seg = bd.get("selectedSegment") or {}
record("TC-P05-07", sd == 200 and seg.get("fareAmountVnd") == 100000 and not bd["bookingEligibility"]["allowed"]
       and "ESSENTIAL_DATA_INCOMPLETE" in bd["bookingEligibility"]["reasons"],
       f"{sd} A→B fare kept={seg.get('fareAmountVnd')} eligibility={bd.get('bookingEligibility')}")
record("TC-P07-07", ss == 409 and bs["code"] == "ESSENTIAL_DATA_INCOMPLETE", f"{ss} {bs.get('code')}")

# ---------------- P07-10 no hold created, no-store ----------------
after_counts = counts()
record("TC-P07-10", before_counts == after_counts, f"booking,booking_seat,allocation before={before_counts} after={after_counts}")

# ---------------- PR #24 PA5 cases on integrated build ----------------
S0, S1, S2, S3 = (P5 + x for x in ("101", "102", "103", "104"))
s, _, b = search(S0, S3, D, "PA5-P04-TC-01")
items = b.get("items", []) if s == 200 else []
record("PA5-P04-TC-01", [i["tripId"][-3:] for i in items] == ["501", "502", "503", "504"]
       and [i["fareAmountVnd"] for i in items] == [225000, 210000, 325000, 265000]
       and all(i["route"]["name"].startswith("DEMO ONLY -") and i["vehicleType"].startswith("DEMO ONLY -") for i in items),
       f"{s} {[i['tripId'][-3:] for i in items]} {[i['fareAmountVnd'] for i in items]}")
s, _, b = search(S1, S3, D, "PA5-P04-TC-02")
record("PA5-P04-TC-02", [i["tripId"][-3:] for i in b.get("items", [])] == ["501", "502", "503"],
       f"{s} {[i['tripId'][-3:] for i in b.get('items', [])]}")
s, _, b = search(S1, S3, D + timedelta(days=1), "PA5-P04-TC-03")
i = (b.get("items") or [{}])[0]
record("PA5-P04-TC-03", [x["tripId"][-3:] for x in b.get("items", [])] == ["504"] and vn(i["boardingTime"])[-5:] == "00:30"
       and vn(i["alightingTime"])[-5:] == "04:45" and vn(i["bookingClosesAt"]) == f"{D} 22:00",
       f"{s} boarding={vn(i['boardingTime'])} closes={vn(i['bookingClosesAt'])}")
s, _, b = search(S3, S0, D, "PA5-P04-TC-04")
record("PA5-P04-TC-04", s == 422 and b["code"] == "INVALID_SEGMENT", f"{s} {b.get('code')}")
s, _, b = get(f"/api/v1/trips/{P5}501?fromStopId={S0}&toStopId={S3}", "PA5-P05-TC-01")
record("PA5-P05-TC-01", s == 200 and len(b["stops"]) == 4 and b["selectedSegment"]["fareAmountVnd"] == 225000
       and b["bookingEligibility"]["allowed"], f"{s} stops={len(b['stops'])} fare={b['selectedSegment']['fareAmountVnd']}")
s, _, b = get(f"/api/v1/trips/{P5}504?fromStopId={S1}&toStopId={S3}", "PA5-P05-TC-02")
record("PA5-P05-TC-02", s == 200 and b["selectedSegment"]["fareAmountVnd"] == 185000
       and vn(b["bookingClosesAt"]) == f"{D} 22:00", f"{s} fare={b['selectedSegment']['fareAmountVnd']} closes={vn(b['bookingClosesAt'])}")
s, _, b = get(f"/api/v1/trips/{P5}501?fromStopId={S3}&toStopId={S0}", "PA5-P05-TC-03")
record("PA5-P05-TC-03", s == 422 and b["code"] == "INVALID_SEGMENT", f"{s} {b.get('code')}")
s, _, b = get("/api/v1/trips/21000000-0000-4000-8000-000000009999?fromStopId=%s&toStopId=%s" % (S0, S3), "PA5-P05-TC-04")
record("PA5-P05-TC-04", s == 404 and b["code"] == "TRIP_NOT_FOUND", f"{s} {b.get('code')}")
caps, ids = {}, set()
for t in ("501", "502", "503", "504"):
    s, _, b = get(f"/api/v1/trips/{P5}{t}/seat-availability?fromStopId={S1}&toStopId={S3}", f"PA5-P07-TC-01_{t}")
    caps[t] = len(b["layout"]["seats"]) if s == 200 else s
    ids |= {x["physicalSeatId"] for x in (b["layout"]["seats"] if s == 200 else [])}
record("PA5-P07-TC-01", caps == {"501": 29, "502": 45, "503": 16, "504": 34} and len(ids) == 124, f"{caps} ids={len(ids)}")
s1, _, b1 = get(f"/api/v1/trips/{P5}501/seat-availability?fromStopId={S0}&toStopId={S1}", "PA5-P07-TC-02_01")
s2, _, b2 = get(f"/api/v1/trips/{P5}501/seat-availability?fromStopId={S1}&toStopId={S2}", "PA5-P07-TC-02_12")
record("PA5-P07-TC-02", s1 == s2 == 200 and b1["layout"] == b2["layout"]
       and all(x["status"] == "FREE" for x in b1["seats"] + b2["seats"]), f"{s1}/{s2}")
s, _, b = get(f"/api/v1/trips/{P5}501/seat-availability?fromStopId={S3}&toStopId={S0}", "PA5-P07-TC-04")
record("PA5-P07-TC-04", s == 422 and b["code"] == "INVALID_SEGMENT", f"{s} {b.get('code')}")

passed = sum(1 for r in results if r["status"] == "Pass")
say(f"== summary: {passed}/{len(results)} Pass")
with open(f"{OUT}/results.json", "w", encoding="utf-8") as fh:
    json.dump(results, fh, ensure_ascii=False, indent=1)
