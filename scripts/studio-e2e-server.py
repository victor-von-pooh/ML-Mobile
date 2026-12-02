#!/usr/bin/env python3
"""
ML-Studio を疑似端末 (pty) 上で起動し, 接続コードを HTTP で再発行するヘルパー (studio-e2e-multi.sh が使う).

ML-Studio は, 端末の Enter で接続コードを再発行する. 端末が無いと Enter を読み取らないので, 疑似端末上で起動する.
同じ ML-Studio に何度も再接続するテスト (同じ宛先の上書き) では, 使い捨ての接続コードが何度も必要になる.
そこで 127.0.0.1 の制御用のポートに HTTP のエンドポイントを開き, 要求のたびに Enter を送って新しい接続コードを返す.

  GET /reissue  Enter を送り, 新しい接続コードだけを返す (前のコードは使えなくなる)
  GET /code     今の接続コードだけを返す

使い方: studio-e2e-server.py --log ログ --control-port ポート --cwd ディレクトリ -- 起動のコマンド ...
ログでは接続コードをマスクする. 起動したプロセスが終わると, このヘルパーも同じ終了コードで終わる.
SIGTERM を受けると, 起動したプロセスの木ごと SIGTERM を送り, 数秒で終わらなければ SIGKILL を送る.
"""
import argparse
import os
import pty
import re
import signal
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

CODE = re.compile(rb"code=([A-Za-z0-9_-]+)")
WAIT_SECONDS = 15
KILL_AFTER_SECONDS = 5


class State:
    """接続コードの今の値. 新しいコードが発行されるたびに, 待っているエンドポイントへ通知する."""

    def __init__(self):
        self.condition = threading.Condition()
        self.code = None


def read_output(fd, log_path, state):
    """
    疑似端末の出力をログへ写し, 接続コードを読み取る. 端末が閉じたら終わる.

    接続コードは, 行の終わりまで読んでからマスクして書く (コードが 4096 バイトの塊の境目で割れても漏れないため).
    """
    pending = b""
    with open(log_path, "wb") as log:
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


def make_handler(fd, state):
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

        def do_GET(self):
            if self.path == "/code":
                with state.condition:
                    code = state.code
                self.reply(200 if code else 404, code or "接続コードがまだ発行されていません")
            elif self.path == "/reissue":
                with state.condition:
                    before = state.code
                    os.write(fd, b"\n")
                    done = state.condition.wait_for(lambda: state.code != before, WAIT_SECONDS)
                    code = state.code
                self.reply(200 if done else 504, code if done else "新しい接続コードが発行されませんでした")
            else:
                self.reply(404, "不明なパスです")

    return Handler


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--log", required=True)
    parser.add_argument("--control-port", type=int, required=True)
    parser.add_argument("--cwd", required=True)
    parser.add_argument("command", nargs="+")
    args = parser.parse_args()

    pid, fd = pty.fork()
    if pid == 0:
        # 子のプロセスで失敗したときは, 親の処理を続けないよう必ず終わる
        try:
            os.chdir(args.cwd)
            os.execvp(args.command[0], args.command)
        finally:
            os._exit(127)
    state = State()
    threading.Thread(target=read_output, args=(fd, args.log, state), daemon=True).start()
    server = ThreadingHTTPServer(("127.0.0.1", args.control_port), make_handler(fd, state))
    threading.Thread(target=server.serve_forever, daemon=True).start()

    def kill_group(signal_number):
        # 子は疑似端末のセッションの先頭なので, プロセスグループ ID が PID と同じ. 木ごと送る
        try:
            os.killpg(pid, signal_number)
        except ProcessLookupError:
            pass

    def stop(_signal, _frame):
        kill_group(signal.SIGTERM)
        # 数秒で終わらなければ SIGKILL を送る
        timer = threading.Timer(KILL_AFTER_SECONDS, kill_group, args=(signal.SIGKILL,))
        timer.daemon = True
        timer.start()

    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    while True:
        try:
            _, status = os.waitpid(pid, 0)
            break
        except InterruptedError:
            continue
    server.shutdown()
    sys.exit(os.waitstatus_to_exitcode(status))


if __name__ == "__main__":
    main()
