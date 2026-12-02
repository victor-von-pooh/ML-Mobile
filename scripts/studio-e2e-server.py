#!/usr/bin/env python3
"""
ML-Studio を疑似端末 (pty) 上で起動し, テストの要求を HTTP で受けるヘルパー (studio-e2e.sh と studio-e2e-multi.sh が使う).

ML-Studio は, 端末の Enter で接続コードを再発行する. 端末が無いと Enter を読み取らないので, 疑似端末上で起動する.
同じ ML-Studio に何度も再接続するテストでは, 使い捨ての接続コードが何度も必要になる.
そこで 127.0.0.1 の制御用のポートに HTTP のエンドポイントを開き, 要求のたびに Enter を送って新しい接続コードを返す.
接続が切れたときの確認では, ML-Studio の停止, 起動, 一時停止, 再開も同じエンドポイントで受ける.
ML-Studio のプロセスを管理するのは, このヘルパーだけにする.

  GET /reissue  Enter を送り, 新しい接続コードだけを返す (前のコードは使えなくなる)
  GET /code     今の接続コードだけを返す
  GET /project?id=ID  学習に使うプロジェクトの ID を登録する
  GET /train    登録したプロジェクトで数エポックの学習を開始し, 完了するのを待って, ジョブの ID を返す
  POST /stop    ML-Studio を停止し, ポートが閉じるまで待つ
  POST /start   ML-Studio を起動し直し, 新しい接続コードを返す (スマホのトークンは ML-Studio のメモリにだけあるので, 前のトークンは使えなくなる)
  POST /pause   ML-Studio のプロセスグループを一時停止する (SIGSTOP). トークンを残したまま, 応答しない状態を作る
  POST /resume  一時停止したプロセスグループを再開する (SIGCONT)
  POST /predict?bundle=名前  本文の写真 (JPEG か PNG) を, 名前が一致するパッケージで ML-Studio の API (推論の段階) を使って推論し, 結果の JSON を返す

/train は ML-Studio の画面と同じ API を, 環境変数 ML_STUDIO_TOKEN のトークンで呼ぶ (--studio-port が ML-Studio のポート).
学習の完了を, テストが任意のタイミングで実際に起こすために使う.
学習のプロセスは ML-Dashboard が別のセッションで起動するので, プロセスグループへのシグナルでは止まらない.

使い方: studio-e2e-server.py --log ログ --control-port ポート --studio-port ポート --cwd ディレクトリ -- 起動のコマンド ...
起動のコマンドは, このヘルパーが起動した時点で 1 回実行する (接続コードを待たずに進む. 準備ができたかは /code とポートで確認する).
ログは追記する. ログでは接続コードをマスクする.
意図せず ML-Studio が終わったときは, このヘルパーも同じ終了コードで終わる (/stop で止めたときは続ける).
SIGTERM を受けると, 起動したプロセスグループ全体に SIGTERM を送り, 数秒で終わらなければ SIGKILL を送る.
シグナルは, プロセスグループが残っているときだけ送る (空になったグループの pid は, 別のプロセスが取ることがあるため).
"""
import argparse
import json
import os
import pty
import re
import select
import signal
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

CODE = re.compile(rb"code=([A-Za-z0-9_-]+)")
WAIT_SECONDS = 15
KILL_AFTER_SECONDS = 5
# 停止は 30 秒で終わらなければ SIGKILL を送る. 起動は接続コードが表示されてポートが応答するまで最大 3 分待つ
STOP_WAIT_SECONDS = 30
START_WAIT_SECONDS = 180
TRAIN_WAIT_SECONDS = 150
QUICK_CONFIG = "configs/experiment/examples/quick.yaml"


class State:
    """接続コードの今の値. 新しいコードが発行されるたびに, 待っているエンドポイントへ通知する."""

    def __init__(self):
        self.condition = threading.Condition()
        self.code = None
        self.project = None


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
        raise ValueError(f"結果に top_classes がありません: {json.dumps(result, ensure_ascii=False)[:500]}")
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


