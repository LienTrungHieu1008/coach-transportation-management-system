"""S01-01 phần còn mở: nguồn vé không đọc được (stack thử, tạm đổi tên bảng ticket rồi đổi lại)."""
import json, os, subprocess, sys, urllib.request, urllib.error
sys.stdout.reconfigure(encoding="utf-8")
OUT, B, PROJECT, EMAIL = sys.argv[1:5]
log = open(f"{OUT}/s01-unavailable-run-log.txt", "w", encoding="utf-8")
def say(x): print(x); log.write(x + "\n"); log.flush()
def psql(sql):
    return subprocess.run(["docker","compose","-p",PROJECT,"exec","-T","db","psql","-X","-v","ON_ERROR_STOP=1","-At","-U","team11_local","-d","team11_coach","-c",sql], capture_output=True, text=True, encoding="utf-8").stdout.strip()
ck=[None]; tok=[None]
def call(m,p,body=None):
    r=urllib.request.Request(B+p,data=json.dumps(body).encode() if body else None,method=m)
    if body: r.add_header("Content-Type","application/json")
    if ck[0]: r.add_header("Cookie",ck[0])
    if m!="GET": r.add_header("X-CSRF-TOKEN",tok[0])
    try:
        with urllib.request.urlopen(r,timeout=60) as x: s,h,t=x.status,x.headers,x.read().decode()
    except urllib.error.HTTPError as e: s,h,t=e.code,e.headers,e.read().decode()
    c=h.get("Set-Cookie")
    if c and c.startswith("SESSION="): ck[0]=c.split(";")[0]
    return s,h,(json.loads(t) if t.strip().startswith("{") else {"raw": t[:120]})
tok[0]=call("GET","/api/session/csrf")[2]["token"]
assert call("POST","/api/v1/auth/login",{"email":EMAIL,"password":os.environ["QA_PW"]})[0]==200
tok[0]=call("GET","/api/session/csrf")[2]["token"]
q="/api/v1/staff/upcoming-departures?fromDate=2026-12-22&toDate=2026-12-22"
s,h,b=call("GET",q)
rows=lambda body: [(i['tripCode'],i['confirmedIssuedTicketCount'],i['checkedInTicketCount'],i['ticketStatisticsAvailable']) for i in body["items"]]
say(f"trước: {s} Cache-Control={h.get('Cache-Control')}; (mã chuyến, đã phát, đã check-in, available) = {rows(b)}")
psql("alter table ticket rename to ticket_qa_hidden")
try:
    s2,h2,b2=call("GET",q)
    say(f"bảng ticket tạm đổi tên (nguồn vé không đọc được): {s2} Cache-Control={h2.get('Cache-Control')} code={b2.get('code')} có items trong body={'items' in b2}")
finally:
    psql("alter table ticket_qa_hidden rename to ticket")
s3,_,b3=call("GET",q)
say(f"đổi tên lại: {s3}; số liệu giống trước = {rows(b3) == rows(b)}")
