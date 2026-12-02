#!/usr/bin/env bash
# 本物の ML-Studio を起動し, エミュレータの ML-Mobile からつないで 4 つのタブを通す (CI の studio-e2e ジョブが使う).
# サンプルの問題を 2 つ作り, それぞれに学習のプロジェクト (ML-Dashboard の demo) を関連付ける. 学習を持たない問題も 3 つ作り, 問題は合計で 5 つにする.
# 学習は 3 本開始する (1 つ目の問題は数エポックで終わる学習と動き続ける学習, 2 つ目の問題は動き続ける学習). その後にテストを通す.
# テストの間は, ML-Studio の停止と起動を受け付ける HTTP サーバー (scripts/studio-e2e-control.py) も動かす.
#
# 前提: エミュレータが起動済みで, ML-Studio のリポジトリを submodule ごと checkout し, backend の依存を入れてある.
#   STUDIO_DIR  ML-Studio の checkout の場所 (既定は ../studio)
#   STUDIO_PORT ML-Studio の待ち受けのポート (既定は 8760)
#   CONTROL_PORT 停止と起動を受け付けるサーバーのポート (既定は STUDIO_PORT + 1)
#   LOG_DIR     ML-Studio のログの置き場 (既定は build/studio-e2e. 落ちたときに artifact に上げる)
#
# 接続コードは 5 分で切れるので, エミュレータが起動した後にこの script で ML-Studio を起動する.
# 待ち受けはテスト用に 127.0.0.1 だけ (ML-Studio の ML_STUDIO_E2E_LOOPBACK. エミュレータからは 10.0.2.2 で届く).
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$PWD"
STUDIO_DIR="${STUDIO_DIR:-$ROOT/../studio}"
PORT="${STUDIO_PORT:-8760}"
CONTROL_PORT="${CONTROL_PORT:-$((PORT + 1))}"
LOG_DIR="${LOG_DIR:-$ROOT/build/studio-e2e}"
HOST_NAME="studio-e2e.ts.net"
PROBLEM="解約の引き止め"
OTHER_PROBLEM="総菜を作る量"
PHOTO_BUNDLE="明るさの分類"
# 学習を持たない追加の問題. 問題が 5 つ以上のとき, 実行中の学習の欄が読み込まれることを確認するために使う. 問題は合計で 5 つになる
EXTRA_EXAMPLES=("クーポンを配る相手 (効果の見積もり)" "問い合わせの振り分け (機械学習なし)" "図形の写真の仕分け (自前の学習)")

mkdir -p "$LOG_DIR"
WORK="$(mktemp -d)"
# ML-Studio を起動し直すたびに, 別のログファイルに書く (studio-1.log, studio-2.log, ...)
LOG=""
STARTS=0
TOKEN="$(openssl rand -hex 16)"
PID=""
CODE=""
LONG_IDS=""
CONTROL="$WORK/control"
CONTROL_PID=""
GRADLE_PID=""

# 動き続ける学習 1 本を止める. 使い方: stop_long_job ジョブの ID
# API の停止と強制停止は, プロセスが終わるのを最大 15 秒ずつ待つ (PID の停止の後は待たない)
# 学習のプロセスは ML-Studio と別のセッションで動くので, ML-Studio を止めても, pkill -P でも止まらない
# 順に, API の停止, API の強制停止, ジョブの PID の停止を試す (手元で回したときに学習を残さないため)
stop_long_job() {
  local LONG_ID="$1" pid body
  pid="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["pid"])' \
    "$WORK/dashboard/jobs/$LONG_ID/job.json" 2>/dev/null || true)"
  if [ -z "$pid" ]; then
    echo "ジョブ $LONG_ID の PID を job.json から取得できませんでした. API の停止だけ試します"
  fi
  for body in '{"now": true}' '{"force": true}'; do
    curl -s --max-time 10 -X POST "http://127.0.0.1:$PORT/api/train/jobs/$LONG_ID/stop" \
      -H "x-studio-token: $TOKEN" -H 'content-type: application/json' -d "$body" >/dev/null 2>&1 || true
    for _ in $(seq 1 15); do
      if [ -n "$pid" ] && ! kill -0 "$pid" 2>/dev/null; then return 0; fi
      if [ -z "$pid" ]; then break; fi
      sleep 1
    done
  done
  if [ -z "$pid" ]; then return 0; fi
  echo "API で止まらなかったので, 学習のプロセス $pid を止めます"
  pkill -P "$pid" 2>/dev/null || true
  kill "$pid" 2>/dev/null || true
}

