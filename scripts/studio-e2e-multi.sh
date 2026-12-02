#!/usr/bin/env bash
# 実際の ML-Studio を 2 台起動し, エミュレータの ML-Mobile で接続先の追加, 切り替え, 削除を確認する (CI の studio-e2e ジョブが, studio-e2e.sh の後に使う).
# 1 台目 (A) と 2 台目 (B) は, ポートとデータのディレクトリを分け, 別の名前 (studio-e2e-a.ts.net と studio-e2e-b.ts.net) で QR コードに載せる.
# 5 件の上限の確認では, テストが A と同じ ML-Studio を別の名前 (studio-e2e-c から f までの .ts.net) で追加する. そのため --allowed-host で受け付ける名前に追加する.
# A と B は問題が違う (A は「総菜を作る量」, B は「解約の引き止め」). 切り替えた後に問題の一覧が入れ替わることを確認するため.
#
# 接続コードは使い捨てで 5 分で切れる. 同じ ML-Studio に何度も再接続する (同じ宛先の上書き) 確認もある.
# そのためテストは, 必要なときに studio-e2e-server.py の制御用のポートへ HTTP で要求し, 新しい接続コードを取得する.
#
# 前提: エミュレータが起動済みで, ML-Studio のリポジトリを submodule ごと checkout し, backend の依存を入れてある.
#   STUDIO_DIR     ML-Studio の checkout の場所 (既定は ../studio)
#   MULTI_PORT     A の ML-Studio のポート (既定は 8770). B はその次
#   MULTI_CONTROL  A の制御用のポート (接続コードを再発行する. 既定は 8780). B はその次
#   LOG_DIR        ML-Studio のログのディレクトリ (既定は build/studio-e2e. 失敗したときに artifact にアップロードする)
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$PWD"
STUDIO_DIR="${STUDIO_DIR:-$ROOT/../studio}"
PORT_A="${MULTI_PORT:-8770}"
PORT_B=$((PORT_A + 1))
CONTROL_A="${MULTI_CONTROL:-8780}"
CONTROL_B=$((CONTROL_A + 1))
LOG_DIR="${LOG_DIR:-$ROOT/build/studio-e2e}"
PROBLEM_A="総菜を作る量"
PROBLEM_B="解約の引き止め"
TEST_CLASS="io.github.victor_von_pooh.mlmobile.e2e.StudioMultiE2ETest"

mkdir -p "$LOG_DIR"
WORK="$(mktemp -d)"
PIDS=""

cleanup() {
  local pid
  # ヘルパーに SIGTERM を送ると, ヘルパーが ML-Studio の木ごと止める (数秒で終わらなければ SIGKILL を送る)
  for pid in $PIDS; do kill "$pid" 2>/dev/null || true; done
  # 終了の待ちには上限を付ける (最大 15 秒. 残っていれば SIGKILL を送る)
  for pid in $PIDS; do
    for _ in $(seq 1 15); do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
    kill -9 "$pid" 2>/dev/null || true
  done
  # 接続コードを含むログを残さないよう, ログの接続コードをマスクする (ヘルパーもマスクして書くが, 念のため)
  local log
  for log in "$LOG_DIR"/studio-multi-*.log; do
    [ -f "$log" ] && sed -i.bak -E 's/(code=)[A-Za-z0-9_-]+/\1***/g' "$log" && rm -f "$log.bak"
  done
  rm -rf "$WORK"
}
trap cleanup EXIT

# ML-Studio を起動する前に, アプリとテストの APK をビルドしておく (起動した ML-Studio を長く待たせないため)
./gradlew assembleDebug assembleDebugAndroidTest

# 学習は使わないが, 他のテストと同じく CPU を取り合わないよう 1 スレッドにする
export OMP_NUM_THREADS=1

