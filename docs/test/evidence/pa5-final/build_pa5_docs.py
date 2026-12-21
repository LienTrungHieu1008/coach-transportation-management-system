"""Sinh bảng kết quả PA5 (md) và hai file Excel theo mẫu PA4 từ `pa5_final_data.py`.

Chạy từ gốc repo: python -I docs/test/evidence/pa5-final/build_pa5_docs.py
Cần openpyxl. Ghi đè: mục 4–6 của docs/test/pa5-test-cases.md, khối tổng hợp giữa hai marker trong
docs/test/pa5-test-report.md, docs/test/PA5-Group11-test-cases.xlsx, docs/test/PA5-Group11-test-report.xlsx.
"""
import copy
import datetime as dt
import json
import os
import re
import sys
from collections import Counter

import openpyxl
from openpyxl.styles import Alignment

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import pa5_final_data as D  # noqa: E402
from pa5_steps import STEPS  # noqa: E402

TEST_DIR = os.path.normpath(os.path.join(HERE, "..", ".."))
CASES_MD = os.path.join(TEST_DIR, "pa5-test-cases.md")
REPORT_MD = os.path.join(TEST_DIR, "pa5-test-report.md")
NAMES = json.load(open(os.path.join(HERE, "case_names.json"), encoding="utf-8"))
SUMMARY_BEGIN, SUMMARY_END = "<!-- PA5-FINAL-SUMMARY:BEGIN -->", "<!-- PA5-FINAL-SUMMARY:END -->"


def cell(text):
    return str(text).replace("|", "/").replace("\n", " ")


def link(path):
    label = path.rstrip("/").split("/")[-1] + ("/" if path.endswith("/") else "")
    return f"[{label}]({path})"


def parse_design():
    """Bảng thiết kế ở mục 2: ID | Loại · Mức | Tiền điều kiện | Bước | Expected."""
    text = open(CASES_MD, encoding="utf-8").read()
    section = text.split("## 2. Ca theo UC", 1)[1].split("## 3.", 1)[0]
    design = {}
    for line in section.splitlines():
        if line.startswith("| TC5-"):
            parts = [p.strip() for p in line.strip().strip("|").split(" | ")]
            design[parts[0]] = dict(kind=parts[1], pre=parts[2], steps=parts[3], expected=parts[4])
    return design


def feature_of(case_id):
    return "UC-" + case_id.split("-")[1]


def check(design):
    ids = list(D.ROWS)
    assert len(ids) == 72 == len(set(ids)), len(ids)
    assert set(ids) == set(design) == set(NAMES), (set(ids) ^ set(design), set(ids) ^ set(NAMES))
    per = Counter(feature_of(i) for i in ids)
    assert len(per) == 21 and min(per.values()) >= 3, per
    for i, (status, actual, evidence, bugs) in D.ROWS.items():
        assert status in D.STATUSES, (i, status)
        assert status != "Blocked" or i in D.APPROVAL, (i, status)
        assert i in STEPS and len(STEPS[i][1]) >= 2, i
        assert status != "Fail" or bugs, i
        for b in bugs:
            assert b in {x[0] for x in D.BUGS}, (i, b)
        for e in evidence:
            assert os.path.exists(os.path.join(TEST_DIR, e)), (i, e)
    for bug in D.BUGS:
        assert os.path.exists(os.path.join(TEST_DIR, bug[9])), bug[0]


def counts():
    total = Counter(s for s, *_ in D.ROWS.values())
    per = {}
    for fid, *_ in D.FEATURES:
        per[fid] = Counter(s for i, (s, *_) in D.ROWS.items() if feature_of(i) == fid)
    return total, per


def totals_line(total):
    return (f"**Tổng: 21 mục kiểm thử, 72 ca — Passed {total['Pass']} · Failed {total['Fail']} · "
            f"Blocked (chưa chạy được) {total['Blocked']}.**")


