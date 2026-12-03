#!/usr/bin/env python3
"""
ML-Studio を疑似端末 (pty) 上で起動し, テストの要求を HTTP で受けるヘルパー (studio-e2e.sh と studio-e2e-multi.sh が使う).

ML-Studio は, 端末の Enter で接続コードを再発行する. 端末が無いと Enter を読み取らないので, 疑似端末上で起動する.
同じ ML-Studio に何度も再接続するテストでは, 使い捨ての接続コードが何度も必要になる.
そこで 127.0.0.1 の制御用のポートに HTTP のエンドポイントを開き, 要求のたびに Enter を送って新しい接続コードを返す.
接続が切れたときの確認では, ML-Studio の停止, 起動, 一時停止, 再開も同じエンドポイントで受ける.
ML-Studio のプロセスを管理するのは, このヘルパーだけにする.

  GET /reissue  Enter を送り, 新しい接続コードだけを返す (前の接続コードは使えなくなる)
  GET /code     今の接続コードだけを返す
  GET /project?id=ID  学習に使うプロジェクトの ID を登録する
  GET /train    登録したプロジェクトで数エポックの学習を開始し, 完了するのを待って, ジョブの ID を返す
  POST /stop    ML-Studio を停止し, ポートが閉じるまで待つ
  POST /start   ML-Studio を起動し直し, 新しい接続コードを返す (スマホのトークンは ML-Studio のメモリにだけあるので, 前のトークンは使えなくなる)
  POST /pause   ML-Studio のプロセスグループを一時停止する (SIGSTOP). トークンを残したまま, 応答しない状態を作る
  POST /resume  一時停止したプロセスグループを再開する (SIGCONT)
  POST /pause-after-photo?count=N  写真 1 枚の推論の応答の記録 (アクセスのログ) が N 件目に達した 0.01 秒後に, 一時停止する (SIGSTOP).
      応答は返した後なので, スマホは結果を受け取り, 次の写真の要求は ML-Studio が止まったまま応答しない. 一括の送信の途中を捉えるために使う
  POST /stop?force=1  ML-Studio を SIGKILL で停止する (応答の途中の要求を, 終わらせずに切る. 一時停止したままでも停止できる)
  POST /predict?bundle=名前  本文の写真 (JPEG か PNG) を, 名前が一致するパッケージで ML-Studio の API (推論の段階) を使って推論し, 結果の JSON を返す

/train は ML-Studio の画面と同じ API を, 環境変数 ML_STUDIO_TOKEN のトークンで呼ぶ (--studio-port が ML-Studio のポート).
学習の完了を, テストが任意のタイミングで実際に起こすために使う.
学習のプロセスは ML-Dashboard が別のセッションで起動するので, プロセスグループへのシグナルでは止まらない.

使い方: studio-e2e-server.py --log ログ --control-port ポート --studio-port ポート --cwd ディレクトリ -- 起動のコマンド ...
起動のコマンドは, このヘルパーが起動した時点で 1 回実行する (接続コードを待たずに進む. 準備ができたかは /code とポートで確認する).
ログは追記する. ログでは接続コードをマスクする.
意図せず ML-Studio が終わったときは, このヘルパーも同じ終了コードで終わる (/stop で止めたときは続ける).
SIGTERM を受けると, 起動したプロセスグループ全体に SIGTERM を送り, 数秒で終わらなければ SIGKILL を送る.
ML-Studio を起動したプロセス (子プロセス) は, 終わっても停止の操作が終わるまで回収しない.
回収すると, その pid が別のプロセスに再利用されることがある. そのプロセスに誤ってシグナルを送らないため.
"""
import argparse
import json
import os
import pty
import re
import select
import signal
import subprocess
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

CODE = re.compile(rb"code=([A-Za-z0-9_-]+)")
# uvicorn のアクセスのログの 1 行 (色の制御文字を含む). スマホ用の API の写真 1 枚の推論が, 201 で応答された記録
# uvicorn は, 応答の開始を送るときにアクセスのログを書く (本文は直後に送る). 本文を送る前に止めないよう, ログを読んでから少し待って止める.
# スマホが結果を受け取って次の写真を送るまでには, これより長くかかる
PAUSE_DELAY_SECONDS = 0.01
PHOTO_DONE = re.compile(rb"POST /api/mobile/v1/bundles/[A-Za-z0-9_-]+/photo HTTP/1\.1[^\n]{0,20}201")
WAIT_SECONDS = 15
KILL_AFTER_SECONDS = 5
# 停止は 30 秒で終わらなければ SIGKILL を送る. 起動は接続コードが表示されてポートが応答するまで最大 3 分待つ
STOP_WAIT_SECONDS = 30
START_WAIT_SECONDS = 180
TRAIN_WAIT_SECONDS = 150
QUICK_CONFIG = "configs/experiment/examples/quick.yaml"


