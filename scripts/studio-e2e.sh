#!/usr/bin/env bash
# 本物の ML-Studio を起動し, エミュレータの ML-Mobile からつないで 4 つのタブを通す (CI の studio-e2e ジョブが使う).
# サンプルの問題に学習のプロジェクト (ML-Dashboard の demo) を結び付け, 学習を 2 本 (数エポックで終わる学習と, 動き続ける学習) 開始してから通す.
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
LONG_ID=""

# 動き続ける学習を止める. API の停止と強制停止は, プロセスが終わるのを最大 15 秒ずつ待つ (PID の停止の後は待たない)
# 学習のプロセスは ML-Studio と別のセッションで動くので, ML-Studio を止めても, pkill -P でも止まらない
# 順に, API の停止, API の強制停止, ジョブの PID の停止を試す (手元で回したときに学習を残さないため)
stop_long_job() {
  if [ -z "$LONG_ID" ]; then return 0; fi
  local pid body
  pid="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["pid"])' \
    "$WORK/dashboard/jobs/$LONG_ID/job.json" 2>/dev/null || true)"
  if [ -z "$pid" ]; then return 0; fi
  for body in '{"now": true}' '{"force": true}'; do
    curl -s --max-time 10 -X POST "http://127.0.0.1:$PORT/api/train/jobs/$LONG_ID/stop" \
      -H "x-studio-token: $TOKEN" -H 'content-type: application/json' -d "$body" >/dev/null 2>&1 || true
    for _ in $(seq 1 15); do
      if ! kill -0 "$pid" 2>/dev/null; then return 0; fi
      sleep 1
    done
  done
  echo "API で止まらなかったので, 学習のプロセス $pid を止めます"
  pkill -P "$pid" 2>/dev/null || true
  kill "$pid" 2>/dev/null || true
}