def summary_table(per):
    head = ("| Mục | Tên | Owner | Tổng ca | Passed | Failed | Blocked |\n"
            "|---|---|---|---|---|---|---|\n")
    rows = []
    for fid, en, vi, owner in D.FEATURES:
        c = per[fid]
        rows.append(f"| {fid} | {en} — {vi} | {owner} | {sum(c.values())} | " +
                    " | ".join(str(c[s]) for s in D.STATUSES) + " |")
    t = Counter()
    for c in per.values():
        t.update(c)
    rows.append("| **Tổng** | 21 mục | | **72** | " + " | ".join(f"**{t[s]}**" for s in D.STATUSES) + " |")
    return head + "\n".join(rows) + "\n"


def approval_table():
    head = "| ID | Status | Phần chưa xác minh | Lý do | Người xử lý tiếp |\n|---|---|---|---|---|\n"
    order = sorted(D.APPROVAL, key=lambda i: (D.STATUSES.index(D.ROWS[i][0]) * -1, i))
    return head + "\n".join(
        f"| {i} | {D.ROWS[i][0]} | {cell(a)} | {cell(b)} | {cell(c)} |" for i, (a, b, c) in
        ((i, D.APPROVAL[i]) for i in order)) + "\n"


def bug_table():
    head = ("| Bug ID | Tiêu đề | Bước tái hiện | Actual | Expected | UC | Mức | Trạng thái | Ca | Minh chứng |\n"
            "|---|---|---|---|---|---|---|---|---|---|\n")
    return head + "\n".join(
        f"| {b[0]} | {cell(b[1])} | {cell(b[2])} | {cell(b[3])} | {cell(b[4])} | {b[5]} | {b[6]} | {b[7]} | {b[8]} | {link(b[9])} |"
        for b in D.BUGS) + "\n"


def katalon_table():
    head = "| Kịch bản | Ca TC5 | Bước | Kiểm tra | Kết quả lượt cuối |\n|---|---|---|---|---|\n"
    return head + "\n".join(
        f"| {k} | {cell(m)} | {cell(s)} | {cell(e)} | Passed ({D.KATALON_FINAL['times'][k]}) |" for k, m, s, e in D.KATALON) + "\n"