class State:
    """接続コードの今の値. 新しい接続コードが発行されるたびに, 待っているエンドポイントへ通知する."""

    def __init__(self):
        self.condition = threading.Condition()
        self.code = None
        self.project = None
        # 写真の応答の記録があと何件で一時停止するか (None なら待っていない) と, 一時停止する関数
        self.pause_after_photos = None
        self.pause = None

    def photo_done(self):
        """写真の応答の記録が 1 件増えた. 待っていた件数に達したら, 別のスレッドで一時停止する (読み取りを止めないため)."""
        with self.condition:
            if self.pause_after_photos is None:
                return
            self.pause_after_photos -= 1
            if self.pause_after_photos > 0:
                return
            self.pause_after_photos = None
            pause = self.pause
        if pause:
            threading.Timer(PAUSE_DELAY_SECONDS, pause).start()


def call_studio(port, method, path, body=None):
    """ML-Studio の画面と同じ API を, 画面のトークンで呼び, JSON を返す."""
    data = json.dumps(body).encode("utf-8") if body is not None else None
    request = urllib.request.Request(
        f"http://127.0.0.1:{port}/api{path}",
        data=data,
        method=method,
        headers={"x-studio-token": os.environ["ML_STUDIO_TOKEN"], "content-type": "application/json"},
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.load(response)


def train_once(port, project):
    """
    数エポックで終わる学習を開始し, 完了するのを待って, ジョブの ID を返す.
    失敗か中断になったときは, すぐに例外にする. 時間内に完了しなかったときは, 停止の API でジョブを止めてから例外にする
    (ジョブは ML-Dashboard が別のセッションで起動するので, プロセスグループへのシグナルでは止まらない).
    """
    job = call_studio(port, "POST", f"/train/projects/{project}/jobs", {"script": "train.py", "config_path": QUICK_CONFIG})
    deadline = time.monotonic() + TRAIN_WAIT_SECONDS
    while time.monotonic() < deadline:
        state = call_studio(port, "GET", f"/train/jobs/{job['id']}")["state"]
        if state == "completed":
            return job["id"]
        if state in ("failed", "stopped"):
            raise RuntimeError(f"学習 {job['id']} が完了せず, 状態が {state} になりました")
        time.sleep(1)
    try:
        call_studio(port, "POST", f"/train/jobs/{job['id']}/stop")
    except OSError:
        pass
    raise TimeoutError(f"学習 {job['id']} が {TRAIN_WAIT_SECONDS} 秒で完了しませんでした")


def predict_photo(port, bundle_name, data):
    """
    写真 [data] を, 名前が [bundle_name] のパッケージで推論し, 推論の段階の結果 (top_classes と sentences) を返す.
    スマホ用の API を経由しない, ML-Studio の画面と同じ API の結果. アプリの結果と比べるために使う.
    """
    bundles = [item for item in call_studio(port, "GET", "/infer/bundles") if item.get("name") == bundle_name]
    if not bundles:
        raise KeyError(f"推論パッケージ {bundle_name} が見つかりません")
    suffix = ".png" if data.startswith(b"\x89PNG") else ".jpg"
    with tempfile.TemporaryDirectory() as directory:
        path = os.path.join(directory, "photo" + suffix)
        with open(path, "wb") as file:
            file.write(data)
        result = call_studio(port, "POST", f"/infer/bundles/{bundles[0]['id']}/predict", {"source": path})
    if not result.get("top_classes"):
        # 推論されなかった理由 (status と reason) を先に示す. 全体の JSON は長いので切り詰める
        raise ValueError(
            f"結果に top_classes がありません (status: {result.get('status')}, reason: {result.get('reason')}): "
            f"{json.dumps(result, ensure_ascii=False)[:500]}"
        )
    return {"top_classes": result["top_classes"], "sentences": result.get("sentences", [])}


def read_output(fd, log_path, state):
    """
    疑似端末の出力をログへ追記し, 接続コードを読み取る. 端末が閉じたら終わる.

    接続コードは, 行の終わりまで読んでからマスクして書く (コードが 4096 バイトの塊の境目で割れても漏れないため).
    """
    pending = b""
    with open(log_path, "ab") as log:
        while True:
            try:
                chunk = os.read(fd, 4096)
            except OSError:
                break
            if not chunk:
                break
            pending += chunk
            end = max(pending.rfind(b"\n"), pending.rfind(b"\r")) + 1
            complete, pending = pending[:end], pending[end:]
            log.write(CODE.sub(b"code=***", complete))
            log.flush()
            for line in re.split(rb"[\r\n]", complete):
                if PHOTO_DONE.search(line):
                    state.photo_done()
                found = CODE.search(line)
                if found:
                    with state.condition:
                        state.code = found.group(1).decode("ascii")
                        state.condition.notify_all()
        log.write(CODE.sub(b"code=***", pending))


def studio_responds(port):
    """ML-Studio のポートが HTTP に応答するか (トークン無しなので 401 でもよい)."""
    try:
        urllib.request.urlopen(f"http://127.0.0.1:{port}/api/mobile/v1/info", timeout=2).close()
    except urllib.error.HTTPError:
        return True
    except OSError:
        return False
    return True


def wait_for_exit(pid):
    """
    子のプロセス [pid] が終わるのを, 回収 (waitpid) せずに待つ.
    回収するまでは, 終わったプロセスがゾンビとして残り, その pid とプロセスグループ ID は別のプロセスに再利用されない.
    os.waitid は, macOS では Python 3.13 から使える. 使えないときは kqueue の NOTE_EXIT で待つ (macOS と BSD).
    """
    if hasattr(os, "waitid"):
        while True:
            try:
                os.waitid(os.P_PID, pid, os.WEXITED | os.WNOWAIT)
                return
            except InterruptedError:
                continue
            except ChildProcessError:
                return
    queue = select.kqueue()
    try:
        event = select.kevent(
            pid, filter=select.KQ_FILTER_PROC, flags=select.KQ_EV_ADD | select.KQ_EV_ONESHOT, fflags=select.KQ_NOTE_EXIT
        )
        try:
            queue.control([event], 0)
        except ProcessLookupError:
            # 登録できないのは, プロセスが既にゾンビになっているときか, 終了の途中のとき. どちらも終わったと見なす.
            # 終了の途中だと, すぐには回収できないことがある. [Studio.release] は, 回収できるまで短い間隔で試す
            return
        while not queue.control(None, 1, None):
            pass
    finally:
        queue.close()


def group_alive(pid):
    """
    プロセスグループ [pid] に, 終わっていないプロセスが残っているかを返す. 子プロセスが終わった後も, その下のプロセスが残ることがある.
    子プロセスは回収するまでゾンビとして残る. そのため, ゾンビ以外のプロセスがグループにあるかを ps で調べる.
    ゾンビだけのグループに killpg(pid, 0) を送ると, macOS では EPERM になり, Linux では成功することがある. そのため killpg は使わない.
    ps を実行できなかったときは, 「残っていない」と誤って判定しないよう RuntimeError にする.
    """
    if pid is None:
        return False
    try:
        result = subprocess.run(["ps", "-A", "-o", "pgid=,stat="], capture_output=True, text=True, check=False)
    except OSError as error:
        raise RuntimeError(f"プロセスが残っているかを確認できませんでした (ps を実行できません: {error})") from error
    if result.returncode != 0:
        raise RuntimeError(f"プロセスが残っているかを確認できませんでした (ps の終了コード: {result.returncode})")
    for line in result.stdout.splitlines():
        fields = line.split()
        if len(fields) >= 2 and fields[0] == str(pid) and not fields[1].startswith("Z"):
            return True
    return False


class Studio:
    """
    疑似端末上で動く ML-Studio. 停止と起動を繰り返せる.

    ロックは 2 つある. 取得する順番は lock, process_lock とする.
    process_lock と state.condition は同時に保持しない. lock の下で state.condition を取得することはある.
      lock          停止, 起動, 一時停止, 再開の操作を 1 つずつ実行させる. 起動の操作は最大 3 分保持する
      process_lock  pid, fd, exited, stopping の組と, ヘルパー全体の終了 (shutting_down) を守る. 保持するのは短い時間だけ
    ヘルパー全体の終了処理では, lock の取得がタイムアウトすることがある. そのため pid は process_lock の下でローカル変数に 1 度だけ読み込み, その値を使う.

    ML-Studio を起動したプロセス (子プロセス) は, 終わっても [release] まで回収しない. 回収するまでは pid とプロセスグループ ID が再利用されないので,
    シグナルは, 別のプロセスに再利用された pid には届かない. 回収とシグナルの送信は, どちらも process_lock の下で行う.
    """

    def __init__(self, args, state):
        self.args = args
        self.state = state
        self.lock = threading.Lock()
        self.process_lock = threading.Lock()
        self.pid = None
        self.fd = None
        self.reader = None
        # プロセスごとの Event (停止の直後に起動し直しても, 前のプロセスの判定が混ざらないようにする)
        self.exited = threading.Event()
        self.stopping = threading.Event()
        # ヘルパー全体の終了. セットされた後は, 新しいプロセスを起動しない
        self.shutting_down = threading.Event()
        # 意図せず終わったことの通知と, 回収したときの終了コード
        self.failed = threading.Event()
        self.exit_code = None

    def current(self):
        """今のプロセスの pid, exited, stopping を, 食い違わない組で返す."""
        with self.process_lock:
            return self.pid, self.exited, self.stopping

    def running(self):
        pid, exited, _ = self.current()
        return pid is not None and not exited.is_set()

    def spawn(self):
        """ML-Studio を起動する (接続コードは待たない). 接続コードは, 起動のたびに読み込み直す."""
        with open(self.args.log, "ab") as log:
            log.write("--- ML-Studio を起動します ---\n".encode("utf-8"))
        with self.state.condition:
            self.state.code = None
            self.state.pause_after_photos = None
        # ヘルパー全体の終了処理は, process_lock の下で shutting_down をセットしてから pid を読む.
        # この関数は確認と fork を同じロックの下で行うので, 終了処理が pid を読んだ後に, 新しいプロセスを起動することはない
        with self.process_lock:
            if self.shutting_down.is_set():
                raise RuntimeError("ヘルパーが終了処理中のため, ML-Studio を起動しません")
            stopping = threading.Event()
            exited = threading.Event()
            pid, fd = pty.fork()
            if pid == 0:
                # 子のプロセスで失敗したときは, 親の処理を続けないよう必ず終わる
                try:
                    os.chdir(self.args.cwd)
                    os.execvp(self.args.command[0], self.args.command)
                finally:
                    os._exit(127)
            self.pid, self.fd, self.exited, self.stopping = pid, fd, exited, stopping
            self.exit_code = None
            self.reader = threading.Thread(target=read_output, args=(fd, self.args.log, self.state), daemon=True)
        self.reader.start()
        threading.Thread(target=self.watch, args=(pid, exited, stopping), daemon=True).start()

    def watch(self, pid, exited, stopping):
        """子のプロセスの終了を, 回収せずに待つ. 停止の操作でなく終わったときは, ヘルパーも終了するよう通知する."""
        wait_for_exit(pid)
        exited.set()
        if not stopping.is_set():
            self.failed.set()

    def kill_group(self, pid, signal_number):
        """
        プロセスグループ [pid] の全体にシグナルを送る. 子は疑似端末のセッションの先頭なので, プロセスグループ ID が PID と同じ.
        pid は, 回収すると別のプロセスに再利用されることがある. そのプロセスに誤ってシグナルを送らないよう,
        [pid] が, まだ回収していない今のプロセスの pid のときだけ, process_lock の下で送る.
        ゾンビだけのグループに送ると macOS では EPERM になるので, そのエラーは無視する.
        """
        with self.process_lock:
            if pid is None or pid != self.pid:
                return
            try:
                os.killpg(pid, signal_number)
            except (ProcessLookupError, PermissionError):
                pass

    def terminate(self, wait_seconds, force=False):
        """
        プロセスグループ全体に SIGTERM を送り, 残っていれば SIGKILL を送って, グループのプロセスが全て終わるまで待つ.
        一時停止したままだと SIGTERM を処理できないので, 先に再開する. グループのプロセスが全て終わったかを返す.
        [force] のときは再開も SIGTERM もせず, すぐ SIGKILL を送る (応答の途中の要求を, 終わらせずに切るため).
        子プロセス (uv run) が先に終わっても, その下の ML-Studio が残ることがあるので, グループ全体を待つ.
        回収 ([release]) は呼び出し側が, ポートが閉じたことを確認してから行う.
        プロセスが残っているかを確認できないときは, SIGKILL を送ってから RuntimeError にする.
        このとき stopping はセットしたままにする. SIGTERM と SIGKILL を送った後なので, この後に子プロセスが終わっても,
        意図しない終了ではないため.
        """
        pid, exited, stopping = self.current()
        if pid is None:
            return True
        stopping.set()
        if not force:
            self.kill_group(pid, signal.SIGCONT)
            self.kill_group(pid, signal.SIGTERM)
        else:
            self.kill_group(pid, signal.SIGKILL)
        try:
            deadline = time.monotonic() + wait_seconds
            while group_alive(pid) and time.monotonic() < deadline:
                time.sleep(0.2)
            # 子プロセスが終わった後も, 残りのプロセスに SIGKILL を送る (子プロセスは回収していないので, pid は再利用されていない)
            self.kill_group(pid, signal.SIGKILL)
            deadline = time.monotonic() + KILL_AFTER_SECONDS
            while (not exited.is_set() or group_alive(pid)) and time.monotonic() < deadline:
                time.sleep(0.2)
            return exited.is_set() and not group_alive(pid)
        except RuntimeError:
            self.kill_group(pid, signal.SIGKILL)
            raise

    def release(self):
        """
        子プロセスを回収し, 端末を閉じて, pid を解放する. 次に起動したときに, 前の接続コードが残らないようにする.
        終了を検知していなければ, 回収しない (WNOHANG).
        kqueue では, 終了の途中で検知して, まだ回収できないことがある. そのときは process_lock を保持し続けず,
        回収できるまで短い間隔で試す (最大 KILL_AFTER_SECONDS 秒). 回収するまでは pid を解放しないので, pid は再利用されない.
        上限に達したときは, 回収せずに pid を解放し, ログに 1 行書く. 子プロセスはヘルパーが終わるまでゾンビとして残る.
        """
        with self.process_lock:
            if self.pid is None:
                return
            pid, exited, reader = self.pid, self.exited, self.reader
        # 端末の出力を読み終えてから閉じる
        reader.join(KILL_AFTER_SECONDS)
        deadline = time.monotonic() + KILL_AFTER_SECONDS
        while True:
            with self.process_lock:
                if self.pid != pid:
                    return
                try:
                    reaped, status = os.waitpid(pid, os.WNOHANG)
                except ChildProcessError:
                    reaped, status = pid, None
                gave_up = reaped != pid and exited.is_set() and time.monotonic() >= deadline
                if reaped == pid or not exited.is_set() or gave_up:
                    if reaped == pid and status is not None:
                        self.exit_code = os.waitstatus_to_exitcode(status)
                    try:
                        os.close(self.fd)
                    except OSError:
                        pass
                    self.pid = self.fd = None
                    break
            time.sleep(0.01)
        if gave_up:
            with open(self.args.log, "ab") as log:
                log.write(f"--- 子プロセス (pid {pid}) を {KILL_AFTER_SECONDS} 秒で回収できませんでした ---\n".encode("utf-8"))
        with self.state.condition:
            self.state.code = None

    def write_enter(self):
        """
        端末に Enter を送る. 起動していないときと, 書き込みがタイムアウトしたときは False を返す.
        ML-Studio を一時停止している間は, 端末への書き込みがブロックされることがある. ロックを保持したまま書き込むと, ほかの操作が待たされる.
        そこで fd を process_lock の下で複製し, ロックを解放してから複製に書き込む. 複製は元の fd が閉じられても同じ端末を指すので,
        閉じた fd の番号が再利用されても, 別のファイルには書き込まない.
        fd の番号が 1024 以上でも使えるよう, select.select でなく select.poll で書き込めるのを待つ.
        """
        with self.process_lock:
            if self.fd is None or self.exited.is_set():
                return False
            try:
                fd = os.dup(self.fd)
            except OSError:
                return False
        try:
            poller = select.poll()
            poller.register(fd, select.POLLOUT)
            events = poller.poll(WAIT_SECONDS * 1000)
            if not any(mask & select.POLLOUT for _, mask in events):
                return False
            os.write(fd, b"\n")
            return True
        except OSError:
            return False
        finally:
            os.close(fd)

    def start(self):
        """起動し直し, 接続コードが表示されてポートが応答するまで待つ. 接続コードを返す."""
        with self.lock:
            if self.running():
                raise RuntimeError("ML-Studio は既に起動しています")
            # 意図せず終わった後は, ヘルパーが終了処理を始める. その直前の起動と競合しないよう, 起動しない
            if self.failed.is_set():
                raise RuntimeError("ML-Studio が意図せず終了したので, ヘルパーは終了します. 起動しません")
            # 前の停止でプロセスが残ったときは, 回収せずに pid を残している. その間は 2 つ目の ML-Studio を起動しない
            pid, _, _ = self.current()
            if group_alive(pid):
                raise RuntimeError("前の ML-Studio のプロセスが残っているので, 起動しません. 先に停止してください")
            self.release()
            self.spawn()
            _, exited, _ = self.current()
            deadline = time.monotonic() + START_WAIT_SECONDS
            with self.state.condition:
                self.state.condition.wait_for(
                    lambda: self.state.code is not None or exited.is_set(), deadline - time.monotonic()
                )
                code = self.state.code
            while not exited.is_set() and time.monotonic() < deadline:
                if code and studio_responds(self.args.studio_port):
                    return code
                time.sleep(1)
                with self.state.condition:
                    code = self.state.code
            if exited.is_set():
                raise RuntimeError("ML-Studio が起動できませんでした. ログを確認してください")
            raise RuntimeError(f"ML-Studio の接続コードが {START_WAIT_SECONDS} 秒で表示されませんでした")

    def stop(self, force=False):
        """
        停止し, プロセスが全て終わってポートが閉じるまで待つ.
        プロセスが残ったときは, 回収せずに pid を残す. 次の /stop でもう一度停止でき, その間の /start はエラーを返す.
        """
        with self.lock:
            if not self.terminate(STOP_WAIT_SECONDS, force):
                raise RuntimeError("ML-Studio を停止できませんでした (プロセスが残っています)")
            try:
                for _ in range(10):
                    if not studio_responds(self.args.studio_port):
                        return
                    time.sleep(1)
                raise RuntimeError("ML-Studio のポートが閉じませんでした")
            finally:
                self.release()

    def signal(self, signal_number):
        with self.lock:
            pid, exited, _ = self.current()
            if pid is None or exited.is_set():
                raise RuntimeError("ML-Studio が起動していません")
            self.kill_group(pid, signal_number)

    def shutdown(self):
        """
        ヘルパー全体を終了する. 以降は新しいプロセスを起動しない. 意図せず終わったときは, 子プロセスを回収して終了コードを残す.
        起動の操作は lock を最大 3 分保持するので, lock を取得する前に SIGCONT と SIGTERM を送る.
        停止の操作の途中なら, その操作が終わるまで lock の取得を待つ (待つ時間には上限がある). 残っていればグループ全体を停止する.
        プロセスが残っているかを確認できなかったときは, SIGKILL を送った後, エラーを標準エラー出力に書いて終了を続ける.
        """
        with self.process_lock:
            self.shutting_down.set()
            pid, stopping = self.pid, self.stopping
        stopping.set()
        self.kill_group(pid, signal.SIGCONT)
        self.kill_group(pid, signal.SIGTERM)
        locked = self.lock.acquire(timeout=KILL_AFTER_SECONDS)
        try:
            try:
                self.terminate(KILL_AFTER_SECONDS)
            except RuntimeError as error:
                print(f"ML-Studio の停止を確認できませんでした: {error}", file=sys.stderr)
            if self.failed.is_set():
                self.release()
        finally:
            if locked:
                self.lock.release()


def make_handler(studio, state, studio_port):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def reply(self, status, text):
            body = text.encode("utf-8")
            self.send_response(status)
            self.send_header("content-type", "text/plain; charset=utf-8")
            self.send_header("content-length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def operate(self, action, query):
            try:
                if action == "stop":
                    studio.stop(force=query.get("force") == ["1"])
                    self.reply(200, "")
                elif action == "start":
                    self.reply(200, studio.start())
                elif action == "pause":
                    studio.signal(signal.SIGSTOP)
                    self.reply(200, "")
                else:
                    studio.signal(signal.SIGCONT)
                    self.reply(200, "")
            except RuntimeError as error:
                self.reply(500, str(error))

        def do_POST(self):
            parsed = urllib.parse.urlparse(self.path)
            action = parsed.path.strip("/")
            query = urllib.parse.parse_qs(parsed.query)
            if action in ("stop", "start", "pause", "resume"):
                self.operate(action, query)
            elif action == "pause-after-photo":
                try:
                    count = int(query.get("count", ["1"])[0])
                except ValueError:
                    count = 0
                if count < 1:
                    self.reply(400, "count は 1 以上の整数で指定してください")
                else:
                    with state.condition:
                        state.pause_after_photos = count
                    self.reply(200, "")
            elif urllib.parse.urlparse(self.path).path == "/predict":
                query = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
                data = self.rfile.read(int(self.headers.get("content-length", "0")))
                try:
                    result = predict_photo(studio_port, query.get("bundle", [""])[0], data)
                    self.reply(200, json.dumps(result, ensure_ascii=False))
                except (OSError, ValueError, KeyError, RuntimeError) as error:
                    self.reply(500, f"推論できませんでした: {error}")
            else:
                self.do_GET()

        def do_GET(self):
            if self.path == "/code":
                with state.condition:
                    code = state.code
                self.reply(200 if code else 404, code or "接続コードがまだ発行されていません")
            elif self.path == "/reissue":
                # Enter を書き込む間は state.condition を保持しない (書き込みがブロックされても, ほかの要求を待たせないため).
                # 書き込みの前に読んだ接続コードと比べるので, 書き込みと待ち始めの間に発行された新しい接続コードも見落とさない.
                # 間に停止か起動が入ると接続コードが None になるので, None は新しい接続コードと見なさない
                with state.condition:
                    before = state.code
                if not studio.write_enter():
                    self.reply(409, "Enter を送れませんでした (ML-Studio が起動していないか, 書き込みがタイムアウトしたためです)")
                    return
                with state.condition:
                    done = state.condition.wait_for(lambda: state.code is not None and state.code != before, WAIT_SECONDS)
                    code = state.code
                self.reply(200 if done else 504, code if done else "新しい接続コードが発行されませんでした")
            elif self.path.startswith("/project?"):
                project = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query).get("id", [""])[0]
                state.project = project or None
                self.reply(200 if project else 400, project or "id が指定されていません")
            elif self.path == "/train":
                if not state.project:
                    self.reply(409, "学習のプロジェクトが登録されていません")
                    return
                try:
                    self.reply(200, train_once(studio_port, state.project))
                except (OSError, ValueError, KeyError, RuntimeError) as error:
                    self.reply(500, f"学習を実行できませんでした: {error}")
            else:
                self.reply(404, "不明なパスです")

    return Handler


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--log", required=True)
    parser.add_argument("--control-port", type=int, required=True)
    parser.add_argument("--studio-port", type=int, required=True)
    parser.add_argument("--cwd", required=True)
    parser.add_argument("command", nargs="+")
    args = parser.parse_args()
    # 終わった子のプロセスをゾンビとして残し, pid を再利用させない前提のため, SIGCHLD を既定の動きにする
    # (SIG_IGN が親から引き継がれると, 子は終わった時点で自動的に回収される)
    signal.signal(signal.SIGCHLD, signal.SIG_DFL)

    state = State()
    studio = Studio(args, state)

    def pause_studio():
        try:
            studio.signal(signal.SIGSTOP)
        except RuntimeError:
            pass  # 止まっていれば, 一時停止する相手がいない

    state.pause = pause_studio
    studio.spawn()
    server = ThreadingHTTPServer(("127.0.0.1", args.control_port), make_handler(studio, state, args.studio_port))
    threading.Thread(target=server.serve_forever, daemon=True).start()

    terminated = threading.Event()
    signal.signal(signal.SIGTERM, lambda *_: terminated.set())
    signal.signal(signal.SIGINT, lambda *_: terminated.set())
    while not terminated.is_set():
        if studio.failed.wait(0.5):
            break
    server.shutdown()
    studio.shutdown()
    # 意図せず終わったときは, ML-Studio と同じ終了コードで終わる (回収できなかったときは 1)
    if studio.failed.is_set():
        sys.exit(studio.exit_code if studio.exit_code is not None else 1)
    sys.exit(0)


if __name__ == "__main__":
    main()
