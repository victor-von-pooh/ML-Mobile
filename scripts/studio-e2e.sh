#!/usr/bin/env bash
# 本物の ML-Studio を起動し, エミュレータの ML-Mobile から接続して 4 つのタブを確認する (CI の studio-e2e ジョブが使う).
# サンプルの問題を 2 つ作り, それぞれに学習のプロジェクト (ML-Dashboard の demo) を関連付ける. 追加の問題も 4 つ作り, 問題は合計で 6 つにする. 追加の問題のうち 1 つには, 学習の警告のための学習を結び付ける (学習を持つ問題は 3 つ, 持たない問題は 3 つになる).
# 学習は 5 本開始する. 1 つ目の問題は数エポックで終わる学習と動き続ける学習, 2 つ目の問題は動き続ける学習. 残りの 2 本は学習の警告のための学習.
# 学習の警告と赤の判定のサンプルも作る. 学習の警告は, 追加の問題の 1 つに, loss が NaN になる学習と下がらない学習を 1 本ずつ開始する.
# 赤の判定は, ラベルを入れ替えた実際の小さな学習から推論パッケージを作り, 追加の問題の 1 つで推論する. その後にテストを実行する.
# ML-Studio は scripts/studio-e2e-server.py が疑似端末の下で動かす. テストは, このサーバーの HTTP エンドポイントで ML-Studio の停止, 起動, 一時停止, 再開を要求する.
#
# 前提: エミュレータが起動済みで, ML-Studio のリポジトリを submodule ごと checkout し, backend の依存をインストールしてある.
#   STUDIO_DIR  ML-Studio の checkout の場所 (既定は ../studio)
#   STUDIO_PORT ML-Studio の待ち受けのポート (既定は 8760)
#   CONTROL_PORT 停止と起動を受け付けるサーバー (studio-e2e-server.py) のポート (既定は STUDIO_PORT + 1)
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
# 追加の問題. 問題が 5 つ以上のとき, 実行中の学習の欄が読み込まれることを確認するために使う. 問題は合計で 6 つになる
# 1 つ目には学習の警告が付く学習を, 3 つ目には赤の判定の結果を結び付ける (1 つ目と 2 つ目の問題の手順を変えないため)
# 2 つの問題の名前は空白を含み, instrumentation の引数で渡せないので, StudioE2ETest の定数と合わせる
# 4 つ目は既製のモデルの推論パッケージ (写真のタブで使う). 問題の設定で選んだ既製のモデルが resnet18 なので, 同じモデルの推論パッケージを結び付ける
EXTRA_EXAMPLES=("クーポンを配る相手 (効果の見積もり)" "問い合わせの振り分け (機械学習なし)" "図形の写真の仕分け (自前の学習)" "写真の仕分け (既製のモデル)")
WARNING_PROBLEM="${EXTRA_EXAMPLES[0]}"
BAD_PROBLEM="${EXTRA_EXAMPLES[2]}"
BAD_BUNDLE="ラベルを入れ替えた明るさの分類"
# 赤の判定の学習に渡すジョブの識別子. この ML-Studio の学習・評価の段階には無いジョブなので, 結果の詳細から曲線を開くと
# 学習のタブに「一覧にありません」の文が表示される (別の Mac で学習した推論パッケージと同じ状態)
BAD_JOB="0123456789ab"
VECTOR_BUNDLE="明るさの出力の値"
READY_BUNDLE="既製の画像の分類"

mkdir -p "$LOG_DIR"
WORK="$(mktemp -d)"
# ML-Studio のログは, 起動し直しても同じファイルに追記する (サーバーが書く)
LOG="$LOG_DIR/studio-single.log"
: >"$LOG"
TOKEN="$(openssl rand -hex 16)"
CODE=""
LONG_IDS=""
CONTROL_PID=""
CONTROL_URL="http://127.0.0.1:$CONTROL_PORT"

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