def results_md(total, per):
    lines = [
        "## 4. Bảng theo dõi kết quả — lượt cuối trên bản nộp",
        "",
        f"**Bản nộp:** `main` `{D.COMMIT}` (merge PR #77). **Ngày chạy:** {D.TEST_DATE}. **Tester:** {D.TESTER}. "
        "Mọi dòng dưới đây là kết quả lượt 5, chạy lại toàn bộ trên đúng commit này. Bảng được sinh từ "
        "[`pa5_final_data.py`](evidence/pa5-final/pa5_final_data.py) bằng "
        "[`build_pa5_docs.py`](evidence/pa5-final/build_pa5_docs.py); hai file Excel và báo cáo dùng cùng nguồn nên số "
        "liệu khớp nhau.",
        "",
        "Cách chạy lượt 5:",
        "",
        "- Runner API (Python, gọi API thật) chạy lại trên stack Compose dùng một lần `team11-qa-final` (cổng 8092), fixture "
        "PA4 + Booking + PA5, VNPay bật với mã TMN và secret **chỉ dùng cho QA** (IPN giả lập bằng chữ ký HMAC như "
        "`PaymentWorkflowIT`). Nhóm: hồi quy 41/41, lượt 1 (22 ca), lượt 2 (16 ca), lượt 3 (5 ca), S02/S03/C01 (10 ca), "
        "A04 (3 ca), C01-02/03 và A03-02/03 bổ sung. Log, JSON và `stack.txt` (commit, giờ chạy) ở "
        "[`evidence/pa5-final/`](evidence/pa5-final/).",
        "- Giao diện kiểm tay trong trình duyệt trên `team11-qa-local` (8091) và `team11-qa-katalon` (8093), cùng commit, "
        "kèm ảnh và snapshot DB ở [`evidence/pa5-final/ui/`](evidence/pa5-final/ui/).",
        "- Katalon 8 kịch bản (P04 ×3, P07 ×2, S03 ×3) chạy lại trên 8093: lượt cuối **8/8 Passed** (mục 3 của báo cáo).",
        "- Lượt đóng ca (cùng ngày, stack `team11-qa-close`, cổng 8094, cùng mã ứng dụng): chạy runtime các phần trước "
        "đây chỉ có test tự động hoặc chưa kiểm giao diện — mốc đóng bán và mốc hủy 12 giờ đến từng giây, hai trạng thái "
        "S03 không tạo được bằng luồng thật, provider AI chậm (máy chủ Gemini giả), phiên hết hạn và hết hạn giữ ghế trên "
        "giao diện. Minh chứng ở [`evidence/pa5-final/closeout/`](evidence/pa5-final/closeout/) và `ui/`.",
        "- Lượt AI (21/12 tối, stack `team11-qa-ai`, cổng 8095, cùng mã ứng dụng): P11-01/02, P12-01/03 chạy với Gemini "
        "thật (`gemini-flash-lite-latest`), key lấy từ file env cục bộ ngoài repo, không ghi vào log hay minh chứng. Minh "
        "chứng ở [`evidence/pa5-final/ai/`](evidence/pa5-final/ai/) và ảnh giao diện trong `ui/`.",
        "- Lượt VNPay (21/12 tối, stack `team11-qa-vnp`, cổng 8096, cùng mã ứng dụng): P09-01 thanh toán thật trên VNPay "
        "Sandbox bằng merchant của nhóm và thẻ test NCB; tunnel IPN của nhóm không chạy trên máy QA nên nguyên query do VNPay "
        "ký được chuyển tiếp vào IPN. TMN/secret đọc từ file env ngoài repo. Minh chứng ở "
        "[`evidence/pa5-final/vnpay/`](evidence/pa5-final/vnpay/).",
        "- Tiền điều kiện khó tạo bằng luồng thật (lùi giờ chuyến, vé CheckedIn trước khi có S03, giá 100.005, đổi trạng thái "
        "Booking/Trip, lùi thời điểm hoạt động của phiên, tạm đổi tên bảng ticket) được đặt trong DB của stack thử và ghi "
        "ở Actual hoặc log.",
        "",
        "Trạng thái theo mẫu test cases: `Pass` (đạt mọi Expected trên bản nộp), `Fail` (có ít nhất một Expected không đạt, "
        "phải gắn mã lỗi), `Blocked` (chưa chạy được vì thiếu điều kiện môi trường; ghi lý do và phần đã thử ở Actual).",
        "",
        "Lịch sử: lượt 1 `02d525e` (16/12), lượt 2 `4a5a067` (17/12), lượt 3 `f2850f9` (18/12), lượt 4 `802b3ac` + giao diện "
        "`7f83bf8` (19/12). Minh chứng các lượt đó vẫn giữ ở `evidence/pa5-tc5-main/`, `pa5-tc5-round2/`, `pa5-tc5-round3/`, "
        "`pa5-s02-s03-ui/`, `pa5-a04/`, `pa5-katalon-8/`. Bảng chi tiết từng lượt xem lịch sử git của file này (bản 0.3).",
        "",
        totals_line(total),
        "",
        summary_table(per),
        "| ID | Tên ca | Owner | Commit chạy | Actual Result | Status | Tester | Tested Date | Evidence / Bug |",
        "|---|---|---|---|---|---|---|---|---|",
    ]
    owners = {fid: owner for fid, _, _, owner in D.FEATURES}
    for fid, *_ in D.FEATURES:
        for i, (status, actual, evidence, bugs) in D.ROWS.items():
            if feature_of(i) != fid:
                continue
            ev = "; ".join(link(e) for e in evidence) or "—"
            if bugs:
                ev += "; bug " + ", ".join(bugs)
            tested = (D.TESTER, D.TEST_DATE)
            commit = f"`{D.COMMIT}`"
            if i in D.APPROVAL and status == "Pass":
                actual = actual + ". Phạm vi: " + D.APPROVAL[i][0]
            lines.append(f"| {i} | {cell(NAMES[i])} | {owners[fid]} | {commit} | {cell(actual)} | {status} | "
                         f"{tested[0]} | {tested[1]} | {ev} |")
    lines += [
        "",
        "## 5. Ca cần duyệt: Pass có giới hạn phạm vi",
        "",
        "Danh sách để Trung Hiếu duyệt trước khi nộp: các ca Pass nhưng có một phần Expected không chạy được trên runtime, "
        "ghi rõ phần đó và minh chứng thay thế.",
        "",
        approval_table(),
        "## 6. Lỗi",
        "",
        "Lượt 5 không có ca Fail. Bốn lỗi giao diện mức Low phát hiện trong lúc chạy các ca Pass (Expected của ca vẫn đạt), "
        "ghi ở mục 2 của `pa5-test-report.md` và sheet Bug report. Lỗi PA4 B01–B03 đã sửa ở PR #20, hồi quy lượt 5 Pass.",
        "",
    ]
    return "\n".join(lines)