# ML-Studio のプロセス (uv run と, その下の Python) にシグナルを送る. 使い方: signal_studio シグナルの名前
signal_studio() {
  if [ -z "$PID" ]; then return 0; fi
  pkill "-$1" -P "$PID" 2>/dev/null || true
  kill "-$1" "$PID" 2>/dev/null || true
}

cleanup() {
  local id log
  # テストが途中で失敗したときは, テストのプロセスと, 停止を受け付けるサーバーが残るので, 両方を終了する
  if [ -n "$GRADLE_PID" ]; then kill "$GRADLE_PID" 2>/dev/null || true; fi
  if [ -n "$CONTROL_PID" ]; then kill "$CONTROL_PID" 2>/dev/null || true; fi
  # 一時停止したまま終わったときに API で学習を止められるよう, 先に再開する
  signal_studio CONT
  for id in $LONG_IDS; do stop_long_job "$id"; done
  # uv run の下の Python も止める (子のプロセスごと)
  signal_studio TERM
  # 接続コードを含むログを残さないよう, ログの接続コードを伏せる
  for log in "$LOG_DIR"/studio-*.log; do
    if [ -f "$log" ]; then sed -i.bak -E 's/(code=)[A-Za-z0-9_-]+/\1***/g' "$log" && rm -f "$log.bak"; fi
  done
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
  code="$(curl -sS --max-time "${API_TIMEOUT:-60}" -o "$out" -w '%{http_code}' -X "$1" "$API$2" \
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

# ML-Studio を起動し, 接続コードが出てサーバーが応答するまで待つ (最大 3 分). 接続コードは CODE に入れる
# 5 つの段階のデータのディレクトリを, 作業用の一時ディレクトリにする
# ユーザーの手元のディレクトリと, 環境変数で指定するユーザー独自のモジュール (モデルの部品と推論の手順) は使わない
# 起動し直してもディレクトリは同じなので, 問題と学習は残る
# スマホのトークンは ML-Studio のメモリにだけあるので, 起動し直すと使えなくなる
start_studio() {
  STARTS=$((STARTS + 1))
  LOG="$LOG_DIR/studio-$STARTS.log"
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
  CODE=""
  for _ in $(seq 1 180); do
    if ! kill -0 "$PID" 2>/dev/null; then echo "ML-Studio が起動できませんでした" >&2; mask_log >&2; return 1; fi
    CODE="$(grep -o 'code=[A-Za-z0-9_-]*' "$LOG" | head -1 | cut -d= -f2 || true)"
    # 接続コードが出ていて, サーバーが応答すれば (トークン無しなので 401 でよい) 始める
    if [ -n "$CODE" ] && curl -s -o /dev/null "http://127.0.0.1:$PORT/api/mobile/v1/info"; then return 0; fi
    CODE=""
    sleep 1
  done
  echo "ML-Studio の接続コードが出ませんでした" >&2
  mask_log >&2
  return 1
}

# ML-Studio を停止し, プロセスが終わってポートが閉じるまで待つ (最大 30 秒)
# 30 秒で終わらなければ, KILL のシグナルを送る
stop_studio() {
  signal_studio TERM
  for _ in $(seq 1 30); do
    if ! kill -0 "$PID" 2>/dev/null \
      && ! curl -s -o /dev/null --max-time 2 "http://127.0.0.1:$PORT/api/mobile/v1/info"; then
      PID=""
      return 0
    fi
    sleep 1
  done
  echo "ML-Studio が 30 秒で停止しなかったので, KILL のシグナルを送ります" >&2
  signal_studio KILL
  sleep 2
  if curl -s -o /dev/null --max-time 2 "http://127.0.0.1:$PORT/api/mobile/v1/info"; then
    echo "ML-Studio のポートが閉じませんでした" >&2
    return 1
  fi
  PID=""
}

# テストの要求 (scripts/studio-e2e-control.py が書く) を 1 つ処理し, 応答を書く
# stop と start は ML-Studio を停止して起動し直す. 起動し直すとスマホのトークンが使えなくなる
# pause と resume は ML-Studio のプロセスを一時停止して再開する
# 一時停止では, トークンを残したまま ML-Studio が応答しない状態を作る (Tailscale を切ったときと同じ)
handle_control() {
  local action result body=""
  action="$(cat "$CONTROL/request")"
  rm -f "$CONTROL/request"
  echo "テストの要求: $action"
  result="ok"
  case "$action" in
    stop) stop_studio || result="error" ;;
    start) if start_studio; then body="$CODE"; else result="error"; fi ;;
    pause) signal_studio STOP ;;
    resume) signal_studio CONT ;;
    *) result="error"; body="未対応の操作です: $action" ;;
  esac
  if [ "$result" = "error" ] && [ -z "$body" ]; then body="$action に失敗しました. ML-Studio のログを確認してください"; fi
  printf '%s\n%s' "$result" "$body" >"$CONTROL/response.tmp"
  mv "$CONTROL/response.tmp" "$CONTROL/response"
}