cleanup() {
  local id log
  # 一時停止したまま終わったときに API で学習を止められるよう, 先に再開する (サーバーも, 停止の前に SIGCONT を送る)
  curl -s --max-time 10 -X POST "$CONTROL_URL/resume" >/dev/null 2>&1 || true
  for id in $LONG_IDS; do stop_long_job "$id"; done
  # サーバーに SIGTERM を送ると, サーバーが ML-Studio のプロセスグループ全体を止める (数秒で終わらなければ SIGKILL を送る)
  if [ -n "$CONTROL_PID" ]; then
    kill "$CONTROL_PID" 2>/dev/null || true
    # 終了を待つ時間に上限を付ける (最大 15 秒. 残っていれば SIGKILL を送る)
    for _ in $(seq 1 15); do kill -0 "$CONTROL_PID" 2>/dev/null || break; sleep 1; done
    kill -9 "$CONTROL_PID" 2>/dev/null || true
  fi
  # 接続コードを含むログを残さないよう, ログの接続コードをマスクする (サーバーもマスクして書くが, 念のため)
  for log in "$LOG_DIR"/studio-*.log; do
    if [ -f "$log" ]; then sed -i.bak -E 's/(code=)[A-Za-z0-9_-]+/\1***/g' "$log" && rm -f "$log.bak"; fi
  done
  rm -rf "$WORK"
}
trap cleanup EXIT

# JSON の応答 (標準入力) から値を読む. 式の d が応答 (例: json_get 'd["id"]')
json_get() { python3 -c "import json,sys; d=json.load(sys.stdin); print($1)"; }

# ML-Studio の API を呼び, 応答の本文を出力する. 失敗したときは状態コードと本文 (理由) を出力する (curl -f は理由を出力しないため)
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

# ログの接続コードをマスクして出力する (失敗したときの表示でも, 接続コードを残さない)
mask_log() { sed -E 's/(code=)[A-Za-z0-9_-]+/\1***/g' "$LOG"; }

# 接続コードは 5 分で切れるので, ML-Studio を起動する前にアプリとテストの APK をビルドしておく
./gradlew assembleDebug assembleDebugAndroidTest

# 学習はエミュレータと CPU を取り合わないよう 1 スレッドで動かす
export OMP_NUM_THREADS=1

# ML-Studio を, 疑似端末の下で動かすサーバー (studio-e2e-server.py) の下で起動し, 接続コードが表示されてポートが応答するまで待つ (最大 3 分). 接続コードは CODE に入れる
# 5 つの段階のデータのディレクトリを, 作業用の一時ディレクトリにする
# ユーザーの手元のディレクトリと, 環境変数で指定するユーザー独自のモジュール (モデルの部品と推論の手順) は使わない
# 起動し直してもディレクトリは同じなので, 問題と学習は残る
# スマホのトークンは ML-Studio のメモリにだけあるので, 起動し直すと使えなくなる
# サーバーは, ML-Studio の停止, 起動, 一時停止, 再開をテストの要求で行う (テストの間も動き続ける)
start_studio() {
  ML_STUDIO_E2E_LOOPBACK=1 \
  ML_STUDIO_HOME="$WORK/studio" ML_PATHFINDER_HOME="$WORK/pathfinder" ML_FATHOM_HOME="$WORK/fathom" \
  ML_CREATEARCHITECTURE_HOME="$WORK/createarchitecture" ML_CREATEARCHITECTURE_MODULES= \
  ML_DASHBOARD_HOME="$WORK/dashboard" ML_DASHBOARD_MAX_JOBS=8 \
  ML_PROVIDE_HOME="$WORK/provide" ML_PROVIDE_UNITS= ML_PROVIDE_PROCEDURES= \
  ML_STUDIO_TOKEN="$TOKEN" \
    python3 "$ROOT/scripts/studio-e2e-server.py" --log "$LOG" --control-port "$CONTROL_PORT" --studio-port "$PORT" --cwd "$STUDIO_DIR/backend" -- \
    uv run --locked ml-studio --mobile --host 127.0.0.1 --port "$PORT" --mobile-host "$HOST_NAME" \
    </dev/null >"$LOG_DIR/control.log" 2>&1 &
  CONTROL_PID=$!
  CODE=""
  for _ in $(seq 1 180); do
    if ! kill -0 "$CONTROL_PID" 2>/dev/null; then echo "ML-Studio が起動できませんでした" >&2; mask_log >&2; cat "$LOG_DIR/control.log" >&2; return 1; fi
    # 接続コードが表示されていて, サーバーが応答すれば (トークン無しなので 401 でよい) 始める
    if curl -s -o /dev/null "http://127.0.0.1:$PORT/api/mobile/v1/info"; then
      CODE="$(curl -s -f --max-time 5 "$CONTROL_URL/code" || true)"
      if [ -n "$CODE" ]; then return 0; fi
    fi
    sleep 1
  done
  echo "ML-Studio の接続コードが表示されませんでした" >&2
  mask_log >&2
  return 1
}