def report_block(total, per):
    return "\n".join([
        SUMMARY_BEGIN,
        "",
        f"Bản nộp `main` `{D.COMMIT}`, chạy lại toàn bộ ngày {D.TEST_DATE}, tester {D.TESTER}.",
        "",
        f"| Chỉ số | Giá trị |",
        f"|---|---|",
        f"| Số use-case đã kiểm thử | **21** (20 UC + UC-C01 tính độc lập) |",
        f"| Số ca kiểm thử | **72** |",
        f"| Passed | **{total['Pass']}** |",
        f"| Failed | **{total['Fail']}** |",
        f"| Blocked (chưa chạy được, cần duyệt) | **{total['Blocked']}** |",
        "",
        f"- Lỗi mới: {len(D.BUGS)} (đều Low, Open), không gắn ca Fail nào.",
        f"- Katalon: {D.KATALON_FINAL['result']} ({D.KATALON_FINAL['start']}, {D.KATALON_FINAL['duration']}).",
        "",
        "Số liệu sinh từ cùng nguồn với bảng mục 4 của `pa5-test-cases.md` và hai file Excel; đối chiếu: tổng từng cột của "
        "bảng dưới bằng số đếm Status của 72 dòng.",
        "",
        summary_table(per),
        "### Ca cần duyệt",
        "",
        approval_table(),
        "### Lỗi (Bug report)",
        "",
        bug_table(),
        "Ghi nhận không mở bug:",
        "",
        *[f"- {o}" for o in D.OBSERVATIONS],
        "",
        "### Kết quả Katalon lượt cuối",
        "",
        f"Suite `{D.KATALON_FINAL['suite']}`, bắt đầu {D.KATALON_FINAL['start']} (giờ VN), {D.KATALON_FINAL['duration']}, "
        f"{D.KATALON_FINAL['env']}, app `{D.COMMIT}`: **{D.KATALON_FINAL['result']}**.",
        "",
        katalon_table(),
        SUMMARY_END,
    ])


def write_md(total, per):
    text = open(CASES_MD, encoding="utf-8").read()
    head = text.split("## 4. Bảng theo dõi kết quả", 1)[0]
    open(CASES_MD, "w", encoding="utf-8", newline="\n").write(head + results_md(total, per))
    report = open(REPORT_MD, encoding="utf-8").read()
    block = report_block(total, per)
    if SUMMARY_BEGIN in report:
        report = re.sub(re.escape(SUMMARY_BEGIN) + ".*?" + re.escape(SUMMARY_END), lambda _: block, report, flags=re.S)
    else:
        raise SystemExit("pa5-test-report.md thiếu marker " + SUMMARY_BEGIN)
    open(REPORT_MD, "w", encoding="utf-8", newline="\n").write(report)


def style_from(ws, row):
    return [copy.copy(ws.cell(row=row, column=c)._style) for c in range(1, ws.max_column + 1)]


def put(ws, r, values, styles, wrap=True):
    for c, v in enumerate(values, start=1):
        x = ws.cell(row=r, column=c, value=v)
        if c - 1 < len(styles):
            x._style = copy.copy(styles[c - 1])
        if wrap:
            x.alignment = Alignment(wrap_text=True, vertical="top")


def strip_md(s):
    return s.replace("`", "").replace("**", "")


