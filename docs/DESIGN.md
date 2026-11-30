# 設計

ML-Mobile の設計と決まりをまとめる. まだやっていないことは [TODO.md](../TODO.md) に置く.

## 1. 役割と位置づけ

ML-Studio (殻) をスマホから使う窓. Kotlin の Android の専用アプリで, Mac で動く殻を外から見て使う.

- 作る作業 (問題の設定, モデルの組み立て) は Mac の殻に残し, アプリは見ることと軽い操作 (写真で推論) だけを受け持つ (小さい画面で長い入力をさせないため)
- アプリは殻のスマホ用の版付きの API だけを使う (4 の節). 各段階のアプリの API を直に呼ばない
- ブラウザ (PWA) でなく専用のアプリにする (カメラ, 端末の知らせ, 端末の中の保存を Android の道具で直に使い, 利用者が Kotlin と Android の開発の知見を溜めるため)
- 配るのは手元の端末だけで, Play ストアは使わない. 試す端末は Google Pixel 8

## 2. 構成

モジュールは `app` の 1 つ. パッケージ (`io.github.victor_von_pooh.mlmobile`) の下を役割で分ける.

| 置き場 | 中身 |
| --- | --- |
| `MainActivity.kt` | 唯一の Activity. Compose の画面を載せる |
| `AppContainer.kt` | アプリ全体で 1 つずつ使う物 (通信の層と保存) の箱 `AppContainer` と, それを持つ `MLMobileApplication` |
| `navigation/` | 画面の行き先の一覧 (`Routes.kt`) と, 行き先と画面を結ぶ `MLMobileNavHost` |
| `data/` | 殻の API を呼ぶ層 (`StudioApi`), QR コードの中身の解き方 (`ConnectLink`), つなぐ先の保存 (`ConnectionStore`), つながらない理由 (`ConnectProblem`) |
| `ui/<画面>/` | 画面ごとの Compose の部品と ViewModel (例: `ui/connect/`) |
| `ui/camera/` | カメラの許可を求める部品と, QR コードを読む部品 (殻との接続と写真で推論の画面が使う) |
| `ui/theme/` | Material 3 の色と文字 |
| `res/values/strings.xml` | 画面に出る文 |
| `res/xml/network_security_config.xml` | 平文の http を許す宛先 (5 の節) |

- Activity は 1 つにし, 画面の移り変わりは Navigation Compose で行う. 行き先は `@Serializable` の型で表す (行き先の引数を型で確かめるため)
- DI のライブラリは使わない. 画面が使う物 (通信の層, 保存) は `AppContainer` にまとめ, ViewModel の作り方 (factory) に引数で渡す (読む物を減らすため). 箱は `Application` が持つので, 画面の回転で Activity が作り直されても通信の道具を作り直さない
- 画面は, ViewModel から様子 (`StateFlow`) を読む部品と, 受け取った様子を描くだけの部品 (例: `ConnectContent`) に分ける (描く部品を ViewModel なしで画面のテストと下書きで動かすため). カメラのように端末に頼る部品は, 描く部品に引数で差し込む
- `data/` は Android に頼らない Kotlin のコードにし (文は持たず理由の型だけを返す), JVM の単体テストで確かめる. 理由から文への振り分けは `ui/<画面>/` に置く
- applicationId と namespace は `io.github.victor_von_pooh.mlmobile`. minSdk は 29 (Android 10), targetSdk は 37, compileSdk は 37.1 (Compose の今の版が 37.1 以上を求めるため)

### 道具と版

版は `gradle/libs.versions.toml` だけに書く.

| 役割 | 道具 |
| --- | --- |
| 組み立て | Gradle 9.9 (wrapper), Android Gradle Plugin 9.5 (Kotlin は AGP の組み込みで扱う), Kotlin 2.4 |
| 画面 | Jetpack Compose (BOM で版をそろえる), Material 3, Navigation Compose |
| 非同期 | Kotlin のコルーチンと Flow |
| 通信 | Ktor の client (下の層は OkHttp) |
| JSON | kotlinx.serialization |
| 端末に覚える値 | DataStore (Preferences) |
| カメラ | CameraX (`LifecycleCameraController` と `PreviewView`), ML Kit のバーコード (アプリの中に持つ版) |
| テスト | JUnit 4 (単体), Ktor の MockEngine (通信の単体テスト), Compose の UI テスト (画面) |