class Studio:
    """
    疑似端末上で動く ML-Studio. 停止と起動を繰り返せる.

    ロックは 2 つあり, 取る順番は lock, process_lock の順にする. state.condition は, どちらのロックとも同時に持たない.
      lock          停止, 起動, 一時停止, 再開の操作を 1 つずつ行う. 起動では最大 3 分持つ
      process_lock  pid, fd, exited, stopping の組と, サーバー全体の終了 (shutting_down) を守る. 短い時間だけ持つ
    サーバー全体の終了の処理は lock を待ちきれないことがあるので, pid は process_lock の下で 1 度だけ読み, その値を使い続ける.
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
        # サーバー全体の終了. 立った後は, 新しいプロセスを起動しない
        self.shutting_down = threading.Event()
        # 意図せず終わったときの終了コード
        self.failed_status = None
        self.failed = threading.Event()

    def current(self):
        """今のプロセスの pid, exited, stopping を, 食い違わない組で返す."""
        with self.process_lock:
            return self.pid, self.exited, self.stopping

    def running(self):
        pid, exited, _ = self.current()
        return pid is not None and not exited.is_set()

    def spawn(self):
        """ML-Studio を起動する (接続コードは待たない). 接続コードは, 起動のたびに読み直す."""
        with open(self.args.log, "ab") as log:
            log.write("--- ML-Studio を起動します ---\n".encode("utf-8"))
        with self.state.condition:
            self.state.code = None
        # サーバー全体の終了の処理は, process_lock の下で shutting_down を立ててから pid を読む.
        # 確認と fork を同じロックの下で行うので, 終了の処理が見落とすプロセスは起動しない
        with self.process_lock:
            if self.shutting_down.is_set():
                raise RuntimeError("ヘルパーが終了するところなので, ML-Studio を起動しません")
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
        self.reader = threading.Thread(target=read_output, args=(fd, self.args.log, self.state), daemon=True)
        self.reader.start()
        threading.Thread(target=self.watch, args=(pid, exited, stopping), daemon=True).start()

    def watch(self, pid, exited, stopping):
        """子のプロセスの終了を待つ. 停止の操作でなく終わったときは, ヘルパーも終了するよう通知する."""
        while True:
            try:
                _, status = os.waitpid(pid, 0)
                break
            except InterruptedError:
                continue
            except ChildProcessError:
                status = 0
                break
        exited.set()
        if not stopping.is_set():
            self.failed_status = os.waitstatus_to_exitcode(status)
            self.failed.set()

    @staticmethod
    def group_alive(pid):
        """
        プロセスグループにまだプロセスが残っているか (先頭のプロセスが終わった後も, その下のプロセスが残ることがある).
        macOS では, ゾンビだけが残ったグループで EPERM になることがあるので, PermissionError も「残っていない」と扱う.
        """
        if pid is None:
            return False
        try:
            os.killpg(pid, 0)
        except (ProcessLookupError, PermissionError):
            return False
        return True

    @classmethod
    def kill_group(cls, pid, signal_number):
        """
        プロセスグループ全体にシグナルを送る. グループが残っていなければ送らない.
        グループが空になると pid は解放され, 別のプロセスがその pid を取ることがある. そのグループに送らないため, 毎回先に確認する.
        子は疑似端末のセッションの先頭なので, プロセスグループ ID が PID と同じ.
        """
        if not cls.group_alive(pid):
            return
        try:
            os.killpg(pid, signal_number)
        except (ProcessLookupError, PermissionError):
            pass

    def terminate(self, wait_seconds):
        """
        プロセスグループ全体に SIGTERM を送り, 残っていれば SIGKILL を送って, 先頭のプロセスが終わるまで待つ.
        一時停止したままだと SIGTERM を処理できないので, 先に再開する. グループが無くなったかを返す.
        先頭のプロセス (uv run) が先に終わっても, その下の ML-Studio が残ることがあるので, グループ全体が無くなるまで待つ.
        どのシグナルも, グループが残っているときだけ送る.
        pid の解放 ([release]) は呼び出し側が, ポートが閉じたことを確認してから行う.
        """
        pid, exited, stopping = self.current()
        if pid is None:
            return True
        stopping.set()
        self.kill_group(pid, signal.SIGCONT)
        self.kill_group(pid, signal.SIGTERM)
        deadline = time.monotonic() + wait_seconds
        while self.group_alive(pid) and time.monotonic() < deadline:
            time.sleep(0.2)
        # 先頭のプロセスが終わった後も, 残りのプロセスに SIGKILL を送る
        self.kill_group(pid, signal.SIGKILL)
        deadline = time.monotonic() + KILL_AFTER_SECONDS
        while (not exited.is_set() or self.group_alive(pid)) and time.monotonic() < deadline:
            time.sleep(0.2)
        return exited.is_set() and not self.group_alive(pid)

    def release(self):
        """端末を閉じ, pid を解放する. 次に起動したときに, 前の接続コードが残らないようにする."""
        with self.process_lock:
            if self.pid is None:
                return
            reader, fd = self.reader, self.fd
        # 端末の出力を読み終えてから閉じる
        reader.join(KILL_AFTER_SECONDS)
        with self.process_lock:
            try:
                os.close(fd)
            except OSError:
                pass
            self.pid = self.fd = None
        with self.state.condition:
            self.state.code = None

    def write_enter(self):
        """
        端末に Enter を送る. 起動していないときと, 送れなかったときは False を返す.
        ロックを持ったまま書き込むと, 一時停止の最中に端末の入力が詰まったとき, ほかの操作が待たされる.
        そこで fd をロックの下で複製し, ロックを解放してから複製に書き込む. 複製は元の fd が閉じられても同じ端末を指すので,
        閉じた後に番号が再利用された別のファイルへ書くことはない. 入力が詰まっているときは, 待つ時間に上限を付ける.
        """
        with self.process_lock:
            if self.fd is None or self.exited.is_set():
                return False
            try:
                fd = os.dup(self.fd)
            except OSError:
                return False
        try:
            _, writable, _ = select.select([], [fd], [], WAIT_SECONDS)
            if not writable:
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
            # 前の停止でプロセスが残ったときは, pid を解放せずに残している. 2 つ目の ML-Studio は起動しない
            pid, _, _ = self.current()
            if self.group_alive(pid):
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

    def stop(self):
        """
        停止し, プロセスが終わってポートが閉じるまで待つ.
        プロセスが残ったときは pid を解放しない. 次の停止でもう一度止められるようにし, 次の起動は 2 つ目を起動せずにエラーにする.
        """
        with self.lock:
            if not self.terminate(STOP_WAIT_SECONDS):
                raise RuntimeError("ML-Studio を停止できませんでした (プロセスが残っています)")
            try:
                pid, _, _ = self.current()
                for attempt in range(10):
                    if not studio_responds(self.args.studio_port):
                        return
                    # ポートが閉じないときは, 残っているプロセスに SIGKILL を送る (グループが残っていなければ送らない)
                    if attempt == 2:
                        self.kill_group(pid, signal.SIGKILL)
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
        ヘルパー全体を終了する. 以降は新しいプロセスを起動しない.
        起動の操作がロックを持っていると最大 3 分かかるので, ロックを待たずに先に SIGCONT と SIGTERM を送る.
        停止の操作の途中なら, ロックを取って待つ (待つ時間には上限を付ける). 残っていればグループ全体を止める.
        """
        with self.process_lock:
            self.shutting_down.set()
            pid, _, stopping = self.pid, self.exited, self.stopping
        stopping.set()
        self.kill_group(pid, signal.SIGCONT)
        self.kill_group(pid, signal.SIGTERM)
        locked = self.lock.acquire(timeout=KILL_AFTER_SECONDS)
        try:
            self.terminate(KILL_AFTER_SECONDS)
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

        def operate(self, action):
            try:
                if action == "stop":
                    studio.stop()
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
            action = self.path.strip("/")
            if action in ("stop", "start", "pause", "resume"):
                self.operate(action)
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
                # Enter を送る間は condition を持たない (端末への書き込みが詰まっても, ほかの要求を待たせないため).
                # 書き込みの前に読んだコードと比べるので, 書き込みと待ち始めの間に発行されたコードも見落とさない
                with state.condition:
                    before = state.code
                if not studio.write_enter():
                    self.reply(409, "ML-Studio が起動していないか, Enter を送れませんでした")
                    return
                with state.condition:
                    done = state.condition.wait_for(lambda: state.code != before, WAIT_SECONDS)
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

    state = State()
    studio = Studio(args, state)
    studio.spawn()
    server = ThreadingHTTPServer(("127.0.0.1", args.control_port), make_handler(studio, state, args.studio_port))
    threading.Thread(target=server.serve_forever, daemon=True).start()

    terminated = threading.Event()
    signal.signal(signal.SIGTERM, lambda *_: terminated.set())
    signal.signal(signal.SIGINT, lambda *_: terminated.set())
    status = 0
    while not terminated.is_set():
        if studio.failed.wait(0.5):
            status = studio.failed_status
            break
    server.shutdown()
    studio.shutdown()
    sys.exit(status)


if __name__ == "__main__":
    main()