def numbered(expected):
    """Expected viết bằng các ý ngăn bởi '; ' → danh sách đánh số như mẫu ("1. …\\n2. …"); bỏ qua '; ' trong ngoặc."""
    parts, depth, cur = [], 0, ""
    for k, ch in enumerate(expected):
        depth += ch == "(" or 0
        depth -= ch == ")" or 0
        if ch == ";" and depth == 0 and expected[k + 1:k + 2] == " ":
            parts.append(cur.strip())
            cur = ""
            continue
        cur += ch
    parts.append(cur.strip())
    parts = [p for p in parts if p]
    return parts[0] if len(parts) == 1 else "\n".join(f"{k}. {p}" for k, p in enumerate(parts, start=1))


def write_cases_xlsx(design):
    wb = openpyxl.load_workbook(os.path.join(TEST_DIR, "PA4-Group11-test-cases.xlsx"))
    date = dt.datetime(2026, 12, 21)
    ws = wb["Features"]
    head_style, row_style = style_from(ws, 5), style_from(ws, 6)
    ws.delete_rows(6, ws.max_row)
    ws["A1"] = "Project: CTMS — Coach Transportation Management System (BusTrip), Team 11"
    ws["A3"] = f"PA5 — 72 ca cho 21 mục kiểm thử, chạy lượt cuối trên bản nộp main {D.COMMIT} ngày {D.TEST_DATE}"
    ws["A3"] = (f"PA5 — {len(D.FEATURES)} use-case, 72 ca; chạy trên bản nộp main {D.COMMIT} ngày {D.TEST_DATE}. "
                "Loại ca trong Remark: N luồng chính, B giá trị biên, E lỗi/ngoại lệ, S quyền/bảo mật, C đồng thời")
    per_count = Counter(feature_of(i) for i in D.ROWS)
    for n, (fid, en, vi, owner) in enumerate(D.FEATURES):
        put(ws, 6 + n, [fid, f"{en} — {vi}", D.FEATURE_DESC[fid],
                        f"Owner: {owner}; {per_count[fid]} ca" + ("; S03 include, tính độc lập" if fid == "UC-C01" else "")],
            row_style)

    ws = wb["Test cases"]
    sec_style, row_style = style_from(ws, 2), style_from(ws, 3)
    ws.delete_rows(2, ws.max_row)
    owners = {fid: owner for fid, _, _, owner in D.FEATURES}
    r = 2
    for n, (fid, en, vi, owner) in enumerate(D.FEATURES, start=1):
        put(ws, r, [f"Function {n:02d}: {fid} {en} — {vi}"] + [None] * 9, sec_style, wrap=False)
        r += 1
        for i, (status, actual, evidence, bugs) in D.ROWS.items():
            if feature_of(i) != fid:
                continue
            d = design[i]
            data, step_list = STEPS[i]
            steps = (f"Tiền điều kiện: {strip_md(d['pre'])}\nDữ liệu: {data}\n" +
                     "\n".join(f"{k}. {x}" for k, x in enumerate(step_list, start=1)))
            remark = f"Loại · Mức: {d['kind']} | Owner: {owners[fid]} | Commit: {D.COMMIT}"
            if evidence:
                remark += " | Evidence: docs/test/" + ", docs/test/".join(evidence)
            if bugs:
                remark += " | Bug: " + ", ".join(bugs)
            if i in D.APPROVAL:
                label = "Chưa xác minh" if status == "Blocked" else "Phạm vi"
                remark += f" | {label}: {strip_md(D.APPROVAL[i][0])} ({strip_md(D.APPROVAL[i][1])})"
            put(ws, r, [fid, i, NAMES[i], steps, numbered(strip_md(d["expected"])), strip_md(actual), status,
                        D.TESTER, date, remark], row_style)
            ws.cell(row=r, column=9).number_format = "dd/mm/yyyy"
            r += 1
    ws.freeze_panes = "C2"
    ws.auto_filter.ref = f"A1:J{r - 1}"
    wb.save(os.path.join(TEST_DIR, "PA5-Group11-test-cases.xlsx"))