- 通信は Ktor の client を使い, Retrofit は使わない. Ktor は Kotlin で書かれ, 呼び出しがそのまま suspend の関数になり, kotlinx.serialization と同じ作者 (JetBrains) の道具で直に組み合わさる. 学習の進みを読み続ける道 (間隔を置いた読み直し) も Flow で書ける. Retrofit は注釈で API を並べる便利さがあるが, Java の道具の上にあり, 変換器と呼び出しの型を足して合わせる手間が増える. 下の層に OkHttp を使うのは, Android で長く使われた通信の実装 (TLS と HTTP/2) に乗るため
- 道具は, 使う画面と同じ PR で依存に入れる (使わない道具を先に入れないため)
- ML Kit のバーコードはアプリの中に読む仕組みを持つ版 (`barcode-scanning`) を使う. Google Play 開発者サービスから後で取りに行く版と違い, 入れてすぐ網なしで動くため

## 3. 画面

アプリは次の 6 つの画面を持つ. 開いて最初に出るのは殻との接続の画面.

| 画面 | 中身 |
| --- | --- |
| 殻との接続 | 殻が出す QR コードを読み, 宛先と鍵を覚えてつなぐ |
| 問題の一覧と進み | 殻の問題の一覧と, 問題ごとの段階の進み |
| 学習の進み具合 | 動いている学習のジョブの進み |
| 結果の要約 | 終わった学習の評価の要約 |
| 写真で推論 | カメラで撮った写真を殻に送り, 推論の結果を出す |
| 学習の終わりの知らせ | 殻で学習が終わったら端末の知らせで出す |

- 画面に出る名前は「ML Studio」(殻と同じ物を使っていると分かるようにするため)
- 画面の文は ML-Studio の docs/DESIGN.md の「利用者に出る文の決まり」に合わせる (文は敬体, 見出しとボタンは敬体にしない, 問いに「?」を付けない. 殻と同じ言い方にするため). 殻と同じ物は殻と同じ語で呼ぶ (段階の名前, 段階の状態の名前)
- 見出しは読み上げで見出しとして扱う (`semantics { heading() }`)
- 色は Android 12 以上で端末の壁紙から作る色 (dynamic color) を使い, 端末の暗い表示の設定に合わせる
- 誤りの文は「何が起きたか + 何をするか」にする. 殻が返す `detail` は出さず, 答えの番号ごとにアプリの文を出す (殻の文が変わってもアプリの画面の言い方をそろえるため)

### 殻との接続

1. アプリを開くと, 覚えたつなぐ先があれば殻の `GET /info` に問い合わせる. 無ければ QR コードを読むように出す
2. 「QR コードを読む」でカメラを開く. カメラの許可が無ければ Android の許可の窓を出し, 断られたら理由と次の手 (端末の設定で許す) と「設定を開く」を出す. 端末の設定から戻ったら許可を見直す
3. 読んだ中身を解き (4 の節), 合わなければ殻に問い合わせずに理由を出す
4. 殻に問い合わせ, つながったら殻の名前, 版, Mac の名前, つなぐ先を出し, つなぐ先を覚える. つながったときだけ覚える (誤ったトークンや合わない版の殻を次の起動で使わないため)
5. つながらなければ理由と次の手を出す. 試し直して変わりうる理由 (つながらない, 429 など) には「もう一度つなぐ」を出す. QR コードの中身かトークンが合わない (401) ときは出さない (同じ物で試し直しても同じため)
6. 「つなぐ先を消す」で覚えたつなぐ先を消す

| 理由 | 画面の文の中身 |
| --- | --- |
| 殻の QR コードでない | 殻の QR コードでない. 殻を `--mobile` で起動して出た物を読む |
| QR コードの形の版が 1 でない | 対応していない版. 殻とアプリの版をそろえる |
| 宛先かトークンが無い, 崩れている | 読めない. 読み直す |
| 宛先が `http://<名前>.ts.net:<ポート>` でない | つながない. MagicDNS を入れ, 殻を `--mobile-host` で起動し直す (5 の節) |
| 401 | トークンが合わない. 殻を起動し直した後は読み直す |
| 429 | 誤りが続いて殻が受け付けない. 1 分ほど待つ |
| 届かない (名前が引けない, 時間切れなど) | つながらない. 殻が動いているかと Tailscale を確かめる |
| 404 | スマホ用の API が無い. 殻を `--mobile` で起動し直す |
| `versions` に 1 が無い | 版が合わない (殻とアプリの版を出す). 殻を上げる |
| 他の番号 | 思わない答え (番号を出す). 殻の端末を確かめる |
| 200 だが中身を読めない | 答えが読めない. 殻とアプリの版をそろえる |

## 4. 殻の API との約束

アプリが使う殻の API の約束 (経路, 答えの形, 版, 鍵の渡し方) は ML-Studio の docs/DESIGN.md の「スマホ用の API」に置き, このリポジトリには写さない (約束を 1 か所で直せるようにするため).

