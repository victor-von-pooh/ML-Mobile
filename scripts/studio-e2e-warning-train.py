"""
studio-e2e で学習の警告 (loss が NaN, loss が下がらない) を発生させる学習のスクリプト

studio-e2e.sh が demo のプロジェクトのコピーに train_nan.py と train_stalled.py
の名前で置き, ML-Dashboard のジョブの API で起動する. 動きはファイルの名前で決める.

- train_nan.py: 学習率をわざと大きくして発散させ, 数エポックで loss が NaN になる
- train_stalled.py: 学習率を 0 にして, loss が全く下がらない

ML-Found の Trainer は loss が NaN になるとエラーで止まる. 警告は動いている学習
にだけ付くので, Trainer を使わずに torch の学習のループを回し, ML-Found の
ロガーで Trainer と同じ形のエポックの行 (「エポック N: train/loss=…」) を書く.
run.json と progress.json も ML-Found の docs/FORMAT.md の形で書く (ML-Dashboard
がジョブと実験を pid で結び付け, エポックの進みを読むため). 実験の STOP の
ファイルか SIGTERM で止まる.
"""

from datetime import datetime, timezone
import json
import math
import os
from pathlib import Path
import signal
import socket
import sys
import time

import torch

from ml_found import load_project_config, start_experiment

# 動き続ける学習の予定のエポック数 (テストが終わるまで止まらない)
PLANNED_EPOCHS = 100000

# 1 エポックの間に待つ秒 (CPU をエミュレータに譲るため)
EPOCH_SECONDS = 0.5

# 発散させる学習率と, loss が下がらない学習率
LEARNING_RATES = {"nan": 1.0e20, "stalled": 0.0}


def now_iso() -> str:
    """
    今の時刻をタイムゾーン付きの ISO 8601 で返す関数

    Returns
    ----------
    text: str
        今の時刻
    """
    text = datetime.now(timezone.utc).astimezone().isoformat()

    return text


def write_json(path: Path, data: dict) -> None:
    """
    JSON を一時ファイルに書いてから置き換える関数

    Parameters
    ----------
    path: Path
        書く先
    data: dict
        書く中身

    Returns
    ----------
    None
    """
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps(data), encoding="utf-8")
    os.replace(temp, path)


def number_text(value: float) -> str:
    """
    loss の値を Trainer のエポックの行と同じ書き方にする関数

    Parameters
    ----------
    value: float
        loss

    Returns
    ----------
    text: str
        有効数字 6 桁の文字列 (NaN は nan)
    """
    text = f"{value:.6g}"

    return text


mode = "nan" if Path(sys.argv[0]).stem == "train_nan" else "stalled"
project_dir = Path(__file__).resolve().parent
cfg, diff = load_project_config(str(project_dir))
experiment = start_experiment(cfg, diff, str(project_dir))
run_dir = Path(experiment.run_dir)
logger = experiment.logger

# SIGTERM で止める (ループの区切りで止まった状態を書く)
stopping = False


def on_term(signum: int, frame: object) -> None:
    global stopping
    stopping = True


signal.signal(signal.SIGTERM, on_term)

# 学習の始まりを run.json に書く (ML-Dashboard は pid でジョブと結び付ける).
# loss が下がらない警告は, 最良のエポックを選ぶ学習にだけ付くので,
# select_best を true にして最良のエポックも書く
started = time.monotonic()
status = {
    "format_version": 1, "status": "running", "pid": os.getpid(),
    "hostname": socket.gethostname(), "started_at": now_iso(),
    "updated_at": now_iso(), "finished_at": None, "duration_sec": None,
    "planned_epochs": PLANNED_EPOCHS, "start_epoch": 1,
    "completed_epochs": 0, "monitor": "valid/loss", "mode": "min",
    "select_best": True, "best_epoch": None, "best_value": None,
    "early_stopped_epoch": None, "final_weights": None, "seed": 0,
    "device": "cpu", "optimizers": [{
        "name": None, "optimizer": "SGD", "modules": None,
        "scheduler": None, "scheduler_params": None
    }], "error": None
}
write_json(run_dir / "run.json", status)

# 小さな線形回帰. 学習率だけをわざと悪くする
generator = torch.Generator().manual_seed(0)
x = torch.randn(64, 4, generator=generator)
y = x @ torch.tensor([1.0, -2.0, 0.5, 3.0]) + 0.1
x_valid = torch.randn(32, 4, generator=generator)
y_valid = x_valid @ torch.tensor([1.0, -2.0, 0.5, 3.0]) + 0.1
model = torch.nn.Linear(4, 1)
optimizer = torch.optim.SGD(model.parameters(), lr=LEARNING_RATES[mode])
logger.info(f"学習率: {LEARNING_RATES[mode]} (studio-e2e の {mode} の学習)")

epoch = 0
while not stopping and not (run_dir / "STOP").exists():
    epoch += 1
    optimizer.zero_grad()
    loss = torch.nn.functional.mse_loss(model(x).squeeze(1), y)
    loss.backward()
    optimizer.step()
    with torch.no_grad():
        valid = torch.nn.functional.mse_loss(
            model(x_valid).squeeze(1), y_valid
        )
    logger.info(
        f"エポック {epoch}: train/loss={number_text(float(loss))}, "
        f"valid/loss={number_text(float(valid))}"
    )
    write_json(run_dir / "progress.json", {
        "phase": "train", "epoch": epoch, "total_epochs": PLANNED_EPOCHS,
        "batch": 1, "total_batches": 1, "stage": "batches",
        "elapsed_sec": round(time.monotonic() - started, 3),
        "updated_at": now_iso()
    })
    value = float(valid)
    best = status["best_value"]
    if math.isfinite(value) and (best is None or value < best):
        status.update(best_epoch=epoch, best_value=value)
    status.update(completed_epochs=epoch, updated_at=now_iso())
    write_json(run_dir / "run.json", status)
    time.sleep(EPOCH_SECONDS)

# 止めた状態を書く
status.update(
    status="stopped", finished_at=now_iso(), updated_at=now_iso(),
    duration_sec=round(time.monotonic() - started, 3)
)
write_json(run_dir / "run.json", status)
(run_dir / "progress.json").unlink(missing_ok=True)
logger.info(f"エポック {epoch} の後に学習を止めました")