start_studio || exit 1

# 問題を作り, 学習のプロジェクト (ML-Dashboard の demo: 外のデータも重いライブラリも必要ない, 2 本の渦巻きの分類) を結び付ける
# 結び付けは画面で書き出す手順の代わり. 問題ごとに demo を別のフォルダにコピーする (学習の出力が混ざらないため)
# 使い方: create_problem_with_project サンプルの名前 プロジェクトの名前 (問題の ID とプロジェクトの ID を, 空白で区切って出力する)
create_problem_with_project() {
  local created problem_id project_id
  created="$(api POST /problem/problems "{\"example\": \"$1\"}")"
  problem_id="$(printf '%s' "$created" | json_get 'd["id"]')"
  if [ -z "$problem_id" ]; then echo "問題の ID を取得できませんでした: $created" >&2; return 1; fi
  project_id="$(link_project "$problem_id" "$2")" || return 1
  echo "$problem_id $project_id"
}

# 作った問題に, 学習のプロジェクト (demo のコピー) を結び付ける. プロジェクトは $WORK/project-<プロジェクトの名前> に置く
# 使い方: link_project 問題の ID プロジェクトの名前 (プロジェクトの ID を出力する)
link_project() {
  local problem_id="$1" project project_yaml project_id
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
  echo "$project_id"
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

# 既製のモデルの推論パッケージ (torchvision の resnet18) を作り, 既製のモデルの問題に結び付ける
# 重みは学習せず, 取得元 (download.pytorch.org) からダウンロードする (約 45 MB. 取得済みなら PyTorch の保存場所 (~/.cache/torch/hub/checkpoints) のものを使う. CI はこの場所をキャッシュし, キャッシュに無いときはエミュレータの前の step でダウンロードする)
# ML-Studio の画面から作る経路 (POST /infer/bundles/ready) は問題に結び付かないので, 同じ関数で作ったディレクトリを, 問題を指定して登録する
# 登録の応答で, 写真を受け付けること (accepts_photo) と, 問題に結び付いたこと (problem_note が null) を確認する
# 使い方: create_ready_bundle 問題の ID
create_ready_bundle() {
  local started="$SECONDS" response
  "$STUDIO_DIR/backend/.venv/bin/python" - "$WORK/ready" "$READY_BUNDLE" <<'PY' || return 1
import sys
from pathlib import Path

from ml_provide.ready import make_ready

make_ready(Path(sys.argv[1]), "torchvision", "resnet18", "IMAGENET1K_V1", sys.argv[2])
PY
  echo "既製のモデルの推論パッケージを作りました ($((SECONDS - started)) 秒)"
  response="$(API_TIMEOUT=180 api POST /infer/bundles \
    "{\"name\": \"$READY_BUNDLE\", \"path\": \"$WORK/ready\", \"problem\": \"$1\"}")" || return 1
  if [ "$(printf '%s' "$response" | json_get 'd.get("accepts_photo") is True and d.get("problem_note") is None')" != "True" ]; then
    echo "既製のモデルの推論パッケージを問題に結び付けられませんでした: $response" >&2
    return 1
  fi
}

# 赤の判定 (比べる相手を明らかに下回った) の結果を作る. 先に create_photo_bundle でデータセットとモデルの定義を作っておく
# ML-Found の Trainer で, 学習用のラベルをわざと入れ替えた実際の小さな学習をする. 実験の中に run.json と重み (final_model.pt) が残る
# 学習の後に, 正しいラベルのテスト用の画像 (20 枚) で, 正解の数と「いつも一番多い答え」の正解の数を数える
# 数は evaluations/trivial_test.json に書く (ML-Dashboard の判定が読む. ML-Dashboard の docs/DESIGN.md の「結果の良し悪しの判定」)
# 入れ替えたラベルで学んだモデルは, ほぼ全てを間違えるので, 判定は赤 (bad) になる. 乱数は全て固定する
# 実験の重みから推論パッケージを作り, 画像 1 枚を推論して結果を作る. ML-Provide は重みの場所から実験をたどって判定を添える
# 使い方: create_bad_result 問題の ID
create_bad_result() {
  local bad="$WORK/bad" run response bundle_id level
  mkdir -p "$bad/configs/default" "$bad/configs/experiment"
  cat >"$bad/configs/default/train.yaml" <<'YAML'
experiment:
  name: swapped
  seed: 0
  device: cpu
optimizer:
  name: Adam
  params:
    lr: 0.05
trainer:
  epochs: 20
  monitor: valid/loss
  mode: min
YAML
  echo '{}' >"$bad/configs/experiment/train.yaml"
  # 実験の場所は, 標準出力 (ML-Found の表示が混ざる) でなくファイルで受け取る
  # ML_FOUND_JOB_ID は, ML-Found が実験の source.yaml の job に書く (ML-Studio の docs/DESIGN.md の R24)
  (cd "$bad" && ML_FOUND_JOB_ID="$BAD_JOB" "$STUDIO_DIR/backend/.venv/bin/python" - "$WORK/photo/spec.yaml" "$bad/run-dir" \
    >"$LOG_DIR/bad-train.log" 2>&1 <<'PY'
import sys

import numpy as np
import torch
from torch import nn
from torch.utils.data import DataLoader, TensorDataset
import yaml
from ml_found import Trainer, load_project_config, save_evaluation, start_experiment
from ml_modelcontrol import build_model


def images(count: int, seed: int) -> tuple[torch.Tensor, torch.Tensor]:
    # 明るい画像 (ラベル 1) と暗い画像 (ラベル 0) を同じ数ずつ作る. 画素は 0 から 1
    rng = np.random.default_rng(seed)
    labels = np.arange(count) % 2
    base = np.where(labels == 1, 200, 50)[:, None, None, None]
    pixels = np.clip(base + rng.normal(0, 10, (count, 3, 8, 8)), 0, 255) / 255
    return torch.tensor(pixels, dtype=torch.float32), torch.tensor(labels)


def step(model: nn.Module, batch: tuple, phase: str) -> dict:
    # 1 つの出力のモデルは, 出力 (logits) のテンソルを返す
    x, y = batch
    return {"loss": nn.functional.cross_entropy(model(x), y)}


cfg, diff = load_project_config(".", argv=[])
experiment = start_experiment(cfg, diff, ".")
spec = yaml.safe_load(open(sys.argv[1], encoding="utf-8"))
model = build_model(spec, seed=0)
x_train, y_train = images(40, 1)
x_valid, y_valid = images(10, 2)
# わざと悪いデータ: 学習用と検証用のラベルを入れ替える
swapped = lambda y: 1 - y
torch.manual_seed(0)
train = DataLoader(TensorDataset(x_train, swapped(y_train)), batch_size=8, shuffle=True)
valid = DataLoader(TensorDataset(x_valid, swapped(y_valid)), batch_size=8)
Trainer(model, experiment, step).fit(train, valid)

# テスト用は正しいラベルで数える. 一番多い答えは学習用 (入れ替えたラベル) で一番多いクラス
x_test, y_test = images(20, 3)
model.eval()
with torch.no_grad():
    predicted = model(x_test).argmax(dim=1)
majority = int(torch.bincount(swapped(y_train)).argmax())
save_evaluation(
    experiment, "trivial_test", {
        "rows": len(y_test), "correct": int((predicted == y_test).sum()),
        "trivial_correct": int((y_test == majority).sum()), "trivial_answer": majority
    }, split="test", baseline="いつも一番多いクラス",
    description="テスト用の画像で, いつも一番多いクラスを返す場合と比べる数 (studio-e2e の赤の判定)"
)
open(sys.argv[2], "w", encoding="utf-8").write(str(experiment.run_dir))
PY
  ) || { echo "ラベルを入れ替えた学習が失敗しました" >&2; cat "$LOG_DIR/bad-train.log" >&2; return 1; }
  run="$(cat "$bad/run-dir")"
  if [ ! -f "$run/final_model.pt" ] || [ ! -f "$run/evaluations/trivial_test.json" ]; then
    echo "ラベルを入れ替えた学習の重みか判定の数がありません: $run" >&2
    return 1
  fi
  response="$(API_TIMEOUT=180 api POST /infer/bundles/create \
    "{\"name\": \"$BAD_BUNDLE\", \"spec\": \"$WORK/photo/spec.yaml\", \"dataset\": \"$WORK/photo/dataset\", \"weights\": \"$run/final_model.pt\", \"problem\": \"$1\"}")" || return 1
  bundle_id="$(printf '%s' "$response" | json_get 'd["id"]')"
  if [ -z "$bundle_id" ]; then echo "赤の判定のパッケージを作れませんでした: $response" >&2; return 1; fi
  response="$(API_TIMEOUT=180 api POST "/infer/bundles/$bundle_id/predict" \
    "{\"source\": \"$WORK/photo/raw/light/0.png\"}")" || return 1
  level="$(printf '%s' "$response" | json_get '(d.get("experiment_verdict") or {}).get("level")')"
  if [ "$level" != "bad" ]; then
    echo "赤の判定の結果になりませんでした (判定: $level): $response" >&2
    return 1
  fi
}

# 判定が灰 (「判定できない」. verdict は unknown) の結果を作る. 写真のパッケージと同じ定義と重みで, 出力の形をベクトル (vector) にした推論パッケージを作る
# ベクトルは列の出力でないので, 正解の列と比べられず, 判定はいつも unknown になる (ML-Provide の briefs.py の output_brief)
# 写真を受け付けるのは画像の分類だけなので, このパッケージは写真のタブに表示されない
# 使い方: create_vector_result 問題の ID
create_vector_result() {
  local response bundle_id verdict
  response="$(API_TIMEOUT=180 api POST /infer/bundles/create \
    "{\"name\": \"$VECTOR_BUNDLE\", \"spec\": \"$WORK/photo/spec.yaml\", \"dataset\": \"$WORK/photo/dataset\", \"weights\": \"$WORK/photo/weights.pt\", \"form\": \"vector\", \"problem\": \"$1\"}")" || return 1
  bundle_id="$(printf '%s' "$response" | json_get 'd["id"]')"
  if [ -z "$bundle_id" ]; then echo "判定が灰になるパッケージを作れませんでした: $response" >&2; return 1; fi
  response="$(API_TIMEOUT=180 api POST "/infer/bundles/$bundle_id/predict" \
    "{\"source\": \"$WORK/photo/raw/dark/0.png\"}")" || return 1
  verdict="$(printf '%s' "$response" | json_get '(d.get("brief") or {}).get("verdict")')"
  if [ "$verdict" != "unknown" ]; then
    echo "判定が灰の結果になりませんでした (判定: $verdict): $response" >&2
    return 1
  fi
}

# 学習を開始する. 使い方: start_job プロジェクトの ID リクエストの JSON
start_job() { api POST "/train/projects/$1/jobs" "$2"; }
# 一時的な API の失敗では止めず, 理由 (api が出力する) を残して次の確認に進む
job_state() { api GET "/train/jobs/$1" | json_get 'd["state"]' || true; }

# 動き続ける学習 (エポックが 10 万. テストが終わるまで動き続ける) を開始し, エポックが進み始めるのを待つ
# テストの最後に画面から止め, 止まらなければスクリプトの終了時に止める (ジョブの ID を LONG_IDS に追加する)
start_long_job() {
  local long id epoch=0
  long="$(start_job "$1" '{"script": "train.py", "config_text": "trainer:\n  epochs: 100000\n"}')"
  id="$(printf '%s' "$long" | json_get 'd["id"]')"
  if [ -z "$id" ]; then echo "動き続ける学習を開始できませんでした: $long" >&2; return 1; fi
  LONG_IDS="$LONG_IDS $id"
  # 進みが表示されてから画面を開く
  for _ in $(seq 1 60); do
    epoch="$(api GET "/train/jobs/$id" | json_get '(d.get("progress") or {}).get("epoch", 0)' || true)"
    epoch="${epoch:-0}"
    if [ "$epoch" != 0 ]; then break; fi
    sleep 1
  done
  if [ "$epoch" = 0 ]; then echo "動き続ける学習が 60 秒たってもエポックが進みませんでした" >&2; mask_log >&2; return 1; fi
}

# 学習の警告が付く 2 本の学習を開始し, 警告が付くまでエポックが進むのを待つ. 使い方: start_warning_jobs 問題の ID
# loss が下がらない警告は, 最良のエポック (1) の後に検証が 10 回必要なので, 12 エポックまで待つ
start_warning_jobs() {
  local project_id script job id epoch
  project_id="$(link_project "$1" warning)" || return 1
  for script in train_nan.py train_stalled.py; do
    cp "$ROOT/scripts/studio-e2e-warning-train.py" "$WORK/project-warning/$script"
  done
  for script in train_nan.py train_stalled.py; do
    job="$(start_job "$project_id" "{\"script\": \"$script\"}")"
    id="$(printf '%s' "$job" | json_get 'd["id"]')"
    if [ -z "$id" ]; then echo "$script を開始できませんでした: $job" >&2; return 1; fi
    LONG_IDS="$LONG_IDS $id"
    epoch=0
    for _ in $(seq 1 90); do
      # 進みがまだ無いときの値 (null) は 0 として扱う. 数でない値で比べないため
      epoch="$(api GET "/train/jobs/$id" | json_get '(d.get("progress") or {}).get("epoch") or 0' || true)"
      case "$epoch" in ''|*[!0-9]*) epoch=0 ;; esac
      if [ "$epoch" -ge 12 ]; then break; fi
      sleep 1
    done
    if [ "$epoch" -lt 12 ]; then echo "$script のエポックが 90 秒で 12 まで進みませんでした" >&2; return 1; fi
  done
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
# 3 つ目の追加の問題に, 赤の判定の結果を結び付ける (赤の判定を結果のタブで確認するため)
create_bad_result "${EXTRA_IDS[2]}" || exit 1
# 同じ問題に, 判定が灰 (「判定できない」) の結果も作る (結果のタブのカードで判定の言葉を確認するため). 赤の結果より後に作るので, 一覧の先頭になる
create_vector_result "${EXTRA_IDS[2]}" || exit 1
# 4 つ目の追加の問題 (既製のモデルの問題) に, 既製のモデルの推論パッケージを結び付ける (写真のタブの既製のモデルの推論で使う)
create_ready_bundle "${EXTRA_IDS[3]}" || exit 1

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

# 1 つ目の追加の問題に学習のプロジェクトを結び付け, 学習の警告が付く 2 本の学習を開始する
# train_nan.py は loss が NaN になり, train_stalled.py は loss が下がらない (中身は scripts/studio-e2e-warning-train.py)
# どちらも止めるまで動き続けるので, ジョブの ID を LONG_IDS に追加して, 終了時に止める
start_warning_jobs "${EXTRA_IDS[0]}" || exit 1

# 5 つの段階の状態を, ML-Studio の画面が使う段階ごとの API から取得する (問題のタブの状態と確認する)
# 2 つの問題の分を取る (問題のタブには 2 つの問題の段階が並び, どちらの行かをテストが決めないため)
# 使い方: stage_states 問題の ID (状態をカンマで区切って出力する)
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

# テストを実行する. その間, ML-Studio の停止, 起動, 一時停止, 再開は, テストがサーバーに要求する
PREFIX="-Pandroid.testInstrumentationRunnerArguments"
./gradlew connectedDebugAndroidTest \
  "$PREFIX.class=io.github.victor_von_pooh.mlmobile.e2e.StudioE2ETest" \
  "$PREFIX.studioCode=$CODE" \
  "$PREFIX.studioPort=$PORT" \
  "$PREFIX.studioControlPort=$CONTROL_PORT" \
  "$PREFIX.studioOtherProblem=$OTHER_PROBLEM" \
  "$PREFIX.studioPhotoBundle=$PHOTO_BUNDLE" \
  "$PREFIX.studioBadBundle=$BAD_BUNDLE" \
  "$PREFIX.studioVectorBundle=$VECTOR_BUNDLE" \
  "$PREFIX.studioReadyBundle=$READY_BUNDLE" \
  "$PREFIX.studioStages=$STAGES" \
  "$PREFIX.studioOtherStages=$OTHER_STAGES" \
  "$PREFIX.studioExtraStages=$EXTRA_STAGES" </dev/null

# 成功したことの確認 (接続コードの引数が渡らないとテストは何もせずスキップする. プロセスがクラッシュすると, 失敗のレポートだけが残ることもある)
# StudioE2ETest が 1 件動き, 失敗もスキップも無いことを, レポートで確認する
REPORT="$(find "$ROOT/app/build/outputs/androidTest-results/connected" -name 'TEST-*.xml' | head -1)"
if [ -z "$REPORT" ]; then echo "テストの報告がありません"; exit 1; fi
grep -o '<testsuite [^>]*' "$REPORT"
if ! grep -q '<testsuite name="io.github.victor_von_pooh.mlmobile.e2e.StudioE2ETest" tests="1" failures="0" errors="0" skipped="0"' "$REPORT" \
  || grep -q '<failure' "$REPORT"; then
  echo "StudioE2ETest の 1 件が成功していません (スキップされたか, 失敗したか, 数が違います)"
  exit 1
fi