def write_report_xlsx(total, per):
    wb = openpyxl.load_workbook(os.path.join(TEST_DIR, "PA4-Group11-test-report.xlsx"))
    ws = wb["Test summary report"]
    label_style, value_style = style_from(ws, 1), style_from(ws, 1)
    head_style, row_style, tot_style = style_from(ws, 11), style_from(ws, 12), style_from(ws, 15)
    ws.delete_rows(1, ws.max_row)
    meta = [
        ("Tester", D.TESTER),
        ("Date", dt.datetime(2026, 12, 21)),
        (None, None),
        ("Project", "CTMS — Coach Transportation Management System (BusTrip), Team 11, PA5"),
        ("Build", f"main {D.COMMIT} (merge PR #77) — bản nộp"),
        ("Environment", "Windows 11, Docker Compose (nginx web, Spring Boot backend, PostgreSQL 16); stack dùng một lần "
                        "team11-qa-final/-local/-katalon/-close/-ai/-vnp; Chrome 159; Katalon Studio 11.7.0"),
        ("Test data", "Fixture repo identity_accounts, trip_demo_runtime, booking_availability_runtime, pa5_trip_demo "
                      "(D = ngày mai giờ VN lúc seed = 22/12/2026); tài khoản thử sinh mỗi lượt; VNPay TMN/secret chỉ dùng cho QA, riêng P09-01 dùng merchant Sandbox của nhóm"),
        ("Evidence", "docs/test/evidence/pa5-final/ (log runner, JSON, ảnh UI, snapshot DB, report Katalon)"),
    ]
    for n, (k, v) in enumerate(meta, start=1):
        if k:
            put(ws, n, [k, v], label_style, wrap=False)
    ws.cell(row=2, column=2).number_format = "dd/mm/yyyy"
    first, last = 18, 18 + len(D.FEATURES) - 1  # bảng theo UC: tiêu đề hàng 17
    tot_row = last + 1
    # Các chỉ số PA5 yêu cầu, lấy bằng công thức từ bảng bên dưới để luôn khớp.
    figures = [
        ("Use cases tested", len(D.FEATURES), "số use-case đã kiểm thử (20 UC + UC-C01 tính độc lập)"),
        ("Test cases", sum(total.values()), "tổng số ca kiểm thử"),
        ("Passed", total["Pass"], "số ca đạt"),
        ("Failed", total["Fail"], "số ca không đạt (mỗi ca phải có mã lỗi ở sheet Bug report)"),
        ("Blocked", total["Blocked"], "chưa chạy được vì thiếu điều kiện môi trường"),
    ]
    put(ws, 10, ["Summary", "Value", "Note"], head_style, wrap=False)
    for n, (k, f, note) in enumerate(figures, start=11):
        put(ws, n, [k, f, note], row_style, wrap=False)
    put(ws, first - 1, ["Function ID", "Feature", "Total", "Passed", "Failed", "Blocked"], head_style)
    r = first
    for fid, en, vi, owner in D.FEATURES:
        c = per[fid]
        put(ws, r, [fid, f"{en} — {vi}", sum(c.values()), c["Pass"], c["Fail"], c["Blocked"]], row_style, wrap=False)
        r += 1
    # Ghi số (không dùng công thức) để trình xem không tính công thức vẫn hiện đúng; khớp được kiểm ở cuối hàm.
    put(ws, r, ["Total", f"{len(D.FEATURES)} use-case", sum(total.values()), total["Pass"], total["Fail"], total["Blocked"]],
        tot_style, wrap=False)
    r += 2
    put(ws, r, ["Defects", f"{len(D.BUGS)} lỗi mới mức Low (Open), không ca nào Fail — sheet Bug report"], label_style, wrap=False)
    r += 1
    put(ws, r, ["Katalon", f"{D.KATALON_FINAL['suite']} {D.KATALON_FINAL['start']}: {D.KATALON_FINAL['result']} — sheet Katalon"],
        label_style, wrap=False)
    r += 1
    put(ws, r, ["Notes", "Ca Pass có giới hạn phạm vi cần Trung Hiếu duyệt — sheet Approval."], label_style, wrap=False)
    ws.column_dimensions["A"].width = 18
    ws.column_dimensions["B"].width = 62
    for col in "CDEF":
        ws.column_dimensions[col].width = 12
    # Đối chiếu: tổng từng cột của bảng theo UC bằng số đếm Status của 72 dòng.
    assert sum(total.values()) == 72
    assert [sum(per[f][s] for f in per) for s in D.STATUSES] == [total[s] for s in D.STATUSES]

    ws = wb["Bug report"]
    head_style, row_style = style_from(ws, 1), style_from(ws, 2)
    ws.delete_rows(1, ws.max_row)
    put(ws, 1, ["Defect ID", "Defect Title", "Defect Description", "Function ID", "Severity", "Reported By",
                "Date Reported", "Status", "Comment"], head_style)
    for n, b in enumerate(D.BUGS, start=2):
        desc = f"Bước: {b[2]}\nActual: {strip_md(b[3])}\nExpected: {b[4]}"
        put(ws, n, [b[0], b[1], desc, b[5], b[6], D.TESTER, dt.datetime(2026, 12, 21), b[7],
                    f"Phát hiện khi chạy {b[8]} (Pass). Minh chứng: docs/test/{b[9]}"], row_style)
        ws.cell(row=n, column=7).number_format = "dd/mm/yyyy"
    n = len(D.BUGS) + 3
    put(ws, n, ["Ghi chú", "Lỗi PA4 B01–B03 đã sửa ở PR #20; hồi quy lượt 5 Pass. Không có ca Fail nên không có lỗi chặn."],
        row_style)

    ap = wb.create_sheet("Approval")
    put(ap, 1, ["Case ID", "Status", "Phần chưa xác minh", "Lý do", "Người xử lý tiếp"], head_style)
    for k, i in enumerate(sorted(D.APPROVAL, key=lambda i: (-D.STATUSES.index(D.ROWS[i][0]), i)), start=2):
        a, b, c = D.APPROVAL[i]
        put(ap, k, [i, D.ROWS[i][0], strip_md(a), strip_md(b), c], row_style)
    for col, w in zip("ABCDE", (14, 20, 48, 60, 40)):
        ap.column_dimensions[col].width = w

    kt = wb.create_sheet("Katalon")
    put(kt, 1, ["Suite", D.KATALON_FINAL["suite"]], label_style, wrap=False)
    put(kt, 2, ["Run", f"{D.KATALON_FINAL['start']} (giờ VN), {D.KATALON_FINAL['duration']}"], label_style, wrap=False)
    put(kt, 3, ["App commit", D.COMMIT], label_style, wrap=False)
    put(kt, 4, ["Environment", D.KATALON_FINAL["env"]], label_style, wrap=False)
    put(kt, 5, ["Report", "docs/test/evidence/pa5-final/katalon/ (CSV, JUnit, HTML do Katalon xuất; đã che tên máy, IP)"],
        label_style, wrap=False)
    put(kt, 6, ["Script", "tests/katalon/CTMS-Katalon (Test Cases/, Scripts/, Keywords/ctms/); hướng dẫn: README.md"],
        label_style, wrap=False)
    put(kt, 7, ["Scenario", "Mapped TC", "Test script steps", "Checks (Expected)", "Status", "Duration"], head_style)
    for k, (sid, m, s, e) in enumerate(D.KATALON, start=8):
        put(kt, k, [sid, m, s, e, "Passed", D.KATALON_FINAL["times"][sid]], row_style)
    for col, w in zip("ABCDEF", (14, 28, 48, 60, 10, 10)):
        kt.column_dimensions[col].width = w
    wb.save(os.path.join(TEST_DIR, "PA5-Group11-test-report.xlsx"))
    return tot_row


def main():
    design = parse_design()
    check(design)
    total, per = counts()
    write_md(total, per)
    write_cases_xlsx(design)
    write_report_xlsx(total, per)
    sys.stdout.reconfigure(encoding="utf-8")
    print(totals_line(total))


if __name__ == "__main__":
    main()