- アプリは答えの版を確かめ, 知らない版なら画面に知らせて読まない (殻とアプリの版の食い違いを黙って読み違えないため). つなぐときに `GET /info` の `versions` に 1 が無ければ, つながずに殻を上げるように出す
- 答えの JSON の知らない項目は読み飛ばす (殻が v1 の中で項目を足してよい決まりのため). 分からない値の `null` は受け付け, 画面では「-」を出す
- 殻の宛先と鍵は殻が出す QR コードで受け取る (長い鍵を手で打たせないため). 中身は `mlstudio://connect?v=1&url=<殻の URL>&token=<トークン>` で, 値は URL の形に符号化してある. 次の物は断る
    - `mlstudio://connect?` で始まらない物
    - `v` が 1 でない物 (知らない形を読み違えないため)
    - `url` か `token` が無い物, 同じ名前が 2 度出る物 (どちらを使うか迷う中身を読まないため), トークンに ASCII の表示できる文字 (空白を除く) の他を含む物 (ヘッダーに入れられないため)
    - `url` が `http://<名前>.ts.net:<ポート>` でない物. 名前は英数字で始まって終わり中に `-` を含めてよい区切りを `.` でつなぐ (殻の `--mobile-host` と同じ決まり). 道, `?`, 利用者の名前は付けない
- トークンはヘッダー `x-studio-token` で送る. 問い合わせは 5 秒でつながらないか 10 秒で答えが無ければ, 届かないとする (Tailscale が切れているときに長く待たせないため)

## 5. 安全

- つなぐ道は Tailscale (VPN) を前提にする. 殻は Tailscale の IP (100.64.0.0/10) でだけ待ち受け, インターネットに直に出さない. Tailscale の道は WireGuard で暗号にされるので, 殻との通信が http でも平文のまま網に流れない
- 平文の http は Tailscale の宛先にだけ許す. `res/xml/network_security_config.xml` で MagicDNS の名前 (`ts.net` とその下の名前, `includeSubdomains`) だけに `cleartextTrafficPermitted` を許し, 他の宛先は Android の既定のまま https だけにする. アプリ全体に `usesCleartextTraffic="true"` を付けない (Tailscale の外の宛先に平文で送る道を残さないため).
- network_security_config は IP の範囲 (100.64.0.0/10) を書けない (書けるのは名前か 1 つの IP だけ). そこで殻とは MagicDNS の名前でつなぎ, QR コードの宛先が IP だけのときは平文で送らず, つながない理由と次の手 (Tailscale で MagicDNS を入れ, 殻に名前の宛先を出させる) を画面に出す (範囲を許す代わりに IP ごとに許す設定を足すと, 宛先が変わるたびにアプリを組み直すことになるため)
- 殻の宛先とトークンは DataStore (アプリだけが読める置き場のファイル) に覚える. トークンは `Connection` の `toString` に出さない (記録に残さないため)
- QR コードはアプリの中のカメラでだけ読む. アプリは `mlstudio://` のような独自の scheme を intent filter に登録しない (他のアプリやブラウザのリンクから, 利用者の知らない殻の宛先と鍵を渡されないようにするため)
- 外のサーバーを通す通知 (Firebase Cloud Messaging など) は使わない. 学習の終わりは端末から殻に問い合わせて知る
- 控え (backup) は切る. `allowBackup` を `false` にし, `dataExtractionRules` と `fullBackupContent` で全てを写さない (殻の宛先と鍵をクラウドの控えや新しい端末に写さないため)

## 6. テストと CI

| 種類 | 置き場 | 動かし方 | 動く所 |
| --- | --- | --- | --- |
| 単体テスト (JUnit) | `app/src/test` | `./gradlew testDebugUnitTest` | JVM (端末なし) |
| 画面のテスト (Compose の UI テスト) | `app/src/androidTest` | `./gradlew connectedDebugAndroidTest` | つないだ端末かエミュレータ |

- CI (GitHub Actions) は JDK を入れ, `./gradlew lint testDebugUnitTest assembleDebug assembleDebugAndroidTest` を回す (最後の 1 つは画面のテストの組み立てだけ)
- 画面のテストは CI で回さず, 手元の Pixel 8 (かエミュレータ) で確かめる. CI でエミュレータを立てると, 起動と system image の取得で 1 回に数分から十数分かかり, 起動の待ちで落ちることがあるため (落ちる理由がコードか CI の環境かを見分ける手間が増える). 組み立てだけは CI で回し, 画面のテストのコードが壊れていないことは確かめる
- 画面に頼らない決まり (行き先, QR コードの中身の解き方, 宛先の検査, 殻の API の答えの読み方, 理由から文への振り分け, 保存) は単体テストで確かめ, 画面のテストは利用者に見える文で部品を探して確かめる
- 通信の単体テストは Ktor の MockEngine を下の層に渡し, 網に出ずに殻の答えの見本 (JSON) を返させる. 送った経路とヘッダーも確かめる
- 画面のテストは描くだけの部品に様子を渡して確かめ, カメラの代わりに決まった文字を「読んだ」とする部品を差し込む (CI と端末のカメラに頼らないため)
