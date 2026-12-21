#!/usr/bin/env bash
# Run one TC5 runner group on a fresh disposable stack (project team11-qa-final, port 8092).
# Usage: run_group.sh <group> ; groups: regression main round2 round3 s02s03 a04 c01 a03
set -euo pipefail
export MSYS_NO_PATHCONV=1
GROUP="$1"
REPO=$(git rev-parse --show-toplevel)
PY=${PYTHON:-python}
PROJECT=team11-qa-final
PORT=8092
BASE="http://127.0.0.1:$PORT"
OUT_ROOT="$REPO/docs/test/evidence/pa5-final"
OUT="$OUT_ROOT/$GROUP"
EV="$REPO/docs/test/evidence"
mkdir -p "$OUT"
cd "$REPO"
# QA-only VNPay merchant values, regenerated per run, never a real merchant.
TMN=$("$PY" -I -c "import secrets;print(''.join(secrets.choice('ABCDEFGHJKLMNPQRSTUVWXYZ23456789') for _ in range(8)),end='')")
SECRET=$("$PY" -I -c "import secrets;print(secrets.token_hex(32).upper(),end='')")
export WEB_PORT=$PORT VNPAY_ENABLED=true VNPAY_TMN_CODE=$TMN VNPAY_HASH_SECRET=$SECRET \
  VNPAY_RETURN_URL=https://qa.example.invalid/payment/return BOOKING_EXPIRY_CLEANUP_ENABLED=false
docker compose -p $PROJECT down -v >/dev/null 2>&1 || true
docker compose -p $PROJECT up -d --build --wait >/dev/null 2>&1 || { echo 'compose up failed'; exit 1; }
docker compose -p $PROJECT cp src/backend/src/test/resources/fixtures db:/tmp/fx >/dev/null
docker compose -p $PROJECT exec -T db psql -X -q -v ON_ERROR_STOP=1 -1 -U team11_local -d team11_coach \
  -f /tmp/fx/identity_accounts.sql -f /tmp/fx/trip_demo_runtime.sql \
  -f /tmp/fx/booking_availability_runtime.sql -f /tmp/fx/pa5_trip_demo.sql >/dev/null
echo "== $GROUP on $(git rev-parse --short HEAD) $(date -u +%FT%TZ)" | tee "$OUT/stack.txt"
case "$GROUP" in
  regression) "$PY" -I "$EV/pa5-tc5-main/pa5_regression.py" "$BASE" $PROJECT "$REPO" "$OUT" ;;
  main)       "$PY" -I "$EV/pa5-tc5-main/pa5_cases_main.py" "$BASE" $PROJECT "$REPO" "$OUT" ;;
  round2)     "$PY" -I "$EV/pa5-tc5-round2/pa5_cases_round2.py" "$BASE" $PROJECT "$REPO" "$OUT" "$TMN" "$SECRET" ;;
  round3)     "$PY" -I "$EV/pa5-tc5-round3/pa5_cases_s01p12.py" "$BASE" $PROJECT "$REPO" "$OUT" "$TMN" "$SECRET" ;;
  s02s03)     "$PY" -I "$EV/pa5-s02-s03-ui/pa5_cases_s02s03.py" "$BASE" $PROJECT "$REPO" "$OUT" "$TMN" "$SECRET" ;;
  a04)        "$PY" -I "$EV/pa5-a04/pa5_cases_a04.py" "$BASE" $PROJECT "$REPO" "$OUT" "$TMN" "$SECRET" ;;
  c01)        "$PY" -I "$EV/pa5-final/pa5_cases_c01.py" "$BASE" $PROJECT "$REPO" "$OUT" "$TMN" "$SECRET" ;;
  a03)        "$PY" -I "$EV/pa5-final/pa5_cases_a03.py" "$BASE" $PROJECT "$REPO" "$OUT" "$TMN" "$SECRET" ;;
  *) echo "unknown group $GROUP"; exit 2 ;;
esac