start_studio || exit 1

# 問題を作り, 学習のプロジェクト (ML-Dashboard の demo: 外のデータも重いライブラリも要らない, 2 本の渦巻きの分類) を結び付ける
# 結び付けは画面で書き出す手順の代わり. 問題ごとに demo を別のフォルダにコピーする (学習の出力が混ざらないため)
# 使い方: create_problem_with_project サンプルの名前 プロジェクトの名前 (問題の ID とプロジェクトの ID を, 空白で区切って出す)
create_problem_with_project() {
  local created problem_id project project_yaml project_id
  created="$(api POST /problem/problems "{\"example\": \"$1\"}")"
  problem_id="$(printf '%s' "$created" | json_get 'd["id"]')"
  if [ -z "$problem_id" ]; then echo "問題の ID を取得できませんでした: $created" >&2; return 1; fi
  project="$WORK/project-$2"
  cp -R "$STUDIO_DIR/ML-Dashboard/demo" "$project"
  # 結び付けは, ML-Pathfinder の problem.yaml の project (path, dataset, model_spec) の形に頼っている
  # 追記の前に, 改行で終わっていることと, project がまだ無いことを確認する (確認できなければ失敗にする)
  project_yaml="$WORK/pathfinder/problems/$problem_id/problem.yaml"
  "$STUDIO_DIR/backend/.venv/bin/python" - "$project_yaml" "$project" <<'PY' || return 1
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
    "{\"path\": \"$project\", \"name\": \"$2\", \"python\": \"$STUDIO_DIR/backend/.venv/bin/python\"}" >/dev/null
  project_id="$(api POST "/train/problems/$problem_id/project" | json_get 'd["id"]')"
  if [ -z "$project_id" ]; then echo "学習のプロジェクトを問題に結び付けられませんでした" >&2; return 1; fi
  echo "$problem_id $project_id"
}

# 写真を受け付ける推論パッケージ (画像の分類) を作り, 問題に結び付ける
# 小さな明るい画像と暗い画像から, ML-EDA でデータセットを書き出す. 重みは学習せず, 乱数の初期値のままにする (ダウンロードはしない)
# 登録の応答で, 写真を受け付けること (accepts_photo) と, 問題に結び付いたこと (problem_note が null) を確認する
# 使い方: create_photo_bundle 問題の ID
create_photo_bundle() {
  local photo="$WORK/photo"
  "$STUDIO_DIR/backend/.venv/bin/python" - "$photo" <<'PY' || return 1
import sys
from pathlib import Path

import numpy as np
import torch
import yaml
from ml_eda import export_dataset, load_data
from ml_modelcontrol import build_model
from PIL import Image

root = Path(sys.argv[1])
rng = np.random.default_rng(0)
for label, base in (("light", 200), ("dark", 50)):
    (root / "raw" / label).mkdir(parents=True)
    for index in range(6):
        pixels = np.clip(base + rng.normal(0, 10, (8, 8, 3)), 0, 255).astype(np.uint8)
        Image.fromarray(pixels).save(root / "raw" / label / f"{index}.png")
recipe = {
    "format_version": 1, "target": "label", "task": "classification",
    "item_steps": [{"op": "resize", "width": 8, "height": 8}, {"op": "normalize"}],
    "split": {"method": "stratified", "valid": 0.34, "seed": 0},
}
export_dataset(load_data(root / "raw"), recipe, root / "dataset")
spec = {
    "format_version": 1,
    "inputs": {"x": {"shape": [2, 3, 8, 8]}},
    "nodes": {
        "flat": {"unit": "nn.Flatten", "inputs": "x"},
        "head": {"unit": "nn.Linear", "params": {"in_features": 192, "out_features": 2}, "inputs": "flat"},
    },
    "outputs": {"logits": "head"},
}
(root / "spec.yaml").write_text(yaml.safe_dump(spec), encoding="utf-8")
torch.save(build_model(spec, seed=0).state_dict(), root / "weights.pt")
PY
  # torch の初回の読み込みがあるので, この呼び出しだけタイムアウトを長くする
  local response
  response="$(API_TIMEOUT=180 api POST /infer/bundles/create \
    "{\"name\": \"$PHOTO_BUNDLE\", \"spec\": \"$photo/spec.yaml\", \"dataset\": \"$photo/dataset\", \"weights\": \"$photo/weights.pt\", \"problem\": \"$1\"}")" || return 1
  if [ "$(printf '%s' "$response" | json_get 'd.get("accepts_photo") is True and d.get("problem_note") is None')" != "True" ]; then
    echo "写真を受け付けるパッケージを問題に結び付けられませんでした: $response" >&2
    return 1
  fi
}

