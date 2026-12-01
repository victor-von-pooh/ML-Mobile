# CLAUDE.md

ML-Mobile で作業するときの方針をまとめる.

## このリポジトリの目的

ML-Studio (5 つの段階のアプリを 1 つにまとめた Mac のアプリ) をスマホから使う窓. Kotlin の Android の専用アプリで, Mac で動く ML-Studio を外から見て使う. 作る作業 (問題の設定, モデルの組み立て) は Mac の ML-Studio に残し, アプリは ML-Studio との接続, 問題の一覧と進み, 学習の進み具合, 結果の要約, 写真で推論, 学習の終わりの知らせ, の 6 つの画面を持つ. 設計は docs/DESIGN.md にまとめる.

- アプリは ML-Studio のスマホ用の版付きの API だけを使う. 各段階のアプリの API を直に呼ばない (ML-Studio の中の作りが変わってもアプリを直さずに済むようにするため). API の約束は ML-Studio の docs/DESIGN.md の「スマホ用の API」に置く
- つなぐ道は Tailscale を前提にし, ML-Studio をインターネットに直に出さない. 外のサーバーを通す通知と Play ストアは使わない
- コードは Claude が書き, 利用者は PR を読んで Kotlin と Android の開発を学ぶ. 構成とコメントは読んで分かるように書く

## コードの書き方

- Kotlin: 公式の書き方 (Kotlin coding conventions, `kotlin.code.style=official`) に従い, Android lint を通す. コメントと KDoc は日本語で書く. 何をするかに加えて, Android や Compose に固有の決まりには, なぜそう書くかを短く添える
- 画面は Jetpack Compose と Material 3 で書く. 非同期はコルーチンと Flow, 通信は Ktor の client, JSON は kotlinx.serialization, 端末に覚える値は DataStore, 画面の移り変わりは Navigation Compose を使う. DI のライブラリ (Hilt など) は使わない (読む物を減らすため. 依存は引数で渡す)
- 版は gradle/libs.versions.toml だけに書く. Gradle の設定は Kotlin DSL (`*.gradle.kts`) で書く
- 画面に出る文は app/src/main/res/values/strings.xml に置き, ML-Studio の docs/DESIGN.md の「利用者に出る文の決まり」に合わせる (文は敬体, 見出しとボタンは敬体にしない, 問いに「?」を付けない)
- ドキュメントとコードのコメントでは, 「機械学習を全て GUI 上で行う」という目的のために開発しているリポジトリ (今は ML-Found, ML-Dashboard, ML-ModelControl, ML-CreateArchitecture, ML-EDA, ML-Fathom, ML-Inference, ML-Provide, ML-Quest, ML-Pathfinder, ML-Studio, ML-Mobile) 以外に触れない. ローカルのディレクトリ構成やパスも書かない. 道具 (Android, Kotlin, Tailscale など) の名前は書いてよい

## 文書

| ファイル | 中身 |
| --- | --- |
| README.md | 何のアプリか, できること, 使い方 (必要なもの, 入れ方, つなぐ), 文書, 開発, 署名した版を配る, ライセンス |
| docs/GUIDE.md | 画面の順の操作ガイド. 目次, 準備 (番号なし), 1. 起動する, その後に番号付きの章, 最後に困ったとき |
| docs/DESIGN.md | 今の設計と決まり. 1. 役割と位置づけ, 2. 構成, 3. 画面, 4. ML-Studio の API との約束, 5. 安全, 6. テストと CI |
| TODO.md | まだやっていないこと (優先度の順. 形はファイルの頭に書いてある) |

- まだやっていないことは TODO.md だけに置く. DESIGN.md と README には書かない
- 文書には今の動きと決まりだけを書く. 日付, 経緯 (以前は…だった, …を直した), 解決した問題は書かない. 決まりには短い理由を添える

## 進める流れ

1. 方針を変える場合や新しい機能を加える場合は, 先に docs/DESIGN.md を直す
2. `./gradlew lint testDebugUnitTest assembleDebug` を通す. 画面を変えたら手元の Pixel 8 (かエミュレータ) で `./gradlew connectedDebugAndroidTest` を通し, 実際に入れて画面を確かめる
3. **セルフレビュー**: 複数のエージェントを並行して動かし, 少なくとも次の観点で確認する
    - コード: バグ, コルーチンと状態の扱い (画面の回転やアプリの切り替えで消えないか), ML-Studio の API の約束との食い違い, 安全 (鍵の扱い, 平文の通信)
    - 画面: 文の決まり, アクセシビリティ (読み上げ, 文字の大きさ), 暗い表示
    - 新しい利用者としての再現: README の手順だけで Pixel に入れて使えるか
4. 指摘を直し, 直した内容と残した指摘をユーザーに報告する

## git

- 意味のある変更ごとにブランチを切って PR を作る. `main` に直接プッシュしない
- CI が通ったことを確かめてからマージする. 自分の PR は GitHub の仕様で Approve できないので, 確かめた内容をレビューのコメントに残してからマージする
- コミット, プッシュ, PR のマージは Claude が自分の判断で行ってよい. ただし次の 4 つを全て満たす. 1. 全ての変更をブランチと PR を通す 2. PR を, 書いたエージェントとは別のエージェントがレビューする 3. PR の最後のコミットで CI が通っている 4. 確かめた内容をレビューのコメントに残す. `main` に直接プッシュしない
- コミットメッセージと PR のタイトルは日本語の 1 行
