# 手元の Pixel 8 での確認の手順

端末でしか確認できない項目を, 順に確認する手順書です. 各手順は「すること」と「こうなれば良い」を対にしてあります. 「こうなれば良い」の通りにならなかったときは, その手順の番号と画面の状態を記録してください. 章は, 番号の順に行うと前の章の結果を次の章でそのまま使えるように並べてあります.

## 目次

- [CI で確認している項目](#ci-で確認している項目)
- [準備](#準備)
- [1. 前のバージョンから上書きでインストールする](#1-前のバージョンから上書きでインストールする)
- [2. ML-Studio に接続する](#2-ml-studio-に接続する)
- [3. 保存したトークンの暗号化](#3-保存したトークンの暗号化)
- [4. 問題, 学習, 結果のタブ](#4-問題-学習-結果のタブ)
- [5. 写真のタブ](#5-写真のタブ)
- [6. 学習の終わりの通知](#6-学習の終わりの通知)
- [7. ホーム画面のウィジェット](#7-ホーム画面のウィジェット)
- [8. 暗い表示と TalkBack](#8-暗い表示と-talkback)
- [9. 家の外から Tailscale を経由して使う](#9-家の外から-tailscale-を経由して使う)
- [10. 署名した Release の APK をインストールする](#10-署名した-release-の-apk-をインストールする)
- [11. アプリのアイコンのショートカット](#11-アプリのアイコンのショートカット)
- [12. 複数の ML-Studio](#12-複数の-ml-studio)
- [13. 接続できないときの最後に読めた一覧](#13-接続できないときの最後に読めた一覧)
- [14. クイック設定のタイル](#14-クイック設定のタイル)
- [15. 全ての問題の実行中の学習](#15-全ての問題の実行中の学習)

## CI で確認している項目

次の項目は CI (GitHub Actions) が PR のたびに確認しているので, 手順書では省きます. 端末でしか確認できない項目に時間を使うためです. ただし, CI が部品だけを確認している項目でも, 端末での実際の動きを確認する必要がある項目は手順に残してあります.

- 単体テスト: QR コードの中身の解析, 宛先の検査, ML-Studio の API の応答の読み方, 理由から文への振り分け, トークンの保存の形と暗号の失敗の扱い, 写真を縮小する計算と送る形, 履歴の保存と上限, 履歴の絞り込み
- 画面のテスト (エミュレータ): 各タブの部品の表示と文, 最後に読めた一覧と帯の表示 (学習を止める操作が表示されないことを含む), 通知の許可の部品の見た目, 通知をタップしたときの画面の遷移, 写真の履歴の増え方と消去と絞り込み, 複数枚の結果の一覧, 結果の絞り込み (タブの切り替え, 回転, 詳細画面との行き来), 本物の Keystore の暗号の往復と改ざんの検出. 画面を横向きにしたときの並びは 4 章で, 端末で確認します
- 本物の ML-Studio に接続するテスト (`studio-e2e`): 本物の ML-Studio を起動し, エミュレータのアプリで次を確認している.
  - 接続: 接続コードの交換 (`POST /pair`), `GET /info`, トークンの保存, 保存した接続先への再接続
  - 問題のタブ: サンプルの問題 6 件 (学習を持つ 3 件と, 持たない 3 件) が一覧に表示され, 選べること. 5 つの段階の状態が ML-Studio の API と同じこと
  - 学習のタブ
    - 終わった学習の loss の曲線
    - 実行中の学習のエポックの進捗
    - 実行中の学習の欄
    - 「学習を止める」のダイアログと, ジョブが中断になるまで
    - 完了した学習の「同じ設定でやり直す」の確認ダイアログ. 「やめる」ではジョブの数が変わらず, 「やり直す」では新しいジョブが一覧に追加されること
    - 学習は 5 つ. 1 つ目の問題は数エポックで終わる学習と実行中の学習, 2 つ目の問題は実行中の学習
    - 学習の警告: 学習を持たない追加の問題のうち 1 つで, loss が NaN になる学習と loss が下がらない学習を実行する. ジョブのカードに 2 つの警告が表示されること. 警告が 1 回だけ通知されること
  - 結果のタブ: 「まだ無い」状態の案内
    - 赤の判定の結果: ラベルを入れ替えた実際の小さな学習から推論パッケージを作り, 推論した結果のカードで結論が隠れること. 「承知の上で結論を見る」をタップすると結論が開くこと. 最後に読めた一覧でも結論が隠れること
    - 結果の詳細から曲線を開く: 赤の判定の結果の詳細で「元の学習の loss 曲線」をタップすると学習のタブに切り替わり, 元の学習が ML-Studio に無いので「この結果の元になった学習は、この問題の学習の一覧にありません。…」が表示されること
    - 判定が「確認できません」の結果: 出力の形をベクトルにした推論パッケージで推論し, カードに「確認できません」と決めたことの文が表示されること
  - 写真のタブ: 画像の分類の推論パッケージ (学習しない) で, 写真 1 枚, 大きな写真, 縦の写真, 3 枚の一括を推論し, 結果と履歴が表示されること. 結果が, ML-Studio の API (推論の段階) で推論した結果と同じこと (縦の写真の向きを含む)
    - 3 枚の一括では, 1 枚目の進捗と, 送信中にボタンが無効になること, 2 枚目と 3 枚目への進捗を確認する
    - 4 枚の一括は, 1 枚目が成功した後に ML-Studio を強制停止して, 一括が止まることを確認する. ML-Studio を停止してから送る 3 枚の一括でも, 一括が止まることを確認する
    - 既製のモデルの推論パッケージ (resnet18) では写真を 1 枚送り, 縮小と推論の間にボタンが無効になること, 上位 5 つの種類が ML-Studio の API と同じことを確認する
    - パッケージが無い問題の案内を確認する
    - 写真のファイルはテストが端末に書き, 「ギャラリーから選ぶ」の代わりに直接渡す. 一括の写真は, テスト用 APK に入れた `GatedPhotoProvider` の content:// の Uri で渡す
  - 接続が切れたとき: ML-Studio を停止したときと起動し直したときのエラー. 再接続. `AppContainer` と画面を作り直しても, 保存済みの接続先から始まり, トークンを復号し直して一覧が表示されること
  - 最後に読めた一覧: ML-Studio を一時停止した後に初めて開いた学習と結果のタブの帯と案内. 結果のタブでは「詳細を見る」が表示されないこと. 学習のタブでは「学習を止める」と「同じ設定でやり直す」が表示されないこと. 再開すると帯が消えること
  - 複数の ML-Studio: 2 台の ML-Studio (ポートとデータのディレクトリを分ける) を追加し, 次を確認している. 設定の「接続先」の表示, 切り替えのダイアログ, 切り替えた後の問題の一覧と写真の履歴とショートカット, 削除, 同じ宛先の上書き, 5 件の上限, 接続の画面の「接続先を削除」, 切り替えた後のウィジェットの内容と通知. QR コードをカメラで読み取る部分は, 読み取った後の処理に直接渡す

この手順書が確認するのは, 結果の詳細, 既製のモデルの推論, 縦に撮った写真の向き, カメラ, 別のアプリの画面 (ギャラリー), 通知の許可のダイアログと本物の通知, WorkManager が動く間隔, ホーム画面のウィジェットとクイック設定のタイルの見え方, 画面ロックと再起動, 読み上げ, Tailscale を経由した家の外からの経路, 署名した APK です.

## 準備

- [ ] Mac の ML-Studio を最新のバージョンに更新し, 次の問題を用意する
  - 写真を受け付ける推論パッケージを持つ問題. パッケージは, 既製のモデルのパッケージと画像のパッケージを 1 つずつ用意する. 既製のモデルのパッケージは, ML-Studio を起動してから一度も推論していない状態にする (5 章の最初の推論で, 初めての読み込みにかかる時間を確認する)
  - 結果のタブに赤の判定の結果 (比べる相手を明らかに下回った実験から作った推論パッケージ) が表示される問題
  - 数エポックで終わる短い学習を, 何度でも始められる問題 (下の「学習の用意」)
- [ ] Mac と Pixel 8 に Tailscale をインストールして同じ tailnet に接続し, Tailscale の管理画面で MagicDNS をオンにする
- [ ] Mac のターミナルで ML-Studio を `ml-studio --mobile --host <Mac の Tailscale の IP> --mobile-host <Mac の MagicDNS の名前>` で起動し, QR コードが表示されることを確認する
- [ ] Pixel 8 の USB デバッグをオンにして Mac に接続し, `adb devices` に `device` と表示されることを確認する (README の「手元でビルドしてインストールする」)
- [ ] Pixel 8 の自動回転をオンにする
- [ ] 「接続先を削除」を使う手順は, 保存した ML-Studio が 1 件のときを前提にする. 12 章を終えたら, 設定で余分な接続先を削除して 1 件に戻してから, ほかの章を行う (「接続先を削除」は, ほかに保存した ML-Studio があると別の ML-Studio に切り替わるため)

### QR コードの再表示

QR コードは 1 回しか使えず, 表示してから 5 分で期限が切れます. 手順の中で QR コードをもう一度読み取るときは, その都度 Mac のターミナルで Enter を押して QR コードを再表示し, 再表示した QR コードを読み取ります.

手順書をやり直すたびに接続が増え, ML-Studio が受け付ける上限 (32 台) に近づきます. 手順書を最後まで終えるたびに, Mac の ML-Studio の画面の「スマホ (N 台)」で古い接続を切断してください.

### 学習の用意

学習はこの順で, 合計で次の本数を始めます. 短い学習を同じ問題で繰り返し始められるようにしておくと楽です. 4 章と 7・8 章の分は, 動き続ける長い学習 (エポックが多いもの) を別に用意します.

| 章 | 始める本数 | 状態 |
| --- | --- | --- |
| 4 章 | 1 本 | 動き続ける長い学習 (エポックが多いもの). 実行中のカードを確認するので, 止めずに動かしておく |
| 6 章 | 3 本 (手順 1 で 1 本, 手順 7, 8 で 1 本ずつ) | 手順 1 は動き続ける長い学習 (手順 6 で止める). 手順 7, 8 は数エポックで終わる短い学習 |
| 7 章と 8 章 | 1 本 | 動き続ける長い学習 (4 章とは別の 1 本). 7 章から動かし, 8 章の手順 7 で止める. 7 章の最初の 1 本は動かしたままにして, 8 章の前提を残す |
| 9 章 | 1 本 | 完了 |
| 14 章 | 1 本 | 動き続ける長い学習. 手順 3 で止める |

学習の状態の作り方は次の通りです.

- 完了: そのまま終わるまで待つ
- 中断: 動いている間に, ML-Studio の画面で止める
- 失敗: 動いている間に, Mac の Activity Monitor で学習の python (コマンドラインに実験のフォルダが含まれるもの) を終了か強制終了する. Ctrl-C に当たる止め方は中断になるので使わない

## 1. 前のバージョンから上書きでインストールする

この章は, 後の章でアプリのデータを消すので, 最初に行います. 前のバージョンは, トークンを暗号化する前のバージョン (debug の署名) です. その上に今のバージョンを上書きでインストールし, 前のバージョンで接続した状態を引き継げることを確認します.

前のバージョンが無いときは, この章を飛ばし, README の「手元でビルドしてインストールする」の通りに `./gradlew installDebug` で今のバージョンをインストールして 2 章へ進みます.

1. すること: 前のバージョンをインストールし, ML-Studio に接続する (QR コードは再表示したものを読み取る)
   - [ ] こうなれば良い: 前のバージョンで接続できる
2. すること: 前のバージョンの問題のタブを開く
   - [ ] こうなれば良い: 一覧が表示される
3. すること: ホーム画面に戻り, Mac で `./gradlew installDebug` を実行して今のバージョンを上書きでインストールする. アンインストールはしない
   - [ ] こうなれば良い: 「署名が違う」などのエラーが表示されずにインストールできる
4. すること: ML-Mobile を開く
   - [ ] こうなれば良い: QR コードを読み取る画面が表示されず, 接続したままで問題のタブの一覧が表示される (保存したトークンが平文から暗号化した形に移行している)
5. すること: 学習のタブと結果のタブを開く
   - [ ] こうなれば良い: QR コードをもう一度読み取らずに使え, 「ML-Studio との接続が切れました」が表示されない

## 2. ML-Studio に接続する

1. すること: `adb shell pm clear io.github.victor_von_pooh.mlmobile` を実行して, ML-Mobile を開く
   - [ ] こうなれば良い: 案内は表示されず, 「ML-Studio との接続」の画面に「QR コードを読み取る」が表示される
2. すること: 端末の設定でこのアプリのカメラを「許可しない」にしておき, 「QR コードを読み取る」をタップする
   - [ ] こうなれば良い: 「カメラを使う許可がありません。QR コードを読み取ったり写真を撮ったりするには、端末の設定でこのアプリにカメラを許可してください。」が表示される
3. すること: 「設定を開く」をタップする
   - [ ] こうなれば良い: 端末の設定が開く
4. すること: 設定でカメラを許可して戻り, Mac のターミナルに表示された QR コードを読み取る
   - [ ] こうなれば良い: 「接続しました」が表示される
5. すること: 画面の項目を見る
   - [ ] こうなれば良い: 「ML-Studio の名前」「バージョン」「Mac の名前」「接続先」が表示され, 「問題を見る」で問題のタブが開く
6. すること: 「接続先を削除」をタップして確認のダイアログで「削除する」をタップし, Enter で QR コードを再表示して, 5 分以上待ってから読み取る
   - [ ] こうなれば良い: 「QR コードに含まれる接続コードが使えません (合わないか、期限切れか、使用済みです)。…」が表示される
7. すること: もう一度 Enter で QR コードを再表示し, すぐに読み取る
   - [ ] こうなれば良い: 接続できる
8. すること: 「ML-Studio との接続」の画面で「接続先を削除」をタップし, 確認のダイアログで「削除する」をタップする
   - [ ] こうなれば良い: QR コードを読み取る最初の画面に戻る
9. すること: Enter で QR コードを再表示して読み取り, 接続し直す
   - [ ] こうなれば良い: 接続できる (次の章へ進む)

### 自動テストで確認する

次の確認は, 本物の ML-Studio に接続した `StudioE2ETest` の `walksFourTabsAgainstRealStudio` で行います. 実機では確認しません.
Tailscale をオフにする代わりに, テストが ML-Studio を停止します. 問題のタブは, 下にスワイプする操作の代わりに, アクセシビリティの操作「再読み込み」で再取得します.

- 使用済みの接続コードをもう一度読み取ると, ML-Studio が拒否し, 「QR コードに含まれる接続コードが使えません。…」のエラーになること. 保存済みの接続先は, そのまま使えること
- ML-Studio を停止して問題のタブを再取得すると, 「ML-Studio に接続できません。…」が表示されること
- ML-Studio を起動し直して「再読み込み」をタップすると, 「ML-Studio との接続が切れました。…」が表示されること (起動し直すとトークンが使えなくなる. 自動の再読み込みの途中でこの文が先に表示されることもあるので, テストは「再読み込み」のボタンが残っているときだけタップする)
- 「ML-Studio との接続を開く」をタップし, 起動し直した ML-Studio の接続コードを読み取ると, 再接続して問題のタブの一覧が表示されること
- ML-Studio を一時停止して再取得すると, 「ML-Studio に接続できません。…」が表示されること. 再開して「再読み込み」をタップすると一覧が表示されること
- `AppContainer` と画面を作り直しても, 保存済みの接続先から始まり, トークンを復号し直して一覧が表示されること. テストのプロセスは終了できないので, アプリの終了の代わりに作り直す
- プロセスを終了して開き直したときに接続が残ることは, 自動テストでは確認していません

## 3. 保存したトークンの暗号化

接続した状態から始めます.

1. すること: Pixel 8 の設定で画面ロックの種類 (PIN, パターン, 指紋など) を別の種類に変更し, ML-Mobile を開く
   - [ ] こうなれば良い: 接続したままで, 一覧が表示される (この鍵は画面ロックを必要としないので, 画面ロックを変更しても鍵は残る)
2. すること: 画面ロックを「なし」にして ML-Mobile を開く
   - [ ] こうなれば良い: 接続したままで, 一覧が表示される
3. すること: 画面ロックを元の種類に戻して, ML-Mobile を開く
   - [ ] こうなれば良い: 接続したままで, 一覧が表示される
4. すること: Pixel 8 を再起動し, 画面ロックを解除して ML-Mobile を開く
   - [ ] こうなれば良い: 接続したままで, 一覧が表示される
5. すること: `adb shell pm clear io.github.victor_von_pooh.mlmobile` を実行して, 開く (鍵もデータと一緒に削除される)
   - [ ] こうなれば良い: 案内は表示されず, QR コードを読み取る最初の画面になる
6. すること: Enter で QR コードを再表示して読み取り, 接続し直す
   - [ ] こうなれば良い: 接続できる (次の章へ進む)

鍵だけが無くなる場合 (「保存した ML-Studio の接続情報を読み込めなかったため、削除しました。…」) は, 端末で鍵だけを削除する手段が無いため, ここでは再現できません. 単体テストと画面のテストで確認しています.

### 自動テストで確認する

`AppContainer` と画面を作り直しても, 保存済みの接続先から始まり, トークンを復号し直して一覧が表示されることは, 2 章の「自動テストで確認する」に書いた `StudioE2ETest` で確認します. プロセスを終了して開き直す確認は, 自動テストでは行っていません.

## 4. 問題, 学習, 結果のタブ

接続した状態から始めます. 準備の「学習の用意」の通り, 4 章用の学習を 1 本, 動かしておきます (動き続ける長い学習にする).

1. すること: 問題のタブで, 学習を終えた問題をタップして選ぶ
   - [ ] こうなれば良い: 「選択中」が付き, 上の帯に「問題: 〈名前〉」が表示される
2. すること: 問題のタブで, 赤の判定の結果がある問題を選ぶ. 結果のタブで, 赤の判定のカードにある「承知の上で結論を見る」をタップして結論を開く. 学習のタブへ移り, 結果のタブへ戻る
   - [ ] こうなれば良い: 開いていた結論は隠れ, 「承知の上で結論を見る」に戻る
3. すること: 学習のタブへ移って結果のタブへ戻り (結論を再び隠す), 赤の判定の結果で詳細を開く. 「承知の上で結論を見る」をタップする前に, 「共有する」をタップして, 共有シートで文を受けるアプリを選ぶ
   - [ ] こうなれば良い: 共有シートが開き, 送った先に, 推論パッケージの名前, 問題, 種類, 推論した時刻, 学習の評価の文が届く. 結果の識別子と写真は付かない. 赤の判定では, 要約の代わりに「要約 (決めたこと、この結果、次にすること) は、学習の評価が比べる相手を明らかに下回ったため省いています。」が付く
4. すること: 「承知の上で結論を見る」をタップしてから, もう一度「共有する」をタップする
   - [ ] こうなれば良い: 今度は決めたこと, この結果, 学習の評価, 次にすることが文に入り, 省いたことの文は付かない
5. すること: Pixel 8 を横向きにして 4 つのタブを順に見て, 結果のタブでカードの「詳細を見る」をタップし, 学習のタブで曲線のあるジョブを選ぶ
   - [ ] こうなれば良い: 下の帯が左端の縦の帯に切り替わり, 結果のタブは左に一覧, 右に選んだ結果の詳細 (赤の結論は隠れたまま) が並び, 学習のタブは左にジョブのカード, 右に曲線が並ぶ. 縦に戻すと下の帯に戻り, 選んだ問題と開いた結果が残る
6. すること: Pixel 8 を横向きにして学習のタブを開く
   - [ ] こうなれば良い: カードが左の欄に収まり, 文字が切れず, 進捗バーが欄の幅に収まる
7. すること: 比べているとき, 暗い表示で曲線を見る. TalkBack で曲線に触れて, 読み上げを聞く
   - [ ] こうなれば良い: 暗い表示でも, 色が分からなくても実線と破線で見分けられる
   - [ ] こうなれば良い: 読み上げが長すぎず, 聞き取れる速さで読まれる

### 自動テストで確認する

次の確認は, エミュレータの画面テストとスクリーンショットのテストで行います. 実機では確認しません.
スクリーンショットのテストは, 保存した画像と比較します. 暗い背景での読みやすさは, 画像を人が見て確認します.
画面を横向きにしたときの並びと, 曲線の聞こえ方は, この章の手順で確認します.
次の項目は, TalkBack を動かさずに, TalkBack が読む情報 (contentDescription, stateDescription, 役割, liveRegion) を確認する読み上げのテストです. 読み上げの文は固定の文字列と比べます.
タッチ操作は, Compose のテストの `performTouchInput` で送ります. 位置は曲線の幅と高さに対する割合で決めるので, 画面の大きさに依存しません.
曲線の下の「エポック 〜 から 〜 を見ています」の数は, 端まで動かしたときの固定の値と比べます.

- 絞り込みのチップの文字とアイコンが, 暗い表示でも読めること: `ResultsScreenshotTest` の `filteredDark` (明るい表示は `filteredLight`)
- 実行中, 後の処理中, 完了のジョブのカードで, 進捗バーの色と文字が暗い背景でも読めること: `TrainingScreenshotTest` の `dark` (明るい表示は `light`)
- 段階の行を開いた詳細の文字が, 暗い表示でも読めること: `ProblemsStatesScreenshotTest` の `stageDetailDark` (明るい表示は `stageDetailLight`)
- 問題のタブの 5 つの段階の状態が, ML-Studio の API が返す状態と同じであること: `StudioE2ETest` の `walksFourTabsAgainstRealStudio` (本物の ML-Studio. 以下の 4 つも同じテスト)
- 終わったジョブのカードをタップすると, loss の曲線が表示され, カードにエポック「3 / 3」が表示されること: `StudioE2ETest` の `walksFourTabsAgainstRealStudio`
- 動き続ける学習が「実行中」で, 再取得するたびにエポックが進むこと. 再取得は, アクセシビリティの操作「再読み込み」で行う: `StudioE2ETest` の `walksFourTabsAgainstRealStudio`
- 「学習を止める」をタップすると「この学習を止めますか」のダイアログが表示され, 「やめる」では学習が動き続けること: `StudioE2ETest` の `walksFourTabsAgainstRealStudio`
- もう一度「学習を止める」をタップし, ダイアログの「学習を止める」をタップすると「止めるよう要求しました」が表示され, 再取得するとジョブが「中断」になること: `StudioE2ETest` の `walksFourTabsAgainstRealStudio`
- 実行中のカードに, 進捗バー, 開始時刻, 経過時間が表示されること. 終了時刻と所要時間は表示されないこと: `ElapsedTimeTest` の `runningCardShowsStartAndElapsedButNotEndOrTaken`
- 終わったカードに, 開始時刻, 終了時刻, 所要時間が表示されること. 経過時間と残り時間は表示されず, 進捗バーが満ちていること: `ElapsedTimeTest` の `finishedCardShowsStartEndAndTakenButNotElapsed`
- 画面を開いたまま, 再取得しなくても経過時間が 1 分ごとに進むこと (テストでは時計を差し替えて時間を進める): `ElapsedTimeTest` の `elapsedAdvancesEveryMinuteWithoutReloading`
- 最後に読めた一覧では, 経過時間が読めた時点の値のまま進まないこと: `ElapsedTimeTest` の `snapshotElapsedStaysAtSavedValue`
- 回転しても, 他のタブへ移って戻っても, 経過時間が巻き戻らないこと: `ElapsedTimeTest` の `elapsedNeverGoesBackAfterRestorationOrLeavingTheTab`
- ホーム画面へ戻っている間の時間が加算されて, アプリへ戻った直後から今の値になること: `ElapsedTimeTest` の `elapsedIncludesTimeSpentInBackgroundAfterReturning`
- 段階の名前の直後に状態の名前が表示され, 行の状態と同じであること: `ProblemsScreenTest` の `showsStagesAndStates`
- 段階の行をタップすると理由の全文が開き, 問題は選ばれないこと. もう一度タップすると閉じること: `ProblemsScreenTest` の `opensAndClosesStageDetail`
- 理由が無い段階と読めない段階の行をタップすると, それぞれの説明が表示されること. ML-Studio の画面での手順は表示されないこと: `ProblemsScreenTest` の `explainsMissingReasonAndUnreadableStage`
- 「戻る段階」は, ML-Studio が返しているときだけ表示されること: `ProblemsScreenTest` の `showsBackStageOnlyWhenResponseHasIt`
- 回転しても, 再取得で一覧が新しくなっても, 開いた行は開いたまま, 他の行は閉じたままであること: `ProblemsScreenTest` の `keepsStageDetailOpenAfterRestorationAndRefresh`
- 最後に読めた一覧でも段階の行が開くこと. 再取得で新しい一覧になっても開いたままであること: `ProblemsScreenTest` の `opensDetailOfSnapshotList`, `keepsDetailOpenWhenSnapshotIsReplacedByFreshList`
- 絞り込みの組の名前が見出しで読み上げられ, チップの選んだ状態が読み上げられること. 種類のチップが「種類: 画像」のように読み上げられること: `FilterChipsReadAloudTest` の `groupNamesAreHeadingsAndChipsReadTheirSelectedState`
- チップをタップすると件数の文が割り込まない読み上げ (Polite) の 1 つの文で読み上げられ, 全て外すと何も読み上げないこと: `FilterChipsReadAloudTest` の `tappingChipAnnouncesTheCountAsOneSentenceAndClearingAnnouncesNothing`
- ジョブのカードが 1 つのボタンとして, 状態の名前, エポック, 開始時刻を読み上げ, 48dp 以上であること: `JobCardReadAloudTest` の `cardIsOneButtonThatReadsStateEpochAndStartTime`
- 経過時間と残り時間が, カードとは別に 1 行ずつ読み上げられること: `JobCardReadAloudTest` の `elapsedAndRemainingAreReadAsSeparateLinesOutsideTheCard`
- 値が無い欄が「なし」と読み上げられること: `JobCardReadAloudTest` の `missingValuesAreReadAsNone`
- 進捗バーが「60%」のように割合だけを読み上げること: `JobCardReadAloudTest` の `progressBarReadsOnlyThePercentage`
- 経過時間が変わっても読み上げが割り込まないこと: `JobCardReadAloudTest` の `elapsedTimeChangingDoesNotInterrupt`
- 状態の名前が, 状態が変わったときだけ読み上げられること: `JobCardReadAloudTest` の `announcesStateNameOnlyWhenTheStateChanges`
- 段階の行が, 名前, 状態, 理由の 1 行を 1 つのボタンとして読み上げ, 「閉じています」の状態が付き, 48dp 以上であること. 開くと「開いています」になること: `ProblemsScreenTest` の `stageRowReadsNameStateAndReasonAsOneButtonThatIsAtLeast48dp`, `opensAndClosesStageDetail`
- 実際の ML-Studio で, 赤の判定の結果がある問題を選ぶと, 結果のタブのカードで結論が隠れること. 学習の評価の見出しと「承知の上で結論を見る」は表示されること: `StudioE2ETest` の `walksFourTabsAgainstRealStudio`
- 同じカードの「詳細を見る」をタップしても結論は隠れたままで, 「承知の上で結論を見る」をタップすると結論が開くこと: `StudioE2ETest` の `walksFourTabsAgainstRealStudio`
- 回転しても, 赤の結論が開いたままであること: `MainScreenTest` の `keepsAcknowledgedRedBriefAfterRecreate`
- 詳細を開いて戻ると, 一覧のスクロール位置が保たれること: `ResultsFilterNavigationTest` の `keepsScrollPositionAfterReturningFromDetail`
- 絞り込みのチップの並びと, 判定グループの見出しが表示されること. 種類が 1 つしか無い一覧では, 種類グループが表示されないこと: `ResultsScreenTest` の `filterChipsShowTextAndKindsOnlyWhenTwoOrMore`, `hidesKindChipsWhenOnlyOneKind`
- 「下回る」で赤の結果だけが残ること. 件数の文が表示され, 赤の要約は隠れたままであること: `ResultsScreenTest` の `levelChipNarrowsListAndReportsSelectedState`
- 種類のチップで, その種類の結果だけが表示され, もう一度タップすると外れること: `ResultsScreenTest` の `kindChipAloneShowsOnlyThatKindAndTapAgainClearsIt`
- 判定のチップをもう一度タップすると, 種類の絞り込みだけが残ること: `ResultsScreenTest` の `levelChipTapAgainRemovesOnlyTheLevelFilter`
- 種類と判定を組み合わせ, 「上回る」を追加すると, 両方に一致する結果が表示されること: `ResultsScreenTest` の `kindAndLevelCombine`, `severalLevelsAreAddedInsideOneKind`
- 判定が色だけでなく文字列でも分かること: `ResultsScreenTest` の `showsHeadlineForEachLevelWithoutColorNames`
- 一致する結果が無いと「条件に合う結果はありません。」が表示され, 「絞り込みを外す」で全ての結果に戻ること: `ResultsScreenTest` の `showsNoMatchMessageAndClearsFilter`
- 他のタブへ移って戻っても, 絞り込みが残ること: `ResultsFilterNavigationTest` の `filterStaysAfterSwitchingTabs`
- 回転しても, 絞り込みが残ること: `ResultsFilterNavigationTest` の `filterStaysAfterRecreate`
- 別の問題を選ぶと, 絞り込みが外れること: `ResultsFilterNavigationTest` の `filterIsClearedWhenAnotherProblemIsSelected`
- 横幅が広いとき, 詳細を表示している結果が絞り込みで隠れたら, 右の詳細欄が案内に戻ること: `ResultsFilterNavigationTest` の `expandedShowsPlaceholderWhenFilterHidesSelectedResult`
- 続けて戻る操作をすると, 何も起きない戻りにならず, 結果のタブから抜けること: `ResultsFilterNavigationTest` の `backAfterDetailWasHiddenByFilterLeavesResultsTab`
- 最後に読めた一覧でも絞り込めること. 赤の要約は隠れたままであること: `ResultsScreenTest` の `filterWorksOnSnapshotToo`
- 曲線の上で 2 本の指を広げると表示している範囲が狭まり, 閉じると全体に戻ること: `CurveGestureTest` の `pinchOutZoomsInAndPinchInZoomsBackOut`
- 拡大したまま横にドラッグすると範囲が動き, 先頭 (エポック 1 から 11) と最後 (エポック 11 から 21) で止まること: `CurveGestureTest` の `horizontalDragMovesWindowAndStopsAtEdges`
- 曲線の上から縦にスワイプすると学習のタブがスクロールし, 曲線の範囲は変わらないこと: `CurveGestureTest` の `verticalSwipeScrollsParentWithoutChangingWindow`
- 曲線をダブルタップすると全体に戻り, 「全体を見る」が消えること: `CurveGestureTest` の `doubleTapResetsToFullRange`
- 「拡大する」「後のエポックへ」「縮小する」をタップするたびに範囲の文が変わること: `CurveGestureTest` の `zoomButtonsKeepTheirPositionWhileTheRangeChanges`, `TrainingScreenTest` の `zoomsWithButtonsAndResets`
- タップしてもボタンの位置が動かないこと: `CurveGestureTest` の `zoomButtonsKeepTheirPositionWhileTheRangeChanges`
- 曲線をタップするとそのエポックの系列ごとの値が右上に表示され, 同じ位置をもう一度タップするか「閉じる」をタップすると消えること: `CurveGestureTest` の `tapShowsValuesOfThatEpochAndTappingAgainOrCloseButtonHidesThem`
- 長押しでも値が表示されること: `TrainingScreenTest` の `longPressShowsValuesAndCanBeClosed`
- 系列のボタンは曲線の上にあること: `CurveGestureTest` の `seriesButtonsSitAboveChart`
- 系列のボタンで隠すとチェックの印が消えて枠だけになり (取り消し線は付かない), 値の表示からも消えること: `CurveGestureTest` の `hiddenSeriesLoseCheckWithoutStrikethroughAndDisappearFromValueReadout`
- 最後の 1 つは隠せないこと: `TrainingScreenTest` の `togglesSeriesButLastOneCannotBeHidden`
- 縦向きと横向きを切り替えても, 拡大した範囲と隠した系列が残ること: `TrainingScreenTest` の `keepsZoomWhenLayoutChangesBetweenPortraitAndLandscape`
- 画面を作り直しても, 拡大した範囲と隠した系列が残ること: `TrainingScreenTest` の `keepsZoomAndHiddenSeriesAcrossRestoration`
- 曲線の枠が戻るジェスチャーの除外欄として OS に渡され, 高さが曲線の高さと 200dp の小さい方になること: `CurveGestureTest` の `rightEdgeIsExcludedFromSystemBackGestureAndDragFromThereMovesCurve`
- 右の縁から始めた横のドラッグで曲線が動くこと: 同じテスト. ドラッグが OS の戻るジェスチャーとして処理されないことまでは確認していません
- 比較中に「比べている学習: 〈名前〉」が表示されること: `TrainingScreenTest` の `comparingShowsPartnerNameAndBothJobsValuesInReadout`
- 比較中の凡例に, 2 つのジョブの名前と系列の名前が並ぶこと: `comparingShowsTwoJobsAndStopReturnsToOne`
- 比較中の曲線の読み上げに, 2 つのジョブの系列ごとの最新の値と最初の値が入ること. どちらが実線でどちらが破線かも伝わること: `CurveReadAloudTest` の `descriptionReadsBothJobsLatestValuesAndWhichIsWhich`
- 比較中に系列のボタンで隠すと, 読み上げからその系列が消えること. ボタンが, チェックボックスとして「表示中」「非表示」の状態付きで読まれること: `CurveReadAloudTest` の `descriptionDropsHiddenSeriesAndLegendButtonsReadTheirState`
- 曲線の操作の一覧に「前のエポックの値を読む」「次のエポックの値を読む」が並び, 実行すると 2 つのジョブの値が 1 つのまとまりで表示されること. 点が無いエポックは「点なし」と読まれ, 最後で「最後のエポックです。」と読み上げられること: `CurveReadAloudTest` の `customActionsReadValuesOfBothJobsAndAnnounceTheEnd`
- 値の表示が, 更新されたときに自動で読み上げられること (liveRegion) と, 「閉じる」で消えること: `CurveReadAloudTest` の `readoutIsReadAsOneBlockAndCanBeClosed`
- 比較中の値の表示に, 2 つのジョブの値が並ぶこと: `comparingShowsPartnerNameAndBothJobsValuesInReadout`
- 「比べるのをやめる」で 1 つ目のジョブだけに戻ること: `comparingShowsTwoJobsAndStopReturnsToOne`
- 横向きの配置でも比較が表示されること: `comparingIsShownInSideBySideLayout`
- 比較中に画面を作り直しても, 比較が残ること: `comparingSurvivesRestoration`
- 別のジョブを開くと, 比べる相手が外れること: `openingAnotherJobDropsPartner`

線や色の描画そのものは, 自動テストで確認していません. 系列の選び方, 色, 実線と破線の分け方, 目盛りの範囲は, 単体テストで確認しています.

- 隠した系列の線が消えること: `CurveViewTest` の `visibleSeriesKeepsOrderAndFallsBackToAll` が, 描く系列の選び方を確認しています
- 同じ名前の系列が同じ色になり, 選んだジョブが実線, 比べるジョブが破線になること: `CurveCompareTest` の `compareSharesColorBySeriesAndSplitsDashByJob`
- 縦の目盛りが表示している範囲の値に合うこと: `CurveViewTest` の `valueRangeFollowsVisibleWindow`

## 5. 写真のタブ

接続した状態から始めます. 問題のタブで, 写真を受け付ける推論パッケージを持つ問題を選びます. 既製のモデルのパッケージを, この章で最初に推論します.

1. すること: 端末の設定でこのアプリのカメラを「許可しない」にする. 写真のタブを開き, 既製のモデルの推論パッケージを選んで「写真を撮る」をタップする
   - [ ] こうなれば良い: 「カメラを使う許可がありません。…」が表示される
2. すること: 「設定を開く」で設定を開いてカメラを許可し, 戻って「写真を撮る」をタップする
   - [ ] こうなれば良い: カメラが開く
3. すること: 横向きの写真を 1 枚撮って確定する (既製のモデルを初めて使う推論)
   - [ ] こうなれば良い: 「写真を縮小しています…」「推論しています。数十秒かかることがあります…」が表示される
4. すること: 送信中に, 「写真を撮る」と「ギャラリーから選ぶ」をタップする
   - [ ] こうなれば良い: どちらもタップできない
5. すること: 結果を待つ
   - [ ] こうなれば良い: 150 秒以内に, 「推論の結果」に「確からしさの高い種類」と「結論」が表示される. 種類は上位 5 つまで表示される
6. すること: 「ギャラリーから選ぶ」で別の写真を 1 枚選ぶ
   - [ ] こうなれば良い: 手順 3 から 5 と同じように結果が表示される
7. すること: 縦に撮った写真 (人や建物など, 向きで結果が変わるもの) を「写真を撮る」で撮る
   - [ ] こうなれば良い: 向きが正しく送られ, ML-Studio の推論の段階で同じ写真を推論したときと同じ結果になる
8. すること: 縦の写真をギャラリーからも選ぶ
   - [ ] こうなれば良い: 手順 7 と同じ結果になる
9. すること: 大きな写真 (5000 万画素ほど) をギャラリーから選ぶ
    - [ ] こうなれば良い: 縮小して送信でき, 結果が表示される (「写真を縮小しても大きすぎて送れません。…」が表示されない)
10. すること: 画像の推論パッケージに切り替え, 写真を 1 枚送る
    - [ ] こうなれば良い: 結果が表示される
11. すること: 写真のタブの「履歴」を見る
    - [ ] こうなれば良い: ここまでの推論の数だけ履歴が並ぶ
12. すること: 履歴の 1 件をタップする
    - [ ] こうなれば良い: 「履歴の詳細」が開き, 縮小画像と結果が表示される
13. すること: 「履歴の詳細」の「共有する」をタップし, 共有シートで「メッセージ」や「メモ」など文を受けるアプリを選ぶ
    - [ ] こうなれば良い: 共有シートが開き, 送った先に, 推論パッケージの名前, 問題, 推論した時刻, 確からしさの高い種類 (上位 3 つまで, 百分率), 結論の文だけが届く. 写真と小さな写真, 識別子は付かない
14. すること: 履歴の詳細を閉じ, 写真のタブの「推論の結果」のカードの「共有する」をタップして, 同じように共有する (結果のカードが表示されていないときは, 写真を 1 枚送ってから行う)
    - [ ] こうなれば良い: 手順 13 と同じ形の文が届き, 推論した時刻は履歴の詳細と同じ. TalkBack をオンにしているときは「〈パッケージの名前〉 の結果を共有する」と読まれる
15. すること: 「この履歴を消す」をタップする
    - [ ] こうなれば良い: その 1 件だけが消える
16. すること: 推論を繰り返して, 履歴を 11 件以上にする
    - [ ] こうなれば良い: 履歴の下に「もっと見る (残り N 件)」が表示される
17. すること: 「もっと見る」をタップする
    - [ ] こうなれば良い: 続きの履歴が表示される
18. すること: 「この問題の履歴を全て消す」をタップし, ダイアログで「全て消す」をタップする
    - [ ] こうなれば良い: 履歴が全て消える
19. すること: 推論をもう 1 回行う (後の手順で使う)
    - [ ] こうなれば良い: 履歴が 1 件できる
20. すること: (任意. 大きなモデルなど, 推論が 150 秒を超えるパッケージがあるときだけ) そのパッケージで写真を送る
    - [ ] こうなれば良い: 150 秒を超えると「推論が時間内に終わりませんでした。…」が表示され, 「もう一度送る」で再送できる
21. すること: 「ML-Studio との接続」の画面で「接続先を削除」をタップして確認のダイアログで「削除する」をタップし, Enter で QR コードを再表示して読み取り, 写真のタブを開く
    - [ ] こうなれば良い: 履歴が消えている
22. すること: 「ギャラリーから選ぶ」で写真を 3 枚選ぶ
    - [ ] こうなれば良い: 「3 枚中 1 枚目を推論しています…」から「3 枚中 3 枚目」へ 1 枚ずつ進む
23. すること: 送信が終わるのを待つ
    - [ ] こうなれば良い: 「3 枚のうち 3 枚の推論が成功しました」が表示される
24. すること: 「写真ごとの結果」を見る
    - [ ] こうなれば良い: 3 行が選んだ順に並び, 各行に小さな写真と, 最も確からしい種類と百分率が表示される
25. すること: 結果の 1 行をタップする
    - [ ] こうなれば良い: 「1 枚目の結果」が開き, 縮小画像, 確からしさの高い種類, 結論が表示される
26. すること: そのダイアログの「共有する」をタップする
    - [ ] こうなれば良い: 1 枚分の文だけが届く. 履歴にも 3 件増えている
27. すること: ギャラリーの選び方の画面で, 11 枚以上選ぶ
    - [ ] こうなれば良い: 10 枚を超えて選べない (機種により, 選べない旨が表示されるか, 11 枚目をタップしても選択が増えない)
28. すること: 5 枚以上を選んで送り, 2 枚目の途中で「やめる」をタップする
    - [ ] こうなれば良い: 「途中でやめました。…」が表示され, 結果が得られた写真の行が残る. 「3 枚目から後は送っていません。…」と, 送っていない写真の行が表示される
29. すること: 続けて写真を選ぶ
    - [ ] こうなれば良い: 前の一覧が消えて, 新しい一覧になる. 前の結果は履歴に残っている
30. すること: Pixel 8 を横向きにして, 結果の一覧が表示されている写真のタブを見る
    - [ ] こうなれば良い: 写真のタブは 1 列のまま縦に流れ, 一覧の行が切れたり重なったりせず, 最後の行までスクロールして見られる
31. すること: 履歴に, 2 つのパッケージで推論した結果と, 最も確からしい種類が 2 つ以上になる結果を用意する (足りなければ, パッケージを切り替えて写真を送る). 写真のタブの「履歴」の上を見る
    - [ ] こうなれば良い: 「履歴の絞り込み: 推論パッケージ」と「履歴の絞り込み: 最も確からしい種類」の見出しのチップが並ぶ. どれも選ばれていない
32. すること: 「推論パッケージ」のチップを 1 つタップする
    - [ ] こうなれば良い: チップが選んだ表示になり, そのパッケージの履歴だけが並ぶ. 「N 件のうち M 件を表示しています」が表示される. 11 件以上残るときは, 「もっと見る」に絞り込んだ後の残りの件数が表示され, タップすると続きが表示される
33. すること: 条件に合う履歴が無い組み合わせにする (パッケージと種類のチップを, 重ならないものにする)
    - [ ] こうなれば良い: 「条件に合う履歴はありません。」と「絞り込みを外す」が表示される. タップすると全ての履歴に戻る
34. すること: 絞り込んだまま Pixel 8 を横向きにし, 続けて「この問題の履歴を全て消す」をタップする
    - [ ] こうなれば良い: 横向きでも絞り込みが残っている. 確認のダイアログに「絞り込みに関係なく」と表示され, 件数は絞り込む前の全ての件数になる. 「やめる」をタップすると何も消えない
35. すること: 「問題」のタブで別の問題を選び, 写真のタブを開く
    - [ ] こうなれば良い: 絞り込みは外れている

読めない写真を混ぜたときの 1 枚の失敗と, 429 で止まる流れは, 端末では再現できないので, 画面のテストと単体テストで確認しています.

### 自動テストで確認する

次の確認は, エミュレータで `studio-e2e` が行います. 手順の番号は, この章の手順に合わせています. 端末の手順から外した確認には, 番号を付けていません. 画像の分類のパッケージは学習しないので, 結果の種類と確率に意味はありません. 結果が返ることと, ML-Studio の API (推論の段階) の結果と一致することだけを確認します.
システムの写真の選択画面は開きません. 写真のファイルをテストが直接渡すので, 手順 6 の選択画面の動きは端末で確認します.

- 手順 1 (カメラの許可が無いときの案内. studio-e2e ではなく, ML-Studio を使わない画面のテスト): 本物の写真のタブで「写真を撮る」をタップする. テストが許可のダイアログの代わりに「断った」を返すと, 「カメラを使う許可がありません。…」と「設定を開く」が表示され, カメラのアプリは開かない. システムの許可のダイアログの見た目と, 「設定を開く」で端末の設定が開くことは確認していない: `PhotoCameraDeniedTest` の `showsGuidanceWhenCameraPermissionIsDenied`
- 手順 5 (結果が表示される部分と 150 秒以内): 写真 1 枚で「推論の結果」に「確からしさの高い種類」と「結論」が表示される. 送ってから結果が表示されるまでが 150 秒以内であることも確認する. 画像の分類のパッケージの種類は 2 つなので, 上位 5 つまで表示されることは確認できない. エラーのメッセージが表示されたら, テストが失敗する: `StudioE2ETest` の `walksFourTabsAgainstRealStudio`
- 手順 3 の表示と手順 4 (既製のモデルの推論パッケージ): 既製のモデル (torchvision の resnet18) の推論パッケージを持つ問題を選び, ギャラリーの結果として写真を 1 枚渡す. 写真を開くところで待たせて「写真を縮小しています…」を表示させ, ML-Studio を一時停止して「推論しています。数十秒かかることがあります…」を表示させる. どちらの間も「写真を撮る」と「ギャラリーから選ぶ」が無効になる. カメラで撮ること (手順 3 の撮影) は端末で確認する: 同上
- 手順 5 (既製のモデルの結果と 150 秒以内): 再開してから結果が表示されるまでが 150 秒以内 (縮小と一時停止の時間は含まない) で, 「推論の結果」の種類が 5 つ (上位 5 つ) と「結論」が表示される. 種類とパーセントが, ML-Studio の API (推論の段階) の結果と同じ (差は 3 ポイント以内). 重みは取得元からダウンロードし, CI ではキャッシュする: 同上
- 手順 6 (別の写真): 大きな写真を送って, もう 1 回結果が表示される: 同上
- 手順 8 (縦の写真をギャラリーから選ぶ): EXIF の向きを持つ縦の写真を送り, 種類とパーセントが, 向きどおりにピクセルを回転した写真を ML-Studio の API (推論の段階) で推論した結果と同じ (差は 3 ポイント以内. アプリは縮小して JPEG にして送るため). 回転していない写真の結果とは 10 ポイント以上違うことも確認する. カメラで撮る手順 7 と, 実際のギャラリーの選択画面は端末で確認する: 同上
- 手順 9 (大きな写真): 4000x3000 の JPEG を送って結果が表示される: 同上
- 手順 10 (画像のパッケージ): 画像の分類のパッケージが一覧に表示され, 結果が表示される. 既製のモデルのパッケージは端末で確認する: 同上
- 手順 11 (履歴): 結果が得られるたびに, 履歴の行が 1 件ずつ増える. 3 枚の一括の後は 3 件増える: 同上
- 手順 22 (3 枚の一括の進捗): 「3 枚中 1 枚目を推論しています…」が表示される. ML-Studio を一時停止して 1 枚目で止めてから再開し, 「3 枚中 2 枚目を推論しています…」「3 枚中 3 枚目を推論しています…」へ進むことも確認する. 2 枚目と 3 枚目は, アプリが写真を開くところで止め (テスト用 APK に入れた `GatedPhotoProvider`), 表示を確認してから再開する: 同上
- 手順 23 (3 枚の一括の終わり): 「3 枚のうち 3 枚の推論が成功しました」が表示される. EXIF の向きを持つ写真を 1 枚含む: 同上
- 手順 24 (写真ごとの結果): 「写真ごとの結果」に 3 行が並ぶ. 行の並ぶ順と, 行に表示される小さな写真は確認していない: 同上
- 手順 26 (履歴の件数): 3 枚の一括の後に履歴が 3 件増える: 同上
- 送っている間にボタンが無効になること (端末の手順から外した): 上の一時停止の間に, 「写真を撮る」と「ギャラリーから選ぶ」が無効になる: 同上
- ML-Studio を停止して一括を送ったとき (端末の手順から外した): ML-Studio を停止してから 3 枚を選ぶ. 「続けられないため、途中で止めました」と「3 枚のうち 0 枚の推論が成功しています」と「写真を選び直してください」が表示され, 1 枚目と 2 枚目の行に理由, 3 枚目の行に「送っていません」が表示される. 1 枚目が成功した後の 2 回のエラーで止まる流れ (送信の途中の停止) は, 推論が速く, タイミングを合わせられないため手動では確認していない. studio-e2e が, 2 枚目を待たせて ML-Studio を強制停止して確認している: 同上
- ML-Studio の API (推論の段階) の結果との比較 (端末の手順から外した): 手順 5 の写真を, ML-Studio の API (推論の段階) でも推論し, 種類とパーセントを比べる. 結論の文は比べていないので, 端末で確認する: 同上
- パッケージが無い問題: 「この問題に写真を受け付ける推論パッケージがありません」が表示される: 同上

## 6. 学習の終わりの通知

接続した状態から始めます. 接続した直後と, 通知をオンに戻した直後の最初の確認では, 基準の時刻を保存するだけです. それより前に終わった学習は通知しません. 学習を終わらせる前に, 最初の確認が済むまで, 確認の間隔の 2 倍 (既定の「15 分」では 30 分) 待ちます. 確認は間隔の中のどこで動くか決まっていないので, 続く 2 回の確認の間は最長で間隔の約 2 倍になります. 通知は, 学習を終わらせてから, 確認の間隔の 2 倍 (既定の「15 分」では最長 30 分ほど) 以内に表示されます. スマホの省電力などで, さらに遅れることがあります. Mac の ML-Studio の画面を開いていなくても同じです. ただし, 学習が動いている間とアプリを開いている間は約 1 分ごとに確認するので, 通知は学習が終わってから 1 分ほどで表示されます (手順 14 と 15).

1. すること: 学習を動かしている間に, 学習のタブを開く (通知を許可していない状態で)
   - 案内は 1 度出ると, 求め終えたことを保存する. 4 章で学習のタブを開いて案内が出た後なら, 先にアプリのデータを消して接続し直す
   - [ ] こうなれば良い: 実行中の学習のカードの下に「許可すると、学習が終わったときに通知します。」と「通知を許可する」「今はしない」が表示される
2. すること: 「通知を許可する」をタップする
   - [ ] こうなれば良い: 許可のダイアログが表示される
3. すること: 許可のダイアログで許可しない
   - [ ] こうなれば良い: 「通知は許可されていません。後から許可するときは、右上の歯車のボタンで設定を開き、「通知を許可する」を押してください。」と「閉じる」が表示される
4. すること: 右上の歯車のボタンで設定を開き, 「通知を許可する」をタップする. 許可のダイアログで許可する
   - [ ] こうなれば良い: 設定の画面の許可の案内が消える
5. すること: 学習のタブに戻り, アプリを開き直す
   - [ ] こうなれば良い: 学習のタブに通知の案内が表示されない
6. すること: 手順 1 の学習を止める. その後, 最初の確認が済むまで 30 分待つ. アプリは閉じる
   - [ ] こうなれば良い: 待っている間に, 止めた学習のほかの通知は表示されない (止めた学習の通知は表示されても良い)
7. すること: Tailscale をオフにし, 学習を 1 本完了させる. 20 分待ってから, Tailscale をオンに戻す
    - [ ] こうなれば良い: オフの間は通知が表示されない
    - [ ] こうなれば良い: オンに戻してから 30 分以内に, オフの間に終わった学習の通知が表示される
8. すること: 時間帯の間に WorkManager の確認が動くのを待つ
    - 「確認の間隔」を「15 分」にしておく
    - 「通知しない時間帯を使う」をオンにし, 開始時刻を今の時刻の 5 分前, 終了時刻を 20 分後にする
    - 学習を 1 本完了させ, 時間帯の間に WorkManager の確認が 1 回以上動くまで待つ
    - 待った後で, 「通知しない時間帯を使う」をオフに戻す
    - [ ] こうなれば良い: 時間帯の間は通知が表示されず, ウィジェットとタイルは更新される (オフに戻した後に, 時間帯の間に終わった学習の通知が表示されても良い)
9. すること: 設定の画面で「新しい結果を通知する」を見る
    - [ ] こうなれば良い: オンになっていて, 「学習の警告を通知する」の下に並ぶ
10. すること: アプリを閉じて, Mac の ML-Studio で推論を 1 件実行し, 結果を 1 件増やす. 接続してから 30 分以上たっていること
    - [ ] こうなれば良い: 確認の間隔の 2 倍以内に, 「新しい結果があります。」の通知が 1 件表示される. 本文は「問題: 〈問題の名前〉」になる
    - [ ] こうなれば良い: 今まであった結果の通知は表示されない
11. すること: その通知をタップする
    - [ ] こうなれば良い: 結果のタブが開き, 増えた結果の詳細が表示される
    - [ ] こうなれば良い: 戻ると, 結果の一覧に戻る
12. すること: 「新しい結果を通知する」をオフにして, 結果をもう 1 件増やす. 確認の間隔の 2 倍待つ
    - [ ] こうなれば良い: 通知が表示されない
13. すること: 「新しい結果を通知する」をオンに戻して, 確認の間隔の 2 倍待つ
    - [ ] こうなれば良い: オフの間に増えた結果の通知は表示されない
14. すること: アプリを開いたまま, Mac で学習を 1 本完了させる
    - [ ] こうなれば良い: 学習が終わってから 1 分ほどで「学習が終わりました。」の通知が表示される
15. すること: Mac で学習を開始し, 学習が始まったことを学習のタブで確かめてからアプリを閉じる. スマホは画面を点けたまま置き, 学習が終わるのを待つ
    - [ ] こうなれば良い: 学習が終わってから 1 分ほどで通知が表示される (画面を消して置いた場合は, 省電力のために数分から十数分ほど遅れても良い)

### 自動テストで確認する

次の確認は, エミュレータの自動テストで行います. 実機では確認しません.
通知の権限ダイアログ, ロック画面での見え方, WorkManager の実行間隔は, この章の手順で確認します.
Tailscale を実際にオフにしたときの動きも, この章の手順 7 で確認します.

- 完了, 中断, 失敗の 3 つの通知が表示され, タイトルに問題の名前が付くこと: `TrainingNotificationTest` の `showsTitleAndProblemNameForEachFinishedKind`
- 同じ学習の通知が重ならないこと: `TrainingNotificationTest` の `samePollTwiceDoesNotStackNotifications`
- 約 1 分ごとの確認を, アプリが前面にある間と学習が動いている間だけ続けること. 約 1 分ごとの確認は学習の警告を読まず, 新しい結果は完了の後だけ読むこと: `TrainingEventsPollerTest` の `checksSoonWhileForegroundOrTrainingRuns`, `fastPollReadsOnlyEventsWhenNothingCompleted`, `fastPollReadsResultsAfterCompletion`, `fastPollReadsResultsWhenAsked`, `fullPollReturnsRunningCount`
- 通知をタップすると、その問題とジョブを開くリクエストがアプリに届くこと: `TrainingNotificationTest` の `pressingTheNotificationOpensTrainingOfThatProblemAndJob`
- 接続できない間は通知が表示されず, 接続が戻ると表示されること (モックの ML-Studio が接続を拒否する): `TrainingNotificationTest` (エミュレータ) の `noNotificationWhileUnreachableAndShownAfterItReturns`, `TrainingEventsPollerTest` の `unreachableKeepsSince`, 時間切れのときは `timeoutKeepsSinceAndDoesNotNotify`
- 接続が戻ると, 切れている間に終わった学習の通知が, 1 件ずつ重複せずに表示されること: `TrainingNotificationTest` (エミュレータ) の `jobsFinishedWhileUnreachableAreAllShownOnceWhenItReturns`, `TrainingEventsPollerTest` の `jobsFinishedWhileUnreachableAreNotifiedOnceWhenItReturns`
- ML-Studio を再起動してトークンが変わっても (古いトークンは 401 になる), QR コードをもう一度読み取ると通知が表示されること. 401 になっていた間に終わった学習の通知も表示される: `TrainingNotificationTest` (エミュレータ) の `afterStudioRestartTokenChangesAndReconnectingShowsNotifications`. 接続の画面からもう一度読み取る経路は確認していない (`connectionStore.save` を直接呼ぶ)
- 401 の間は通知が表示されず, `since` が残ること: `TrainingEventsPollerTest` の `keepsSinceAndDoesNotNotifyOnFailures`
- 全体のスイッチをオフにすると定期の確認 (WorkManager) が止まり、オンに戻すと再び始まること: `SettingsViewModelTest` の `turningOffCancelsWorkAndSaves`、`turningOnSchedulesWithSavedInterval`
- オンに戻した後の最初の確認は時刻を保存するだけで, 通知は次の確認から表示されること: `TrainingNotificationTest` (エミュレータ) の `firstCheckAfterTurningOnOnlyRemembersTimeAndLaterChecksShow`, `SettingsViewModelTest` の `turningOnAgainResetsEventsSince`
- 確認の間隔を「30 分」にして「15 分」に戻すと, そのたびに確認が新しい間隔で再登録されること: `SettingsViewModelTest` の `intervalCanBeSetTo30MinutesAndBackTo15`. 画面の選択は `SettingsScreenTest` の `intervalChoicesAreListedAndSelectable`
- 完了、中断、失敗、学習の警告、新しい結果の 5 つのスイッチが、初期状態で全てオンになっていて、全体のスイッチより右にずれて並ぶこと: `SettingsScreenTest` の `kindSwitchesAreIndentedMoreThanMasterSwitch`、`kindSwitchesToggleIndependentlyAndReadState`
- オフにした種類の通知は表示されず, オンに戻しても後から表示されないこと: `TrainingNotificationTest` (エミュレータ) の `offKindIsNotShownAndNotShownLaterEither`
- 全ての種類をオフにすると通知が表示されないこと: `TrainingNotificationTest` (エミュレータ) の `allKindsOffShowsNothing`. 失敗だけオンにすると失敗の通知だけが表示されること: `onlyFailedOnShowsOnlyFailed`
- 全ての種類をオフにすると電池の補足が表示され, 1 つでもオンにすると消えること: `SettingsScreenTest` の `allKindsOffShowsBatteryNoteOnlyThen`
- 全体のスイッチをオフにすると種類のスイッチが操作できなくなり, 選んだ値は残ること: `SettingsScreenTest` の `kindSwitchesAreDisabledWhileNotificationsAreOff`
- 保存した種類のスイッチの状態を読み込み直せること: `TrainingNotificationTest` (エミュレータ) の `kindSwitchesCanBeReadBackFromStorage`, `SettingsViewModelTest` の `kindsSurviveANewStoreOnTheSameFileAndStayWhenNotificationsAreOff`
- 完了の通知に検証の loss の行が表示され, 広げると 2 行になること: `TrainingNotificationTest` (エミュレータ) の `completedShowsValidationLossLineAndExpandsToTwoLines`
- 検証の loss が無いときは学習の loss の行が表示されること: `TrainingNotificationTest` (エミュレータ) の `completedWithoutValidationShowsTrainLossLine`
- 中断の通知には loss の行が表示されないこと: `TrainingNotificationTest` (エミュレータ) の `stoppedShowsNoLossLine`
- 警告が発生したときに 1 回だけ通知し, 同じ警告をくり返さないこと: `TrainingEventsPollerTest` の `notifiesWarningOnceAndNotAgainForTheSameWarning`, `notifiesAgainWhenWarningReturnsAfterNoneOrChanges`
- 学習の警告をオフにすると通知せず、一覧も読まないこと: `TrainingEventsPollerTest` の `warningSwitchOffDoesNotReadTheListOrNotify`
- 「通知しない時間帯」の間は通知せず, 終わった後に通知すること: `TrainingEventsPollerTest` の `quietHoursSkipWarningsAndNotifyAfterwards`
- 「通知しない時間帯」の設定の画面で確認すること:
  - 初期状態ではオフで, 開始時刻と終了時刻の行が表示されないこと: `SettingsScreenTest` の `quietHoursAreOffByDefaultAndHideTimes`
  - オンにすると「23:00」「7:00」の行と「23:00 から 7:00 までは通知しません」の文が表示されること: `SettingsScreenTest` の `turningOnQuietHoursShowsTimesAndReadsThemAloud`
  - 行をタップすると時刻のダイアログが開き、数字の入力に切り替えられること: `SettingsScreenTest` の `pickingStartTimeOpensTimePickerAndSavesChoice`、`timePickerCanSwitchToNumberInputAndBack`
  - ダイアログで選んだ時刻が, 行と「22:30 から 7:00 までは通知しません」のような文に反映されること: `SettingsScreenTest` の `pickedTimeChangesRowAndRangeText`
  - 画面を回転したときと同じ、状態の保存と復元をしても、ダイアログと入力途中の時刻が残ること: `SettingsScreenTest` の `openTimePickerAndPartialInputSurviveRecreation`
  - 開始時刻と終了時刻が同じときは, 時間帯を使わないことを伝える文が表示されること: `SettingsScreenTest` の `sameStartAndEndShowsNoteInsteadOfRange`
  - オフに戻すと時刻の行が消えること: `SettingsScreenTest` の `turningOffQuietHoursHidesTimeRows`
- 時間帯 (23:00 から 7:00) の間は何回確認しても通知が表示されず, 7:00 になると, 時間帯の間に終わった学習の通知がまとめて表示されること: `TrainingNotificationTest` (エミュレータ) の `quietHoursShowNothingAndNotifyTogetherAfterTheyEnd`
- 時間帯の間に 12 件終わると、10 件は 1 件ずつ通知され、残りの 2 件は「ほか 2 件の学習が終わりました。」の 1 件にまとまること: `TrainingNotificationTest` (エミュレータ) の `manyFinishedDuringQuietHoursAreSummarizedAsOthers`
- 開始時刻と終了時刻が同じときは, 時間帯を使わずに通知が表示されること: `TrainingNotificationTest` (エミュレータ) の `sameStartAndEndMeansQuietHoursAreNotUsed`
- 開始時刻は時間帯に含まれ, 終了時刻は含まれないこと: `QuietHoursTest` の `startIsIncludedAndEndIsExcluded`
- 一覧の一部しか読めなかった回に、保存した警告を削除しないこと: `TrainingEventsPollerTest` の `truncatedListKeepsNotifiedWarningsOfJobsNotInTheList`、`partialListWithFailedProblemsKeepsNotifiedWarnings`
- 警告の処理で例外が発生しても, 完了通知の確認は続くこと: `TrainingEventsPollerTest` の `warningFailureDoesNotStopFinishedCheck`
- 古い ML-Studio (`warning` が無い) では何も表示されないこと: `TrainingEventsPollerTest` の `oldStudioWithoutWarningShowsNothing`, `TrainingWarningScreenTest` の `jobCardShowsNothingWithoutWarning`
- 一覧とジョブのカードに, アイコンと文で警告が表示され, 「警告: …」と読まれること: `TrainingWarningScreenTest` の `runningCardShowsNotFiniteWarningAndSpeaksIt`, `jobCardShowsWarning`
- 文字を最大にしても、警告のカードが崩れないこと: `LargeFontTest` の `jobCardsWithWarnings`、`trainingJobCardWithWarning`
- 実際の ML-Studio で, loss が NaN になる学習と loss が下がらない学習のジョブのカードに, 2 つの警告が表示されること. 警告が通知され, もう一度確認しても同じ警告は通知されないこと: `StudioE2ETest` の `walksFourTabsAgainstRealStudio`
- 新しい結果が 1 件増えたら通知が 1 件表示され, タイトルが「新しい結果があります。」, 本文が「問題: 〈名前〉」になること: `TrainingNotificationTest` (エミュレータ) の `newResultShowsTitleAndProblemName`
- 初回の確認では今ある結果を通知せず、同じ結果を 2 度通知しないこと: `TrainingNotificationTest` (エミュレータ) の `existingResultsAreNotNotifiedOnFirstCheckAndSameResultIsNotShownTwice`、`TrainingEventsPollerTest` の `firstCheckOnlyRemembersExistingResults`、`ResultAlertsTest` の `firstTimeNotifiesNothingAndRemembersEverything`
- 新しい結果だけを通知すること: `ResultAlertsTest` の `notifiesResultsThatWereNotSeen`、`TrainingEventsPollerTest` の `notifiesOnlyTheNewResultAndNotAgain`、`notifiesNewResultOfAnotherProblemWithItsName`、`sameResultIdInAnotherProblemIsANewResult`
- 新しい結果の確認が、問題の数によらず 2 回のリクエストで済むこと。`incomplete` の回は `since` を進めないこと。古い ML-Studio (404) では問題ごとの取得に戻ること。初回に過去の結果を通知しないこと: `TrainingEventsPollerTest` の `recentResultsNeedTwoRequestsNoMatterHowManyProblems`、`incompleteRoundDoesNotAdvanceSinceButStillNotifies`、`truncatedAndIncompleteRoundStillAdvancesSince`、`oldStudioWithoutRecentRouteFallsBackToPerProblemReadsAndKeepsSince`、`firstCheckWithoutSinceDoesNotNotifyPastResultsAndSetsTheBaseline`
- 一部の問題の結果を取得できなかった回に、同じ結果を何度も通知しないこと: `TrainingEventsPollerTest` の `partialReadAtFirstCheckDoesNotSetTheBaseline`、`partialReadKeepsSeenResultsAndDoesNotRepeat`、`resultsMissingForOneRoundAreNotNotifiedWhenTheyReturn`、`failingToReadAllProblemsKeepsTheSavedState`
- 新しい結果のスイッチをオフにすると通知せず、結果の一覧も取得しないこと。オンに戻しても、オフの間に増えた結果は通知しないこと: `TrainingNotificationTest` (エミュレータ) の `resultsSwitchOffShowsNothing`、`TrainingEventsPollerTest` の `resultsSwitchOffDoesNotReadResultsAndForgetsSeen`、`SettingsViewModelTest` の `turningOnResultsKindForgetsSeenResultsButTurningOffKeepsThem`
- 「通知しない時間帯」の間は通知せず, 終わった後に通知すること: `TrainingNotificationTest` (エミュレータ) の `resultNotificationWaitsForQuietHoursToEnd`, `TrainingEventsPollerTest` の `quietHoursSkipResultsAndNotifyAfterwards`
- 1 回に通知するのは 10 件までで、残りは次の確認で通知すること: `ResultAlertsTest` の `resultsBeyondTheLimitAreLeftForTheNextCheck`、`TrainingEventsPollerTest` の `resultsBeyondTheLimitAreNotifiedInTheNextCheck`
- 警告がオンで動いている学習が無い普段の状態でも、確認済みの結果の記録が消えず、新しい結果を通知すること: `TrainingEventsPollerTest` の `emptyRunningListDoesNotClearSeenResultsAndResultsAreNotified`、`TrainingNotificationTest` (エミュレータ) の `newResultShowsTitleAndProblemName`
- 確認済みの記録が上限を超えても、一覧に載っている結果を通知し直さないこと: `ResultAlertsTest` の `listedResultsAreKeptWhenOverTheCapSoTheyAreNotNotifiedAgain`、`listedResultsAreAllKeptEvenWhenTheyAloneExceedTheCap`
- 結果の通知の処理で例外が発生しても, 完了通知は表示され, 確認の時刻 (`since`) が進むこと: `TrainingEventsPollerTest` の `resultFailureDoesNotStopFinishedCheck`
- 接続先の ML-Studio を切り替えると、確認済みの結果の記録が消えること: `TrainingEventsPollerTest` の `switchingStudioForgetsSeenResults`
- 通知をタップすると、その問題と結果を開くリクエストがアプリに届くこと: `TrainingNotificationTest` (エミュレータ) の `pressingTheResultNotificationAsksToOpenThatResult`、`TrainingNotificationTest` (JVM) の `requestKeepsValidResultIdAndDropsBadOne`
- 通知をタップすると, 結果のタブでその結果の詳細が開くこと. 別の詳細を開いていても, 通知の結果に切り替わること. 一覧を取得した後に増えた結果も, 取得し直して開くこと: `NotificationOpensResultTest` の `opensDetailOfNotifiedResult`, `opensAnotherNotifiedResultWhileADetailIsOpen`, `opensOnlyTheResultsTabWhenTheResultIsMissing`. リクエストの置き方は `MainViewModelTest` の `openResultSelectsProblemAndKeepsRequestUntilConsumed`, `dropsRequestedResultWhenAnotherProblemIsSelected`
- 設定の「新しい結果を通知する」のスイッチが, 初期状態でオンで, タップすると他のスイッチを変えずに切り替わること: `SettingsScreenTest` の `kindSwitchesToggleIndependentlyAndReadState`, `resultsKindSwitchTurnsOffAndOnWithoutChangingOthers`
- 通知のジョブの曲線が開くこと: `NotificationOpensJobTest` の `opensCurveOfNotifiedJob`
- 別の問題を選んでいても、通知の問題に切り替わること: `NotificationOpensJobTest` の `opensCurveEvenWhenAnotherProblemIsSelected`
- 曲線を開いたまま画面を回転しても, 曲線が開いたままで別のジョブへ移らないこと: `NotificationRotationTest` の `curveStaysOpenAfterRecreateWithoutOpeningAnotherJob`

## 7. ホーム画面のウィジェット

接続した状態から始めます. この章の間は, 設定の「学習の終わりを通知する」をオフにしておきます.
ウィジェットの文, ボタン, タップしたときの動きは, 下の「自動テストで確認する」で確認しています. この章では, ランチャーに置く操作, 本物の ML-Studio での更新, 暗い表示だけを確認します.

1. すること: 問題のタブで, 準備の「学習の用意」の通りに 1 本動かしている問題を選ぶ
   - [ ] こうなれば良い: 上の帯に「問題: 〈名前〉」が表示される
2. すること: ホーム画面の空いている所を長押しして「ウィジェット」を開く
   - [ ] こうなれば良い: 「学習の進捗」と「選んでいる問題の学習の状態とエポックを表示します。…」が表示される
3. すること: 「学習の進捗」をホーム画面に置く
   - [ ] こうなれば良い: ホーム画面に置かれ, 「問題: 〈名前〉」と「実行中 12 / 20」のような文が, 動いている ML-Studio の状態どおりに表示される
4. すること: 何も触らずに待つ (通知はオフのまま)
   - [ ] こうなれば良い: ML-Studio に接続している間は, 置いてから 30 分以内に時刻とエポックが更新される
5. すること: Android 12 以降の端末を暗い表示にして, ウィジェットを長押しし, 横 2 マス × 縦 1 マスまで小さくする
   - [ ] こうなれば良い: 文字と背景の差が十分で, 読める
   - 見終わったら, ウィジェットの大きさを横 3 マス × 縦 2 マスに戻す (8 章で「更新」のボタンを使うため)

### 自動テストで確認する

次の確認は, エミュレータの自動テストで行います. 実機では確認しません.
`TrainingWidgetContentTest` が, Glance のテスト用の API で, 大きさと状態を変えながらウィジェットの文とボタンを読みます.

- 置いた直後に, 問題の名前, 状態とエポック, 更新の時刻, 「更新」のボタンが表示されること: `regularShowsProblemStatusUpdatedTimeAndRefreshButton`
- 「更新」のボタンが, タップすると `RefreshAction` が実行されるボタンで, 文字が「更新」であること: `refreshButtonRunsRefreshActionAndIsLabeledRefresh`. 更新の時刻の行が, 読み込んだ状態の時刻の文になること: `updatedTimeFollowsTheSnapshot`. タップして再読み込みする処理は `TrainingWidgetUpdaterTest`
- ウィジェットの本体をタップすると, MainActivity を開く Intent になり, 問題の ID と名前, 接続先の ID が extras に入っていること (固定の値で比べる): `regularBodyOpensTrainingOfThatProblem`, `smallBodyOpensTrainingOfThatProblem`. 接続していないときは extras が無いこと: `notConnectedShowsNoProblemAndAsksToConnect`
- ML-Studio を停止して読めなかったときに, 前の状態が残り「最新の状態は読み込めませんでした。」が表示されること: `staleReadKeepsPreviousStatusAndShowsNotice`
- 接続を削除した後に, 問題と状態が消えて「ML-Studio に接続していません。アプリで接続してください。」が表示されること: `notConnectedShowsNoProblemAndAsksToConnect`. 保存した問題を削除することは `TrainingWidgetUpdaterTest` の `forgetsProblemAndStateWhenConnectionIsCleared`
- 接続し直した後に, 選んだ問題の状態だけが表示されること: `reconnectedWidgetShowsOnlyTheNewProblem`
- 横 2 マス × 縦 1 マスでは, 状態の 1 行だけが表示され「更新」のボタンが表示されないこと, 小さくしてタップすると学習のタブを開くこと, 古い状態には「(古い)」が付くこと: `smallShowsOnlyOneStatusLineWithoutRefreshButton`, `smallBodyOpensTrainingOfThatProblem`, `smallMarksStaleStatus`
- 大きさを戻すと, 問題の名前と「更新」のボタンが戻ること: `backToRegularShowsAllPartsAgain`
- 接続先が切り替わるか削除されると, 保存済みの問題が自動で削除され, 同じ接続先のままなら残ること: `TrainingWidgetUpdaterTest` の `watchDeletesProblemWhenActiveConnectionIsSwitched`, `watchDeletesProblemWhenActiveConnectionIsRemoved`, `watchKeepsProblemWhenOnlyTokenChanges`, `watchDoesNotReloadWhenSameConnectionIsSavedAgain`. 実行中の 1 件と起動時の 1 回目の再読み込みは `watchDeletesRunningJobWhenConnectionIsSwitched`, `watchKeepsRunningJobWhenOnlyTokenChanges`, `watchDeletesProblemOfOtherStudioAtStart`. 接続先の変更を受けて再読み込みする処理 (`watchConnection`) を, ML-Studio を使わずに確認する
- 問題を選んでいないときに, 実行中の 1 本が問題の名前つきで表示されること: `noProblemShowsRunningJobWithItsProblemName`. 再読み込みの条件は `TrainingWidgetUpdaterTest` の `noProblemReadsRunningJobsAndKeepsNewest`
- 実行中の学習が 2 本あるときに「(ほか 1 件)」が表示され, 1 本に戻ると消えること: `otherRunningJobsAreShownAsOthersAndDisappearAfterwards`
- 問題を選んでいないときに実行中の学習をタップすると, Intent にその学習の ID も入ること: `runningJobBodyOpensTheCurveOfThatJob`. Intent を受けて曲線が開くことは `NotificationOpensJobTest`
- 読み上げの文が, 「12 / 20」の「/」を読まず, タップすると学習のタブが開くことを伝えること: `spokenTextReadsEpochWithoutSlashAndTellsWhatPressingDoes`

## 8. 暗い表示と TalkBack

6 章と 7 章を終えた後に行います. 設定の画面とウィジェットは, その章で使ったものをそのまま使います. 次の準備をしてください.

- [ ] 写真のタブで 1 回推論して, 履歴を作っておく (5 章の最後で履歴を消しているため)
- [ ] 設定の「ディスプレイ」でダークテーマをオンにする
- [ ] 設定の「ユーザー補助」で TalkBack をオンにする

1. すること: 問題のタブで, 状態 (済み, 古い, 実行中など) のラベルを見る
   - [ ] こうなれば良い: 状態ごとの色の違いが分かる
2. すること: 設定の画面とホーム画面のウィジェットを見る. 上の「学習の終わりを通知する」をオフにした状態でも見る. Android 12 以上の端末なので, 壁紙から作る色 (dynamic color) で見ることになる
   - [ ] こうなれば良い: 文字と背景の差が十分で, 白い背景のままの部品が無い. 上をオフにすると, 下の 5 つの項目が薄く表示されても文字が読める
3. すること: 系列の要約の「エポック 12 / 20」の「/」の読みを聞く
   - [ ] こうなれば良い: 「スラッシュ」などと読まれず, 自然に読まれる
4. すること: TalkBack で, ウィジェットに触れる (7 章のウィジェットは「実行中」が表示されている状態にする)
    - [ ] こうなれば良い: 「実行中 20 エポック中 12」のように読まれる
5. すること: ウィジェットの「更新」と本体に触れて, 読み上げを聞く
    - [ ] こうなれば良い: 「学習の状態を更新する」と「学習のタブを開く」と読まれる
6. すること: ウィジェットを横 2 マス × 縦 1 マスに小さくして, 触れて聞く
    - [ ] こうなれば良い: 問題の名前から読まれ, 状態と「学習のタブを開く」が続く
7. すること: 「学習を止める」をタップする
   - [ ] こうなれば良い: 学習が止まり, 「止めるよう要求しました」と表示される
8. すること: 暗い表示で, 写真のタブを開き, 履歴の絞り込みのチップを 1 つタップする
    - [ ] こうなれば良い: チップの文字が読める. 選んだチップにチェックのアイコンが表示される
9. すること: TalkBack をオンにしたまま, 問題, 学習, 結果, 写真の 4 つのタブと設定の画面で, 右にスワイプして 1 つずつ聞き進める. 学習のタブでは曲線の値を表示した状態でも行う. 写真のタブでは写真を 3 枚以上まとめて送った後の一覧でも行う
    - [ ] こうなれば良い: 上から下へ, 見出し, 説明, 操作の順に読み上げられる. 先に読み上げられるべき文が後に回ったり, 同じ文が続けて読み上げられたりしない. 画面ごとの順は, 次の「自動テストで確認する」に挙げたテストの期待値と同じ
10. すること: TalkBack をオフにし, ダークテーマをオフにする
    - [ ] こうなれば良い: 元の表示に戻る
11. すること: 設定の「ディスプレイ」で「フォントサイズ」を最大にし, ML-Mobile の問題, 学習, 結果, 写真の 4 つのタブ, 設定, ML-Studio との接続の画面を順に見る
    - [ ] こうなれば良い: 文が切れたり重なったりせず, 横にはみ出さない. 上の帯の「ML-Studio との接続」は名前の下の行に表示される. ボタンと選択肢を正しくタップできる
12. すること: フォントサイズを最大にしたまま, ホーム画面のウィジェットを見て, クイック設定のタイルを開く
    - [ ] こうなれば良い: ウィジェットの文が切れて意味が変わらない. タイルの名前と副題が読める
13. すること: フォントサイズを元に戻す
    - [ ] こうなれば良い: 元の表示に戻る

### 自動テストで確認する

次の確認は, エミュレータの画面テストとスクリーンショットのテストで行います. 実機では確認しません.
スクリーンショットのテストは, 保存した画像と比較します. 暗い背景での読みやすさは, 画像を人が見て確認します.
TalkBack を動かさず, TalkBack が読むセマンティクス (contentDescription, stateDescription, カスタムアクション, 役割と状態) を確認します.
読み上げの文は, アプリの関数を使わず固定の文字列と比べます. TalkBack が実際に読む速さや聞こえ方は, この章の手順で確認します.

- 曲線の説明が「loss の曲線のグラフ。横はエポック、縦は loss。」で始まり, 系列ごとの最新の値と最初の値が続くこと. 学習全体のエポック数が分かれば「エポック 12 / 20」の形になること: `CurveReadAloudTest` の `descriptionReadsLatestAndFirstValueOfEachSeries`
- 学習全体のエポック数が分からないときは「エポック 12」だけになること: `CurveReadAloudTest` の `descriptionOmitsTotalEpochsWhenUnknown`
- 系列のボタンで隠すと読み上げから消え, ボタンが「非表示」と読まれること. 最後の 1 系列は操作できず「表示中。最後の 1 つは非表示にできません。」と読まれること: `CurveReadAloudTest` の `hidingSeriesRemovesItsSummaryAndLastOneIsDisabledWithReason`. タップで切り替わることは `TrainingScreenTest` の `togglesSeriesButLastOneCannotBeHidden`
- 「拡大する」「後のエポックへ」「前のエポックへ」「全体を見る」で表示範囲の文が変わり, 変わったことが読み上げられること. 曲線の説明にも範囲が入ること. ジェスチャーを使わずに操作できること: `CurveReadAloudTest` の `zoomButtonsChangeRangeAndAnnounceItWithoutGestures`
- 曲線の操作の一覧に「前のエポックの値を読む」「次のエポックの値を読む」が並び, 実行すると値が 1 つのまとまりで表示されること. 両端で「最初のエポックです。」「最後のエポックです。」と読み上げられること: `CurveReadAloudTest` の `customActionsReadValueOfEachEpochAndAnnounceBothEnds`
- 問題, 学習, 結果, 写真の 4 つのタブの中身が, 暗い表示でも文字と背景の差が十分で, 白い背景のままの部品が無いこと: `ProblemsScreenshotTest`, `TrainingScreenshotTest`, `ResultsScreenshotTest`, `PhotoScreenshotTest` の `dark` (明るい表示は `light`). 画面の下のタブの並びは撮っていない
- ジョブのカードで, 状態の名前と文字が暗い表示でも読めること. 状態ごとにカードの色は変わらず, 名前の文字で見分ける: `TrainingScreenshotTest` の `dark` (実行中, 後の処理中, 完了) と `endedDark` (中断, 失敗)
- 曲線の値の表示で, 文字と背景の差が十分なこと. 隠したボタンが枠だけになり, 線の見本が薄くなること: `TrainingScreenshotTest` の `curveReadoutDark` (明るい表示は `curveReadoutLight`)
- 設定のスイッチ 7 つ (「学習の終わりを通知する」, 終わり方ごとの 5 つ, 時間帯の 1 つ) が, 全てスイッチとして読まれ, オンかオフの状態が付くこと: `SettingsReadAloudTest` の `everySwitchRowIsReadAsSwitchWithItsState`, `SettingsScreenTest` の `kindSwitchesToggleIndependentlyAndReadState`
- 「学習の終わりを通知する」をオフにすると, 終わり方ごとのスイッチが操作できなくなること: `SettingsScreenTest` の `kindSwitchesAreDisabledWhileNotificationsAreOff`
- スイッチの行の高さが 48dp 以上で, 行のどこをタップしても切り替わること: `SettingsScreenTest` の `switchRowIsAtLeast48dpTall`, `switchTogglesFromWholeRowAndReadsState`
- スイッチのオンとオフの部品どうしのコントラストが, 明るい表示と暗い表示のどちらでも 3 対 1 以上であること. 絞り込みのチップの文字と背景のコントラストが, 選んだチップと選ばないチップのどちらでも 4.5 対 1 以上であること: `ThemeColorContrastTest`
- Android 12 以上の実機は dynamic color (壁紙から作る色) を使う. その色のコントラストはテストで確認していないので, 手順の目視で確認する
- 学習のタブで, 読み込み中の文と読み込み失敗の文が, 状態が変わったときに 1 回ずつ読み上げられること: `TrainingAnnouncementTest` の `loadingAndProblemAreAnnouncedOnceEach`
- 更新してエポックが進んでも, 読み上げられないこと: `TrainingAnnouncementTest` の `epochProgressIsNotAnnounced`
- 状態が変わったときだけ, その状態の名前が 1 回読み上げられること: `TrainingAnnouncementTest` の `stateChangeIsAnnouncedOnceWithStateNameOnly`
- 警告のあるカードで, 状態名の次に「警告: loss が NaN になりました。」のようなメッセージが 1 回だけ読み上げられること. 対象はジョブのカード (選択中と, 最後に読めた一覧を含む) と, 実行中の学習のカード: `JobCardReadAloudTest` の `warningIsReadOnceRightAfterTheStateName`, `warningOfSelectedCardIsReadAfterTheStateNameAndSelectedIsNotRead`, `warningIsReadAfterTheStateNameInSnapshotCard`, `RunningJobCardReadAloudTest` の `warningIsReadOnceRightAfterTheStateNameOnlyInItsOwnCard`
- 学習を止めるよう要求した後に「止めるよう要求しました。エポックの区切りで止まります。」が 1 回だけ読み上げられること: `TrainingAnnouncementTest` の `stopRequestIsAnnouncedOnceFromAlwaysPresentContainer`
- 結果のタブのカードが「詳細を見る: 〈名前〉」と読まれること: `ResultsScreenTest` の `opensDetailWithResultIdFromEachCard`
- 結果の詳細の見出しが見出しとして読まれること: `ResultDetailScreenTest` の `showsEveryItemWithHeadings`
- 赤の判定で隠した結論のボタンが「承知の上で結論を見る: 〈名前〉」と読まれること: `ResultsScreenTest` の `readsHeldBriefAndButtonForScreenReader`, `ResultDetailScreenTest` の `hidesBriefForRedUntilAcknowledged`
- 設定の「確認の間隔」の見出しの次に, 4 つの選択肢が 1 つのグループとして並び, 選んでいる選択肢だけが選択済みになること: `SettingsReadAloudTest` の `intervalChoicesAreReadAsOneGroupWithSelectedChoice`
- 時間帯の始まりと終わりの行が「開始時刻、23 時 0 分。タップして選び直します」のように 1 つのボタンとして読まれること: `SettingsReadAloudTest` の `quietHoursSwitchAndTimeRowsAreReadWithRoles`
- 時刻を選ぶダイアログで「数字で入力する」に切り替えられること: `SettingsScreenTest` の `timePickerCanSwitchToNumberInputAndBack`
- 写真のタブの推論の結果で, 種類と百分率が「丸 87.3%」の 1 つの文で 1 回だけ読まれること: `PhotoReadAloudTest` の `predictionReadsEachClassAndPercentOnce`
- 写真の履歴の行が 1 つのボタンとして「時刻、推論パッケージの名前」と読まれ, 一覧の縮小画像は読まれないこと: `PhotoReadAloudTest` の `historyRowIsOneButtonAndThumbnailIsNotReadInList`
- 履歴の詳細の縮小画像が「推論した写真。最も確からしい種類は 〈名前〉。」と読まれること: `PhotoReadAloudTest` の `historyDetailReadsThumbnailAsPredictionSummary`
- 写真の一括送信で, 進捗が 1 枚ごとに 1 回だけ読み上げられ, 終わると結果の枚数が 1 回読み上げられること. 一覧は liveRegion に含まれないこと: `PhotoReadAloudTest` の `batchProgressIsAnnouncedOncePerPhotoAndListIsNotAnnounced`
- 一括送信の「やめる」と各行がボタンとして読まれること: `PhotoReadAloudTest` の `batchRowsAndCancelAreOperableButtons`
- 履歴の絞り込みの見出しが「履歴の絞り込み: 推論パッケージ」のように, パッケージを選ぶ部品の見出しと見分けられること: `PhotoReadAloudTest` の `filterGroupLabelsAreHeadingsDistinctFromBundleChoice`
- 履歴の絞り込みのチップに選択状態が付き, タップすると切り替わること: `PhotoReadAloudTest` の `filterChipsReadSelectedStateAndCountIsAnnouncedOnce`
- チップをタップすると「N 件のうち M 件を表示しています」が 1 回だけ読み上げられること: 同じ `filterChipsReadSelectedStateAndCountIsAnnouncedOnce`

実際の TalkBack での聞こえ方は, 上の手順 9 で確認します.

- 画面の文を読み上げる順に並べると, 期待どおりの並びになること (期待する並びは固定の文字列で書いてある). 対象は文と contentDescription と状態の説明で, スイッチのオン・オフと役割は含めない
  - 問題のタブ: `ReadingOrderTest` の `problemsTab`
  - 学習のタブ: `ReadingOrderTest` の `trainingTab`
  - 結果のタブ: `ReadingOrderTest` の `resultsTab`
  - 写真のタブ: `ReadingOrderTest` の `photoTab`
  - 設定の画面: `ReadingOrderTest` の `settings`
  - 曲線の値の表示: `ReadingOrderTest` の `curveValueReadout`
  - 写真の一括送信の一覧: `ReadingOrderTest` の `photoBatchList`
- 文字を最大にしても, 曲線の目盛りの文字が左と下の余白に収まって線に重ならないこと: `LargeFontCurveBatchBannerTest` の `tickLabelsFitInsideChartMargins`
- 文字を最大にしても, 開いた詳細の文が切れないこと. 段階の行の詳細は `LargeFontTest` の `problemsAndStageDetail`, 結果の詳細は `resultDetailGreen` と `resultDetailRedBeforeAndAfterAcknowledge`

## 9. 家の外から Tailscale を経由して使う

[README](../README.md) の「家の外から使う」の手順 1 から 5 で用意し, 家の中で接続した状態から始めます. Mac は家で動かしたままにします (スリープさせない).

- [ ] Mac と Pixel 8 の Tailscale が同じアカウントで, MagicDNS が有効になっている
- [ ] ML-Studio を `--host` に Tailscale の IP, `--mobile-host` に `.ts.net` の名前を渡して起動し, QR コードを読み取って接続している
- [ ] 「ML-Studio との接続」の画面で, 接続先が `http://<名前>.ts.net:<ポート>` の形になっている

1. すること: Pixel 8 を家の Wi-Fi から切断し, モバイル回線か別の Wi-Fi に接続する. Pixel 8 の Tailscale が接続していることを確認する
   - [ ] こうなれば良い: Pixel 8 が家のネットワークの外 (モバイル回線) にあり, Tailscale が接続している
2. すること: 問題のタブを下にスワイプして再読み込みする
   - [ ] こうなれば良い: 一覧と進捗が表示される
3. すること: 学習, 結果のタブを順に開く
   - [ ] こうなれば良い: 家の中と同じように表示される
4. すること: 写真のタブで, 写真を 1 枚送って推論する
   - [ ] こうなれば良い: 150 秒以内に結果が表示される
5. すること: 学習を 1 本完了させる (通知は 6 章の通りにオンに戻しておく)
   - [ ] こうなれば良い: 完了させてから 30 分以内に, 外でも通知が表示される
6. すること: ウィジェットの「更新」をタップする
   - [ ] こうなれば良い: 外でも時刻が更新される
7. すること: 外で Tailscale をオフにし, 問題のタブを再読み込みする
   - [ ] こうなれば良い: 「ML-Studio に接続できません。…」が表示される. 前に読めた一覧があれば, 「<時刻> の時点の一覧です」の帯と一緒に表示される (13 章)
8. すること: Tailscale をオンに戻して再読み込みする
   - [ ] こうなれば良い: 一覧が戻る

## 10. 署名した Release の APK をインストールする

署名の鍵と最初のタグを用意した後に行います. 途中でアプリのデータが消えるので, 最後に行ってください.

- [ ] GitHub の Releases に, 署名した APK (`ML-Mobile-v主.副.修.apk`) と SHA-256 の値 (`.sha256`) がアップロードされている

1. すること: debug ビルドをアンインストールする (`adb uninstall io.github.victor_von_pooh.mlmobile`)
   - [ ] こうなれば良い: ML-Mobile が端末から無くなる (署名が違うので, アンインストールせずに上書きではインストールできない)
2. すること: Mac で APK と `.sha256` をダウンロードし, 同じフォルダで `shasum -a 256 -c ML-Mobile-v主.副.修.apk.sha256` を実行する
   - [ ] こうなれば良い: `OK` と表示される
3. すること: Mac から `adb install ML-Mobile-v主.副.修.apk` でインストールする
   - [ ] こうなれば良い: `Success` と表示され, アプリの一覧に ML-Mobile が表示される
4. すること: ML-Mobile を開き, Enter で QR コードを再表示して読み取る
   - [ ] こうなれば良い: 接続でき, 問題のタブの一覧が表示される
5. すること: アプリを終了して開き直す
   - [ ] こうなれば良い: 接続したままで, 一覧が表示される
6. すること: Pixel 8 を再起動し, 画面ロックを解除して ML-Mobile を開く
   - [ ] こうなれば良い: 接続したままで, 一覧が表示される

Pixel のブラウザーで APK をインストールするときは, ダウンロードした APK と `.sha256` を Pixel 8 のファイルのアプリで開いて値を比較し (または Mac にコピーして手順 2 を行い), 「提供元不明のアプリ」を許可してインストールします.

## 11. アプリのアイコンのショートカット

接続した状態から始めます.

1. すること: ホーム画面で ML-Mobile のアイコンを長押しする
   - [ ] こうなれば良い: 「学習」と「写真」の 2 つが, 色の丸の中に白のアイコンで表示される

### 自動テストで確認する

次の項目は自動テストで確認するので, 実機では確認しません. ランチャーの長押しメニューの見た目は, 上の手順で確認します.

- 長押しメニューに「学習」と「写真」が登録され, 長い名前が「学習の進捗を見る」「写真で推論する」になること (TalkBack が読む名前): `ShortcutIntentTest` の `manifestDeclaresShortcutForEachTarget`
- 「学習」をタップすると学習のタブが, 「写真」をタップすると写真のタブが開くこと: `ShortcutIntentTest` の `postsTargetForEachShortcut`, `MainScreenTest` の `opensTabsForShortcutRequests`
- 開いたタブに, 選んでいた問題名が「問題: 〈名前〉」で表示されること: `MainScreenTest` の `shortcutTabsShowSelectedProblemName`
- アプリを開いたままタップしても, 新しい Intent が開いている画面に届くこと: `ShortcutIntentTest` の `shortcutWhileAppIsOpenPostsNewTarget`, `TrainingTileIntentTest` の `mainActivityIsSingleTopSoOpenAppReceivesNewIntent`
- アプリを開いたままタップしても, 選んでいる問題は変わらないこと: `MainScreenTest` の `keepsSelectedProblemForShortcutEvenIfRemembered`
- アプリを終了した後にタップすると, 選んでいた問題が戻ること: `MainScreenTest` の `restoresRememberedProblemForShortcutWhenNoneSelected`, `ShortcutTargetTest` の `restoresRememberedProblemOfSameConnection`
- 別の ML-Studio に接続を切り替えた後は, 前の ML-Studio の問題が戻らないこと: `ShortcutTargetTest` の `doesNotRestoreProblemOfOtherConnectionOrWithoutConnection`, `MultipleStudiosTest` の `shortcutDoesNotRestoreAProblemOfThePreviousStudioAfterSwitching`
- 接続を切り替えると, 保留中のリクエストが捨てられること: `ShortcutIntentTest` の `switchingStudioDropsHeldShortcutRequest`
- 接続を削除すると, 保留中のリクエストが捨てられること: `ShortcutIntentTest` の `forgettingConnectionDropsHeldShortcutRequest`
- 再接続した後は, 接続した後の画面が表示されてからリクエストを受けてタブが開くこと: `MainScreenTest` の `opensTabsForShortcutRequests`
- Intent の action だけを見て, 外から載せた問題の ID は読まないこと: `ShortcutIntentTest` の `shortcutDoesNotCarryProblemFromExtras`

## 12. 複数の ML-Studio

Mac を 2 台 (または 1 台の Mac の 2 つの ML-Studio. 宛先が違うこと) 用意し, どちらも `--mobile` で起動して, QR コードを表示できるようにします. 1 台目に接続した状態から始めます. 1 台目で問題を選び, ウィジェットを置いておきます.

1. すること: 「新しい ML-Studio を追加」をタップし, 2 台目の QR コードを読み取る
   - [ ] こうなれば良い: カメラが開く. 読み取ると 2 台目に接続し, 「接続しました」と 2 台目の名前が表示される
2. すること: 1 台目の行の「切り替える」をタップし, 確認のダイアログで「切り替える」をタップする
   - [ ] こうなれば良い: 1 台目に接続すると問題のタブが開く. ホーム画面のウィジェットは, 切り替える前の ML-Studio の問題を表示しない (問題を選び直すまで問題の無い状態になる)
3. すること: 2 件保存した状態で設定の「切り替える」をタップし, 確認のダイアログで「切り替える」をタップした直後に, 画面を横向きにして縦に戻す
   - [ ] こうなれば良い: 画面が 2 重にならず, 新しい ML-Studio に接続して問題のタブが開く. 「切り替える」を続けてタップしても 1 回しか実行されない
4. すること: 切り替えた直後に, 最近使ったアプリの一覧からアプリを上にスワイプして強制終了し, 開き直す
   - [ ] こうなれば良い: 切り替えた先の ML-Studio に接続する (前の ML-Studio に戻らない). 設定の一覧は同じ並びで「今使っています」が切り替えた先に付く
5. すること: 前の ML-Studio で学習を終わらせて, 通知を表示させる (6 章の通り). 通知は消さずに残す
   - [ ] こうなれば良い: 通知が残っている
6. すること: 設定の「切り替える」で 2 台目へ切り替える
   - [ ] こうなれば良い: 2 台目に接続し, 問題のタブが開く
7. すること: 前の ML-Studio の通知をタップする
   - [ ] こうなれば良い: アプリが開くだけで, 選んでいる問題は変わらず, 学習のタブへも移らず, 曲線も開かない

### 自動テストで確認する

次の確認は, エミュレータで `studio-e2e` が `StudioMultiE2ETest` で行います. 2 台の ML-Studio (別のポートと別のデータのディレクトリ) を起動します. 実際の接続コードの交換で追加します. QR コードをカメラで読み取るところは, 読み取った後の処理に直接渡します.

- 接続先の表示: 1 台だけのときは「今使っています」が付き, 「切り替える」は表示されず, 「新しい ML-Studio を追加」が表示される. 行には名前と宛先が表示される
- 追加: 2 台目を追加すると, 2 台目が先頭で「今使っています」, 1 台目が 2 行目で「切り替える」が付く
- 切り替え: ダイアログで「やめる」をタップしても何も変わらない. 「切り替える」をタップすると, もう一方の ML-Studio に接続し, 問題の一覧が入れ替わる. 選んでいた問題は消える
- 削除: 今使っていない方の削除は, ダイアログに名前と宛先が表示され, 「やめる」で何も消えず, 「削除する」で消える. 今使っている方を削除すると, もう一方に切り替わる. 最後の 1 件を削除すると, 接続の画面に戻って「QR コードを読み取る」が表示される
- 同じ宛先の上書き: 同じ ML-Studio の QR コードをもう一度読み取っても, 一覧の件数は増えない
- 切り替えた後の写真の履歴: 推論の代わりに履歴の保存先へ 1 件追加し, 切り替えると保存先が空になることを確認する (推論そのものは 5 章の `studio-e2e` が確認する)
- 切り替えた後のショートカット: 「学習」のショートカットで学習のタブが開き, 前の ML-Studio で選んでいた問題は表示されない
- 5 件の上限: 同じ ML-Studio を別の名前で追加して 5 件にする. 設定の「新しい ML-Studio を追加」の代わりに「保存できるのは 5 件までです。…」が表示される. 6 件目を読み取ると上限のエラーになり, 保存済みの接続先は変わらない
- 接続の画面の「接続先を削除」: 今使っている ML-Studio に接続できない (名前解決を失敗させる) とき, 削除すると「何も無い」状態にならず, もう一方に接続して案内が表示され, 問題のタブが開く
- 接続の画面を開いたままショートカットを使っても, 接続の画面のままになる
- 「接続先を削除」の後は問題のタブのままで, ショートカットの学習のタブへは移らない
- 切り替えた直後の Activity の再作成: 画面の回転と同じ再作成をしても, 保存済みの接続先は 5 件のままで, 今使っているのは 1 件だけになる (回転で画面が 2 重にならないこと, 「切り替える」の連続のタップは, 上の手順で確認する)
- 切り替えた後のウィジェットと通知 (`widgetAndNotificationsFollowTheActiveStudioAfterSwitching`): 次の確認を, ホーム画面と通知シェードを使わずに行う. A の学習は, `studio-e2e-server.py` の `/train` で実際に完了させる
  - 切り替える前に完了した学習は通知されない
  - 今使っていない ML-Studio の学習が完了しても, 通知は表示されない
  - ウィジェットの内容は, 切り替える前は A の問題の名前になる
  - 切り替えると, A の問題はウィジェットから消える
  - B の問題を選ぶと, ウィジェットに B の問題の名前が表示される
  - 切り替えても, A の通知は消えずに残る
  - A の通知の PendingIntent を送ると, アプリが保存した開く要求に A の接続先のキーが含まれる
  - その要求を B に接続したテスト側の画面に手動で渡すと, 画面は要求を使わずに削除する. 問題の選択は変わらず, 学習のタブも開かない
  - 実際の Activity が要求を保存する部分と, 実際の画面が要求を削除する部分は, 1 つの流れでは確認しない
- 確認していない内容: 実際の回転と強制終了, ホーム画面に置いたウィジェットが実際に更新されること, 通知シェードでのタップ (上の手順 2 から 7 で確認する. ホーム画面と通知シェードは, エミュレータで安定して確認できない)

## 13. 接続できないときの最後に読めた一覧

3 章と 4 章を終えた状態から始めます. 学習のジョブがある問題を選んでおきます.
帯と保存した一覧は, まだ 1 度も読めていないタブを, 接続できない状態で初めて開いたときだけ表示されます.
1 度読めたタブでは, 前の一覧が残り, エラーが追加されます (帯は付きません).
ネットワークのエラーでは, 自動の再読み込みが 2 秒, 4 秒, 8 秒の間隔で最大 3 回動き, その間はエラーの文と読み込み中の表示が一緒に出ます. 手順の確認は, 読み込み中の表示が消えてから行います.

1. すること: 学習のタブと結果のタブを 1 度ずつ開き, 一覧が表示されるのを待つ
   - [ ] こうなれば良い: どちらにも一覧が表示される. 帯は表示されない
2. すること: アプリを最近使ったアプリの一覧から上にスワイプして終了し, 開き直して, 問題のタブで学習のジョブがある問題を選ぶ (学習と結果のタブはまだ開かない. アプリを終了すると選択が解除されるので, 問題を選び直す)
   - [ ] こうなれば良い: 問題の一覧が表示される
3. すること: Pixel 8 の Tailscale をオフにする (Mac は動かしたままにする)
   - [ ] こうなれば良い: Tailscale が接続していない表示になる
4. すること: 問題のタブを下にスワイプして再読み込みする
   - [ ] こうなれば良い: 「ML-Studio に接続できません。…」の文と「再読み込み」の下に, 前に読めた問題のカードが残る. 帯は表示されない
5. すること: 学習のタブを初めて開く
   - [ ] こうなれば良い: エラーの文の下に, 「<時刻> の時点の一覧です。ML-Studio に接続すると更新されます」の帯と, 保存した実行中のジョブのカードが表示される. 帯に「接続するまで「学習を止める」は使えません。」が付き, 「学習を止める」は表示されない. 時刻は手順 1 で一覧が表示された頃になっている
6. すること: 結果のタブを初めて開く
   - [ ] こうなれば良い: 帯と保存した結果のカードが表示される. 帯に「接続するまで結果の詳細は開けません。」が付き, 「詳細を見る」は表示されない
7. すること: Tailscale をオンにする. 設定を開き, 今の ML-Studio の「削除」をタップする. 確認のダイアログが表示されたら「削除する」をタップする. 接続の画面が表示されたら, ML-Studio を起動し直し, 表示された新しい QR コードを読み取る (読み取り済みの QR コードは使えない)
   - [ ] こうなれば良い: 接続できて, 問題のタブに一覧が表示される
8. すること: 問題のタブで学習のジョブがある問題を選び, Tailscale をオフにして, まだ開いていない学習のタブを開く. 続けて結果のタブも開く
   - [ ] こうなれば良い: どちらもエラーの文だけが表示され, 帯と一覧は表示されない (削除するときに, 保存した一覧も全て削除されるため). 再接続した後は問題のタブの一覧を読めているので, 問題のタブを更新しても帯は付かない

### 自動テストで確認する

次の確認は, エミュレータの画面テストとスクリーンショットのテストで行います. 実機では確認しません.
スクリーンショットのテストは, 保存した画像と比較します. 暗い背景での読みやすさは, 画像を人が見て確認します.

- 最後に読めた一覧の帯の文字が暗い表示でも読め, エラーのカード (赤系) と見分けられること: `ProblemsStatesScreenshotTest`, `TrainingScreenshotTest`, `ResultsScreenshotTest` の `snapshotDark` (明るい表示は `snapshotLight`)
- 最後に読めた一覧を表示している学習のタブで, エラーの文に続けて帯の文と案内が, 割り込まない読み上げで 1 回ずつ読み上げられること: `JobCardReadAloudTest` の `snapshotBannerIsReadAfterTheErrorMessage`
- 学習のタブで最後に読めた一覧を表示し, 回転しても一覧と帯が残ること: `ResultsFilterNavigationTest` の `trainingSnapshotAndBannerStayAfterRecreate`

次の確認は, 実際の ML-Studio に接続した `StudioE2ETest` の `walksFourTabsAgainstRealStudio` で行います.
手順 2 のアプリの終了と, 保存した一覧をディスクから読み込み直すことは, 実機で確認します.
テストは, Tailscale をオフにする代わりに ML-Studio を一時停止します. 下にスワイプして再読み込みする代わりに, アクセシビリティの操作「再読み込み」で再取得します.
画面を作り直したときに ML-Studio が応答しないと, 接続の画面で止まります.
そのため, 一時停止の前に画面を作り直して問題のタブまでを開き, 学習と結果のタブは一時停止の後で初めて開きます.

- 接続できているときは, 結果のタブに「詳細を見る」, 学習のタブの実行中のジョブに「学習を止める」が表示され, 帯は表示されないこと
- 1 度読めた問題のタブは, ML-Studio を一時停止して再取得すると, 前の一覧が残って「ML-Studio に接続できません。…」が追加され, 帯は付かないこと
- 学習のタブを一時停止の後で初めて開くと, エラーの下に「<時刻> の時点の一覧です。…」の帯と, 保存した実行中のジョブのカードが表示されること
  - 帯に「接続するまで「学習を止める」は使えません。」が付くこと
  - 実行中の学習の欄にも, 「接続するまで曲線は開けません。」が表示されること
  - ジョブのカードをタップしても, 「学習を止める」, loss の曲線, 「選択中」が表示されないこと
- 結果のタブを一時停止の後で初めて開くと, 帯と保存した結果のカードが表示され, 帯に「接続するまで結果の詳細は開けません。」が付くこと. 「詳細を見る」は表示されないこと
- ML-Studio を再開して「再読み込み」を実行すると, 帯が消えて「詳細を見る」が表示されること. 学習のタブに「学習を止める」が戻り, 実行中の学習の欄のカードをタップできること
- もう一度一時停止して再取得すると, 1 度読めた学習のタブにはエラーが表示され, 前の一覧が残り, 帯は付かないこと
- 設定で今の ML-Studio を削除して接続の画面に移り, ML-Studio を起動し直して得た新しい接続コードで再接続すると, 一覧が表示されること
- 赤の判定の結果がある問題に切り替えて結果のタブを初めて開くと, 保存した赤の判定のカードが表示されること. 結論は隠れたまま, 「承知の上で結論を見る」が表示されること
- 同じ問題の, 判定が「確認できません」の結果の保存したカードでも, 「確認できません」が表示されること
- 再接続の後, ML-Studio を一時停止して, まだ開いていない学習と結果のタブを初めて開くと, エラーだけが表示されること. 帯と前の一覧は表示されないこと

## 14. クイック設定のタイル

接続した状態から始めます. ホーム画面に 7 章のウィジェットがあれば削除します. 準備の「学習の用意」の通り, 動き続ける長い学習を 1 本動かし, その問題を選んでおきます.

タイルは, 保存してある状態が 5 分より古いときだけ再取得します. 学習の状態を変えた後は, 5 分以上待ってからクイック設定を開きます.

1. すること: 画面の上から下に 2 回スワイプしてクイック設定を開き, 編集 (鉛筆のアイコン) をタップする. 「学習の進捗」を探し, 並びの中へドラッグして, 編集を終える
   - [ ] こうなれば良い: 「学習の進捗」が上がる線のアイコンで並ぶ
2. すること: 画面をロックし, ロック画面で上から下にスワイプしてクイック設定を開き, タイルをタップする
   - [ ] こうなれば良い: ロックの解除を求められる. 解除すると, 学習のタブが開く
3. すること: 端末を暗い表示にして, 学習が動いている間のタイルを見る. 次に ML-Studio で学習を止め, 5 分以上待ってから, もう一度タイルを見る
   - [ ] こうなれば良い: タイルが明るく表示されるとき (学習が動いている間) と, そうでないとき (止めた後) のどちらでも, アイコンと 2 行目の文が読める. 確認したら暗い表示をオフに戻す

### 自動テストで確認する

次の項目は自動テストで確認するので, 実機では確認しません. タイルを並べる操作, ロック画面での解除, 暗い表示は, 上の手順で確認します.

TileService は, システムがバインドするまで使えません. そのため, タイルに表示する文字列を作る処理 (`tileDisplayOf`) と, 開いたときの流れ (`refreshTile`) を切り出してテストしています.

- 実行中の 2 行目の文が「実行中 3 / 10」の形になり, タイルが明るく表示されること: `TileDisplayTest` の `runningShowsEpochAndIsActive`, `TileTextTest` の `runningShowsEpochAndSpeaksItInWords`
- 5 分以上たって開き直すと, 前の文が先に表示され, 再取得した後の文に切り替わること: `TileRefreshTest` の `staleSnapshotIsDrawnFirstThenReplacedByReloaded`
- 5 分たつまでは再取得せず, 文が同じままであること: `TileRefreshTest` の `freshSnapshotIsNotReloaded`, `TileTextTest` の `reloadsOnlyWhenMissingOrOld`
- クイック設定を閉じて再取得を待つ側が取り消されたとき, 取り消しが呼び出し元に伝わり, その後に表示を更新しないこと: `TileRefreshTest` の `cancellingDuringReloadStopsWithoutRenderingAgain`
- タイルをタップすると, 学習のタブを開く Intent (action だけで, 問題名は載せない) になること: `TrainingTileIntentTest` の `intentOpensTrainingWithoutBreakingOpenApp`, `intentPostsSameRequestAsShortcut`
- アプリを開いたままタップしても, 画面が作り直されないこと (`singleTop`): `TrainingTileIntentTest` の `mainActivityIsSingleTopSoOpenAppReceivesNewIntent`
- アプリを終了した後にタップすると, 選んでいた問題が戻ること: ショートカットと同じ流れなので, 11 章の `MainScreenTest` の `restoresRememberedProblemForShortcutWhenNoneSelected`
- 2 行目の文と読み上げに, 問題名と ID が入らないこと (ロック画面でも, 「ほか N 件」のときも同じ): `TileDisplayTest` の `noTextOfAnyStateCarriesProblemNameOrId`, `TileTextTest` の `noTextCarriesProblemName`, `TileStringsTest` の `tileStringsTakeNoArguments`
- 完了と失敗が 2 行目の文に表示され, タイルが明るくないこと: `TileDisplayTest` の `endedJobsAreSpokenAsStateWords`, `TileTextTest` の `endedJobsUseStateWordsAndAreInactive`
- ML-Studio が停止して取得できないときは, 前の文に「(古い)」が付き, エラーの番号は表示されないこと: `TileDisplayTest` の `staleSnapshotAddsOldMarkAndNoErrorNumber`, `staleAfterReconnectIsAsked`
- 「未接続」「問題を選んでいません。」「学習はまだありません。」が, それぞれの状態で表示されること: `TileDisplayTest` の `statesWithoutJob`, `TileTextTest` の `statesWithoutJob`
- 接続を削除すると「未接続」になり, 再接続した後は「未接続」が残らず「問題を選んでいません。」になること: `TileRefreshTest` の `notConnectedIsReplacedAfterReconnectEvenWhenFresh`, `TileTextTest` の `alwaysReloadsWhenNotConnected`
- 学習が無い問題を選んで再取得すると, 前の問題の「実行中」が残らないこと: `TileRefreshTest` の `reloadedNoTrainingReplacesPreviousRunningText`
- タイルとウィジェットが, 同じ状態から同じ文を作ること (実行中の 2 行目の文): `TileRefreshTest` の `tileAndWidgetUseSameWordsForRunningJob`
- 読み上げが「学習の進捗」に続けて「実行中 10 エポック中 3」や「完了」になり, 「スラッシュ」「オン」「オフ」と読まれないこと: `TileDisplayTest` の `runningIsSpokenWithoutSlash`, `endedJobsAreSpokenAsStateWords`
- 「(ほか 1 件)」が付くこと: `TileDisplayTest` の `othersAreCountedWithoutName`, `TileTextTest` の `runningOfAnotherProblemShowsOthersWithoutName`
- 1 本止めた後の再取得で「(ほか 1 件)」が消えること: `TileRefreshTest` の `othersMarkDisappearsAfterReload`, `TileTextTest` の `noOthersLeavesTextAsIs`
- 全て止めた後の再取得で「問題を選んでいません。」になること: `TileRefreshTest` の `noProblemAfterAllStoppedReplacesRunningText`

## 15. 全ての問題の実行中の学習

3 章と 4 章を終えた状態から始めます. 問題を 2 つ以上用意し, Mac の ML-Studio で 2 つの問題の学習を同時に実行しておきます.
実機で確認するのは, アプリを終了して開き直す手順です. 手順 3 の再接続は, 自動テストでも確認します.

1. すること: アプリを最近使ったアプリの一覧から上にスワイプして終了し, 開き直してから, 問題のタブで何も選ばずに学習のタブを開く
   - [ ] こうなれば良い: 見出し, 「実行中の学習」の欄, 問題のタブで選ぶ案内が表示される. 欄のカードをタップすると, その問題が選ばれて曲線が表示される
2. すること: アプリを終了して開き直し, 問題のタブまでを開く. 学習のタブはまだ開かず, Pixel 8 の Tailscale をオフにしてから, 学習のタブを初めて開く
   - [ ] こうなれば良い: 実行中の学習の欄に, エラーメッセージ, 「<時刻> の時点の一覧です。…」の帯, 保存した一覧のカードが表示される. 帯に「接続するまで曲線は開けません。」が付き, カードをタップしても何も起きない
3. すること: Tailscale をオンにして再接続し, 学習のタブで「再読み込み」を実行するか, 下にスワイプして再読み込みする
   - [ ] こうなれば良い: 帯が消え, カードをタップできる

### 自動テストで確認する

次の確認は, エミュレータの画面テストと, 本物の ML-Studio に接続した `StudioE2ETest` で行います. 実機では確認しません.

`StudioE2ETest` の `walksFourTabsAgainstRealStudio` では, ML-Studio が 2 つの問題の学習を同時に動かし, 次の点を確認します.

- 見出し「学習の進捗」の下の「実行中の学習」の欄に, 2 つの問題の学習が表示されること
- 欄のカードをタップすると, 選んでいる問題が切り替わり, loss の曲線が表示されること. 結果と写真のタブに, その問題の名前が表示されること
- 学習を止めると, 再取得した後に欄から消え, 動かしている 2 つ目の問題の学習は残ること
- 問題のタブで選んでいる問題を変えても, 欄には全ての問題の学習が表示されること
- 問題が 6 つあるとき, 学習のタブを開くと, 下にスワイプして再読み込みしなくても欄のカードが表示されること. 読み込みが長く止まらないこと
- 経過時間が, 再取得しなくても 1 分ごとに進むこと. 欄の 1 つ目の問題のカードと, 学習のジョブのカードで同じ値になること
- 画面を作り直し, 問題を選ばずに学習のタブを開くと, 選ぶ案内と欄が表示されること. 欄のカードをタップすると曲線が表示されること
- ML-Studio を一時停止して再取得すると, 欄の中にエラーメッセージが表示され, 前に読めたカードが残ること. 画面を開いたままのときは, 帯は付かない
- ML-Studio を再開し, 欄の「再読み込み」をタップすると, エラーメッセージが消えること. カードをタップすると曲線が表示されること (Tailscale をオフにする代わり)
- 学習のタブをまだ開いていない画面で, ML-Studio を一時停止してから学習のタブを初めて開くと, 実行中の学習の欄に帯と保存した一覧のカードが表示されること. 帯に「接続するまで曲線は開けません。」が付くこと
- 再開して「再読み込み」を実行すると, 帯が消えてカードをタップできること (Tailscale をオフにする代わり). ディスクから保存した一覧を読み込み直すことは, 手順 2 で確認します

画面テストでは, 次の点を確認します.

- 実行中の学習のカードが, 問題の名前, 状態, エポックを 1 つのボタンとして読み上げ, 48dp 以上であること: `RunningJobCardReadAloudTest` の `cardReadsProblemNameStateAndEpochAsOneButton`
- 経過時間が, カードとは別に読み上げられ, カードに liveRegion が付いていないこと: 同じテスト