# 学習を開始する. 使い方: start_job プロジェクトの ID リクエストの JSON
start_job() { api POST "/train/projects/$1/jobs" "$2"; }
# 一時的な API の失敗では止めず, 理由 (api が出す) を残して次の確認に進む
job_state() { api GET "/train/jobs/$1" | json_get 'd["state"]' || true; }

# 動き続ける学習 (エポックが 10 万. テストが終わるまで動き続ける) を開始し, エポックが進み始めるのを待つ
# テストの最後に画面から止め, 止まらなければスクリプトの終了時に止める (ジョブの ID を LONG_IDS に足す)
start_long_job() {
  local long id epoch=0
  long="$(start_job "$1" '{"script": "train.py", "config_text": "trainer:\n  epochs: 100000\n"}')"
  id="$(printf '%s' "$long" | json_get 'd["id"]')"
  if [ -z "$id" ]; then echo "動き続ける学習を開始できませんでした: $long" >&2; return 1; fi
  LONG_IDS="$LONG_IDS $id"
  # 進みが出てから画面を開く
  for _ in $(seq 1 60); do
    epoch="$(api GET "/train/jobs/$id" | json_get '(d.get("progress") or {}).get("epoch", 0)' || true)"
    epoch="${epoch:-0}"
    if [ "$epoch" != 0 ]; then break; fi
    sleep 1
  done
  if [ "$epoch" = 0 ]; then echo "動き続ける学習が 60 秒たってもエポックが進みませんでした" >&2; mask_log >&2; return 1; fi
}

# サンプルの問題を 2 つ作り, 学習のプロジェクトを結び付ける
# 1 つ目は問題と学習のタブに, 2 つ目は実行中の学習の欄 (2 つの問題の学習が並ぶ) に使う. 画面と同じ API で, ML-Studio の画面のトークンを使う
API="http://127.0.0.1:$PORT/api"
STUDIO_HEADER="x-studio-token: $TOKEN"
read -r PROBLEM_ID PROJECT_ID <<<"$(create_problem_with_project "$PROBLEM" spiral)"
read -r OTHER_PROBLEM_ID OTHER_PROJECT_ID <<<"$(create_problem_with_project "$OTHER_PROBLEM" spiral-other)"
if [ -z "$PROJECT_ID" ] || [ -z "$OTHER_PROJECT_ID" ]; then echo "問題か学習のプロジェクトを用意できませんでした"; exit 1; fi

EXTRA_IDS=()
for example in "${EXTRA_EXAMPLES[@]}"; do
  extra_id="$(api POST /problem/problems "{\"example\": \"$example\"}" | json_get 'd["id"]')"
  if [ -z "$extra_id" ]; then echo "追加の問題 $example を作れませんでした"; exit 1; fi
  EXTRA_IDS+=("$extra_id")
done

# 1 つ目の問題に, 写真を受け付けるパッケージを結び付ける (写真のタブで使う)
create_photo_bundle "$PROBLEM_ID" || exit 1

# 1 つ目の問題で学習を 2 本開始する. 先に数エポックで終わる学習を開始して終わるのを待ち, 次に動き続ける学習を開始する
SHORT="$(start_job "$PROJECT_ID" '{"script": "train.py", "config_path": "configs/experiment/examples/quick.yaml"}')"
SHORT_ID="$(printf '%s' "$SHORT" | json_get 'd["id"]')"
if [ -z "$SHORT_ID" ]; then echo "短い学習を開始できませんでした: $SHORT"; exit 1; fi
for _ in $(seq 1 120); do
  if [ "$(job_state "$SHORT_ID")" = "completed" ]; then break; fi
  sleep 1
