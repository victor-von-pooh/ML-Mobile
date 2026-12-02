"""
studio-e2e のテストが, ML-Studio の停止と起動をスクリプトに要求するための小さな HTTP サーバー.

scripts/studio-e2e.sh がテストの間だけ 127.0.0.1 で起動する. エミュレータのテストは 10.0.2.2 で届く.
POST /<操作> を受けると, 操作の名前を要求のファイルに書き, スクリプトが応答のファイルを書くまで待つ.
操作そのもの (停止, 起動, 一時停止, 再開) はスクリプトが行う. ML-Studio のプロセスを管理するのはスクリプトだけにするため.
応答のファイルの 1 行目は ok か error. 2 行目からが本文 (起動では新しい接続コード, エラーでは理由).
要求は 1 つずつ順に処理する (HTTPServer は 1 本のスレッドで動く).

使い方: python3 studio-e2e-control.py ポート 要求と応答を置くディレクトリ
"""

import os
import sys
import time
from http.server import BaseHTTPRequestHandler, HTTPServer

ACTIONS = {"stop", "start", "pause", "resume"}
# 起動は接続コードが出るまで最大 3 分かかるので, それより長く待つ
TIMEOUT_SECONDS = 240

port, directory = int(sys.argv[1]), sys.argv[2]
request_path = os.path.join(directory, "request")
response_path = os.path.join(directory, "response")


class Handler(BaseHTTPRequestHandler):
    def do_POST(self) -> None:
        action = self.path.strip("/")
        if action not in ACTIONS:
            self.reply(404, f"未対応の操作です: {action}")
            return
        # スクリプトが書きかけのファイルを読まないよう, 別の名前で書いてから置き換える
        with open(request_path + ".tmp", "w", encoding="utf-8") as file:
            file.write(action)
        os.replace(request_path + ".tmp", request_path)
        deadline = time.monotonic() + TIMEOUT_SECONDS
        while not os.path.exists(response_path):
            if time.monotonic() > deadline:
                # 次の要求が古い要求や応答を受け取らないよう, 両方のファイルを消す
                for path in (request_path, response_path):
                    try:
                        os.remove(path)
                    except FileNotFoundError:
                        pass
                self.reply(504, f"{action} が {TIMEOUT_SECONDS} 秒で終わりませんでした")
                return
            time.sleep(0.2)
        with open(response_path, encoding="utf-8") as file:
            result, _, body = file.read().partition("\n")
        os.remove(response_path)
        self.reply(200 if result == "ok" else 500, body)

    def reply(self, status: int, body: str) -> None:
        data = body.encode("utf-8")
        self.send_response(status)
        self.send_header("content-type", "text/plain; charset=utf-8")
        self.send_header("content-length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


HTTPServer(("127.0.0.1", port), Handler).serve_forever()