cleanup() {
  stop_long_job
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

# JSON の応答 (標準入力) から値を読む. 式の d が応答 (例: json_get 'd["id"]')
json_get() { python3 -c "import json,sys; d=json.load(sys.stdin); print($1)"; }

# ML-Studio の API を呼び, 応答の本文を出す. 失敗したときは状態コードと本文 (理由) を出す (curl -f は理由を出さないため)
# 使い方: api メソッド パス [本文]
api() {
  local out code
  out="$(mktemp "$WORK/api.XXXXXX")"
  code="$(curl -sS --max-time 60 -o "$out" -w '%{http_code}' -X "$1" "$API$2" \
    -H "$STUDIO_HEADER" -H 'content-type: application/json' ${3:+-d "$3"})"
  if [ "$code" -ge 400 ]; then
    echo "$1 $2 が $code を返しました: $(cat "$out")" >&2
    return 1
  fi
  cat "$out"
}

# ログの接続コードを伏せて出す (失敗の道の表示でも, 接続コードを残さない)
mask_log() { sed -E 's/(code=)[A-Za-z0-9_-]+/\1***/g' "$LOG"; }

# 接続コードは 5 分で切れるので, ML-Studio を起動する前にアプリとテストの APK を組み立てておく
./gradlew assembleDebug assembleDebugAndroidTest

# 学習はエミュレータと CPU を取り合わないよう 1 スレッドで動かす
export OMP_NUM_THREADS=1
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

# サンプルの問題を 1 つ作る (問題のタブに出す). 画面と同じ API で, ML-Studio の画面のトークンを使う
API="http://127.0.0.1:$PORT/api"
STUDIO_HEADER="x-studio-token: $TOKEN"
CREATED="$(api POST /problem/problems "{\"example\": \"$PROBLEM\"}")"
PROBLEM_ID="$(printf '%s' "$CREATED" | json_get 'd["id"]')"
if [ -z "$PROBLEM_ID" ]; then echo "問題の ID を取得できませんでした: $CREATED"; exit 1; fi

# 学習のプロジェクトを用意する. ML-Dashboard の demo (外のデータも重いライブラリも要らない, 2 本の渦巻きの分類) を使い,
# 問題に結び付けて登録する (画面で書き出す手順の代わり)
PROJECT="$WORK/project"
cp -R "$STUDIO_DIR/ML-Dashboard/demo" "$PROJECT"
# 結び付けは, ML-Pathfinder の problem.yaml の project (path, dataset, model_spec) の形に頼っている
# 追記の前に, 改行で終わっていることと, project がまだ無いことを確認する (確認できなければ失敗にする)
PROBLEM_YAML="$WORK/pathfinder/problems/$PROBLEM_ID/problem.yaml"
"$STUDIO_DIR/backend/.venv/bin/python" - "$PROBLEM_YAML" "$PROJECT" <<'PY'
import sys
import yaml

path, project = sys.argv[1:3]
text = open(path, encoding="utf-8").read()
if not text.endswith("\n"):
    sys.exit(f"{path} が改行で終わっていないので, project を追記できません")
loaded = yaml.safe_load(text)
if not isinstance(loaded, dict) or "project" in loaded:
    sys.exit(f"{path} が想定の形ではありません (project が既にあるか, 辞書でありません)")
with open(path, "a", encoding="utf-8") as file:
    file.write(f"project:\n  path: {project}\n  dataset: null\n  model_spec: null\n")
PY
api POST /train/projects \
  "{\"path\": \"$PROJECT\", \"name\": \"spiral\", \"python\": \"$STUDIO_DIR/backend/.venv/bin/python\"}" >/dev/null
PROJECT_ID="$(api POST "/train/problems/$PROBLEM_ID/project" | json_get 'd["id"]')"
if [ -z "$PROJECT_ID" ]; then echo "学習のプロジェクトを問題に結び付けられませんでした"; exit 1; fi

# 学習を 2 本開始する. 先に数エポックで終わる学習を開始して終わるのを待ち, 次にエポックが 10 万の学習を開始する
# (テストが終わるまで動き続ける. テストの最後に画面から止め, 止まらなければスクリプトの終了時に止める)
start_job() { api POST "/train/projects/$PROJECT_ID/jobs" "$1"; }
# 一時的な API の失敗では止めず, 理由 (api が出す) を残して次の確認に進む
job_state() { api GET "/train/jobs/$1" | json_get 'd["state"]' || true; }
SHORT="$(start_job '{"script": "train.py", "config_path": "configs/experiment/examples/quick.yaml"}')"
SHORT_ID="$(printf '%s' "$SHORT" | json_get 'd["id"]')"
if [ -z "$SHORT_ID" ]; then echo "短い学習を開始できませんでした: $SHORT"; exit 1; fi
for _ in $(seq 1 120); do
  if [ "$(job_state "$SHORT_ID")" = "completed" ]; then break; fi
  sleep 1
done
if [ "$(job_state "$SHORT_ID")" != "completed" ]; then echo "短い学習が 120 秒で完了しませんでした"; mask_log; exit 1; fi
LONG="$(start_job '{"script": "train.py", "config_text": "trainer:\n  epochs: 100000\n"}')"
LONG_ID="$(printf '%s' "$LONG" | json_get 'd["id"]')"
if [ -z "$LONG_ID" ]; then echo "長い学習を開始できませんでした: $LONG"; exit 1; fi
# 長い学習がエポックを進め始めるのを待つ (進みが出てから画面を開く)
EPOCH=0
for _ in $(seq 1 60); do
  EPOCH="$(api GET "/train/jobs/$LONG_ID" | json_get '(d.get("progress") or {}).get("epoch", 0)' || true)"
  EPOCH="${EPOCH:-0}"
  if [ "$EPOCH" != 0 ]; then break; fi
  sleep 1
done
if [ "$EPOCH" = 0 ]; then echo "長い学習が 60 秒でエポックを進めませんでした"; mask_log; exit 1; fi

# 5 つの段階の状態を, ML-Studio の画面が使う段階ごとの API から取得する (問題のタブの状態と確認する)
STAGES=""
for stage in problem data model train infer; do
  state="$(api GET "/$stage/progress?problem=$PROBLEM_ID" | json_get 'd["state"]')"
  STAGES="$STAGES${STAGES:+,}$state"
done
echo "段階の状態: $STAGES"

PREFIX="-Pandroid.testInstrumentationRunnerArguments"
./gradlew connectedDebugAndroidTest \
  "$PREFIX.class=io.github.victor_von_pooh.mlmobile.e2e.StudioE2ETest" \
  "$PREFIX.studioCode=$CODE" \
  "$PREFIX.studioPort=$PORT" \
  "$PREFIX.studioStages=$STAGES"

# 飛ばされていないことの確認 (接続コードの引数が渡らないとテストは何もせず飛ばすので, 飛ばしたまま通ったことにしない)
REPORT="$(find "$ROOT/app/build/outputs/androidTest-results/connected" -name 'TEST-*.xml' | head -1)"
if [ -z "$REPORT" ]; then echo "テストの報告がありません"; exit 1; fi
grep -o '<testsuite [^>]*' "$REPORT"
if ! grep -q 'tests="1"' "$REPORT" || ! grep -q 'skipped="0"' "$REPORT"; then
  echo "StudioE2ETest が 1 件動いていません (飛ばされたか, 数が違います)"
  exit 1
fi