# ML-Studio を 1 台起動し, サンプルの問題を 1 つ作る. 使い方: start_studio 名前 ポート 制御用のポート 問題の名前
# データのディレクトリは名前ごとの一時ディレクトリにし, ユーザーの手元のディレクトリとカスタムプラグインの設定を使わない
start_studio() {
  local name="$1" port="$2" control="$3" problem="$4" dir token log
  dir="$WORK/$name"
  token="$(openssl rand -hex 16)"
  log="$LOG_DIR/studio-multi-$name.log"
  mkdir -p "$dir"
  ML_STUDIO_E2E_LOOPBACK=1 \
  ML_STUDIO_HOME="$dir/studio" ML_PATHFINDER_HOME="$dir/pathfinder" ML_FATHOM_HOME="$dir/fathom" \
  ML_CREATEARCHITECTURE_HOME="$dir/createarchitecture" ML_CREATEARCHITECTURE_MODULES= \
  ML_DASHBOARD_HOME="$dir/dashboard" \
  ML_PROVIDE_HOME="$dir/provide" ML_PROVIDE_UNITS= ML_PROVIDE_PROCEDURES= \
  ML_STUDIO_TOKEN="$token" \
    python3 "$ROOT/scripts/studio-e2e-server.py" --log "$log" --control-port "$control" --cwd "$STUDIO_DIR/backend" -- \
    uv run --locked ml-studio --mobile --host 127.0.0.1 --port "$port" --mobile-host "studio-e2e-$name.ts.net" \
    --allowed-host studio-e2e-c.ts.net --allowed-host studio-e2e-d.ts.net --allowed-host studio-e2e-e.ts.net --allowed-host studio-e2e-f.ts.net \
    </dev/null >"$dir/helper.out" 2>&1 &
  PIDS="$PIDS $!"
  # ポートが応答するのを待つ (最大 3 分. トークン無しなので 401 でよい)
  local ready=""
  for _ in $(seq 1 180); do
    if ! kill -0 "${PIDS##* }" 2>/dev/null; then echo "ML-Studio $name を起動できませんでした"; sed -E 's/(code=)[A-Za-z0-9_-]+/\1***/g' "$log" "$dir/helper.out"; exit 1; fi
    if curl -s -o /dev/null "http://127.0.0.1:$port/api/mobile/v1/info" && curl -s -f -o /dev/null "http://127.0.0.1:$control/code"; then ready=1; break; fi
    sleep 1
  done
  if [ -z "$ready" ]; then echo "ML-Studio $name のポートが応答しませんでした"; exit 1; fi
  # 問題を作る. 画面と同じ API で, ML-Studio の画面のトークンを使う
  local out code
  out="$(mktemp "$WORK/api.XXXXXX")"
  code="$(curl -sS --max-time 60 -o "$out" -w '%{http_code}' -X POST "http://127.0.0.1:$port/api/problem/problems" \
    -H "x-studio-token: $token" -H 'content-type: application/json' -d "{\"example\": \"$problem\"}")"
  if [ "$code" -ge 400 ]; then echo "ML-Studio $name に問題を作れませんでした ($code): $(cat "$out")"; exit 1; fi
}

start_studio a "$PORT_A" "$CONTROL_A" "$PROBLEM_A"
start_studio b "$PORT_B" "$CONTROL_B" "$PROBLEM_B"

PREFIX="-Pandroid.testInstrumentationRunnerArguments"
./gradlew connectedDebugAndroidTest \
  "$PREFIX.class=$TEST_CLASS" \
  "$PREFIX.studioMultiPortA=$PORT_A" \
  "$PREFIX.studioMultiControlA=$CONTROL_A" \
  "$PREFIX.studioMultiPortB=$PORT_B" \
  "$PREFIX.studioMultiControlB=$CONTROL_B" \
  "$PREFIX.studioMultiProblemA=$PROBLEM_A" \
  "$PREFIX.studioMultiProblemB=$PROBLEM_B"

# 成功したことの確認. 引数が渡らないとテストは何もせずスキップする. プロセスがクラッシュすると, 失敗のレポートだけが残ることもある.
# StudioMultiE2ETest が 3 件実行され, 失敗もスキップも無いことを, レポートで確認する
REPORT="$(find "$ROOT/app/build/outputs/androidTest-results/connected" -name 'TEST-*.xml' | head -1)"
if [ -z "$REPORT" ]; then echo "テストのレポートがありません"; exit 1; fi
grep -o '<testsuite [^>]*' "$REPORT"
if ! grep -q "<testsuite name=\"$TEST_CLASS\" tests=\"3\" failures=\"0\" errors=\"0\" skipped=\"0\"" "$REPORT" \
  || grep -q '<failure' "$REPORT"; then
  echo "StudioMultiE2ETest が 3 件成功していません (スキップされたか, 失敗したか, 数が違います)"
  exit 1
fi