done
if [ "$(job_state "$SHORT_ID")" != "completed" ]; then echo "短い学習が 120 秒で完了しませんでした"; mask_log; exit 1; fi
start_long_job "$PROJECT_ID"
# 2 つ目の問題でも, 動き続ける学習を開始する
start_long_job "$OTHER_PROJECT_ID"

# 5 つの段階の状態を, ML-Studio の画面が使う段階ごとの API から取得する (問題のタブの状態と確認する)
# 2 つの問題の分を取る (問題のタブには 2 つの問題の段階が並び, どちらの行かをテストが決めないため)
# 使い方: stage_states 問題の ID (状態をカンマで区切って出す)
stage_states() {
  local stages="" stage state
  for stage in problem data model train infer; do
    state="$(api GET "/$stage/progress?problem=$1" | json_get 'd["state"]')"
    stages="$stages${stages:+,}$state"
  done
  echo "$stages"
}
STAGES="$(stage_states "$PROBLEM_ID")"
OTHER_STAGES="$(stage_states "$OTHER_PROBLEM_ID")"
# 追加の問題の状態は, 問題ごとに "/" で区切って渡す. ";" はシェルが解釈するため使わない
EXTRA_STAGES=""
for extra_id in "${EXTRA_IDS[@]}"; do
  EXTRA_STAGES="$EXTRA_STAGES${EXTRA_STAGES:+/}$(stage_states "$extra_id")"
done
echo "段階の状態: $STAGES / $OTHER_STAGES / $EXTRA_STAGES"

# テストが ML-Studio の停止と起動を要求できるよう, 要求を受け付けるサーバーを起動する
mkdir -p "$CONTROL"
python3 "$ROOT/scripts/studio-e2e-control.py" "$CONTROL_PORT" "$CONTROL" >"$LOG_DIR/control.log" 2>&1 &
CONTROL_PID=$!
# サーバーが起動できたかを, プロセスとポートへの接続で確認する (最大 10 秒)
CONTROL_READY=""
for _ in $(seq 1 20); do
  if ! kill -0 "$CONTROL_PID" 2>/dev/null; then break; fi
  if curl -s -o /dev/null --max-time 2 "http://127.0.0.1:$CONTROL_PORT/"; then CONTROL_READY=1; break; fi
  sleep 0.5
done
if [ -z "$CONTROL_READY" ]; then
  echo "停止と起動を受け付けるサーバーが起動できませんでした"
  cat "$LOG_DIR/control.log"
  exit 1
fi

# テストはバックグラウンドで実行し, その間に要求を処理する
PREFIX="-Pandroid.testInstrumentationRunnerArguments"
./gradlew connectedDebugAndroidTest \
  "$PREFIX.class=io.github.victor_von_pooh.mlmobile.e2e.StudioE2ETest" \
  "$PREFIX.studioCode=$CODE" \
  "$PREFIX.studioPort=$PORT" \
  "$PREFIX.studioControlPort=$CONTROL_PORT" \
  "$PREFIX.studioOtherProblem=$OTHER_PROBLEM" \
  "$PREFIX.studioPhotoBundle=$PHOTO_BUNDLE" \
  "$PREFIX.studioStages=$STAGES" \
  "$PREFIX.studioOtherStages=$OTHER_STAGES" \
  "$PREFIX.studioExtraStages=$EXTRA_STAGES" </dev/null &
GRADLE_PID=$!
while kill -0 "$GRADLE_PID" 2>/dev/null; do
  if [ -f "$CONTROL/request" ]; then handle_control; fi
  sleep 0.5
done
# テストの終了コードを受け取る (失敗なら set -e でここで終わる)
wait "$GRADLE_PID"
GRADLE_PID=""

# 通ったことの確認 (接続コードの引数が渡らないとテストは何もせずスキップする. プロセスがクラッシュすると, 失敗のレポートだけが残ることもある)
# StudioE2ETest が 1 件動き, 失敗もスキップも無いことを, レポートで確認する
REPORT="$(find "$ROOT/app/build/outputs/androidTest-results/connected" -name 'TEST-*.xml' | head -1)"
if [ -z "$REPORT" ]; then echo "テストの報告がありません"; exit 1; fi
grep -o '<testsuite [^>]*' "$REPORT"
if ! grep -q '<testsuite name="io.github.victor_von_pooh.mlmobile.e2e.StudioE2ETest" tests="1" failures="0" errors="0" skipped="0"' "$REPORT" \
  || grep -q '<failure' "$REPORT"; then
  echo "StudioE2ETest が 1 件通っていません (スキップされたか, 失敗したか, 数が違います)"
  exit 1
fi
