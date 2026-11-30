#!/usr/bin/env bash
# 本物の ML-Studio を起動し, エミュレータの ML-Mobile からつないで 4 つのタブを通す (CI の studio-e2e ジョブが使う).
#
# 前提: エミュレータが起動済みで, ML-Studio のリポジトリを submodule ごと checkout し, backend の依存を入れてある.
#   STUDIO_DIR  ML-Studio の checkout の場所 (既定は ../studio)
#   STUDIO_PORT ML-Studio の待ち受けのポート (既定は 8760)
#   LOG_DIR     ML-Studio のログの置き場 (既定は build/studio-e2e. 落ちたときに artifact に上げる)
#
# 接続コードは 5 分で切れるので, エミュレータが起動した後にこの script で ML-Studio を起動する.
# 待ち受けはテスト用に 127.0.0.1 だけ (ML-Studio の ML_STUDIO_E2E_LOOPBACK. エミュレータからは 10.0.2.2 で届く).
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$PWD"
STUDIO_DIR="${STUDIO_DIR:-$ROOT/../studio}"
PORT="${STUDIO_PORT:-8760}"
LOG_DIR="${LOG_DIR:-$ROOT/build/studio-e2e}"
HOST_NAME="studio-e2e.ts.net"
PROBLEM="解約の引き止め"

mkdir -p "$LOG_DIR"
WORK="$(mktemp -d)"
LOG="$LOG_DIR/studio.log"
TOKEN="$(openssl rand -hex 16)"
PID=""

cleanup() {
  # uv run の下の Python も止める (子のプロセスごと)
  if [ -n "$PID" ]; then
    pkill -P "$PID" 2>/dev/null || true
    kill "$PID" 2>/dev/null || true
  fi
  # 接続コードを含むログを残さないよう, ログの接続コードを伏せる
  if [ -f "$LOG" ]; then sed -i.bak -E 's/(code=)[A-Za-z0-9_-]+/\1***/g' "$LOG" && rm -f "$LOG.bak"; fi
  rm -rf "$WORK"
}
trap cleanup EXIT

# ログの接続コードを伏せて出す (失敗の道の表示でも, 接続コードを残さない)
mask_log() { sed -E 's/(code=)[A-Za-z0-9_-]+/\1***/g' "$LOG"; }

# 接続コードは 5 分で切れるので, ML-Studio を起動する前にアプリとテストの APK を組み立てておく
./gradlew assembleDebug assembleDebugAndroidTest

# 5 つの段階の置き場を作業用の一時ディレクトリにし, 利用者の手元の置き場と自作の部品の設定を使わずに起動する
cd "$STUDIO_DIR/backend"
ML_STUDIO_E2E_LOOPBACK=1 \
ML_STUDIO_HOME="$WORK/studio" ML_PATHFINDER_HOME="$WORK/pathfinder" ML_FATHOM_HOME="$WORK/fathom" \
ML_CREATEARCHITECTURE_HOME="$WORK/createarchitecture" ML_CREATEARCHITECTURE_MODULES= \
ML_DASHBOARD_HOME="$WORK/dashboard" \
ML_PROVIDE_HOME="$WORK/provide" ML_PROVIDE_UNITS= ML_PROVIDE_PROCEDURES= \
ML_STUDIO_TOKEN="$TOKEN" \
  uv run --locked ml-studio --mobile --host 127.0.0.1 --port "$PORT" --mobile-host "$HOST_NAME" \
  </dev/null >"$LOG" 2>&1 &
PID=$!
cd "$ROOT"

# 接続コードが出て, 待ち受けが応答するのを待つ (最大 3 分)
CODE=""
for _ in $(seq 1 180); do
  if ! kill -0 "$PID" 2>/dev/null; then echo "ML-Studio が起動できませんでした"; mask_log; exit 1; fi
  CODE="$(grep -o 'code=[A-Za-z0-9_-]*' "$LOG" | head -1 | cut -d= -f2 || true)"
  # 接続コードが出ていて, 待ち受けが応答すれば (トークン無しなので 401 でよい) 始める
  if [ -n "$CODE" ] && curl -s -o /dev/null "http://127.0.0.1:$PORT/api/mobile/v1/info"; then break; fi
  CODE=""
  sleep 1
done
if [ -z "$CODE" ]; then echo "ML-Studio の接続コードが出ませんでした"; mask_log; exit 1; fi

# 見本の問題を 1 つ作る (問題のタブに出す). 画面と同じ API で, ML-Studio の画面のトークンを使う
curl -fsS -X POST "http://127.0.0.1:$PORT/api/problem/problems" \
  -H "x-studio-token: $TOKEN" -H 'content-type: application/json' \
  -d "{\"example\": \"$PROBLEM\"}" >/dev/null

PREFIX="-Pandroid.testInstrumentationRunnerArguments"
./gradlew connectedDebugAndroidTest \
  "$PREFIX.class=io.github.victor_von_pooh.mlmobile.e2e.StudioE2ETest" \
  "$PREFIX.studioCode=$CODE" \
  "$PREFIX.studioPort=$PORT"

# 飛ばされていないことの確認 (接続コードの引数が渡らないとテストは何もせず飛ばすので, 飛ばしたまま通ったことにしない)
REPORT="$(find "$ROOT/app/build/outputs/androidTest-results/connected" -name 'TEST-*.xml' | head -1)"
if [ -z "$REPORT" ]; then echo "テストの報告がありません"; exit 1; fi
grep -o '<testsuite [^>]*' "$REPORT"
if ! grep -q 'tests="1"' "$REPORT" || ! grep -q 'skipped="0"' "$REPORT"; then
  echo "StudioE2ETest が 1 件動いていません (飛ばされたか, 数が違います)"
  exit 1
fi
