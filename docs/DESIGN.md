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
| `navigation/` | 画面の行き先の一覧 (`Routes.kt`) と, 行き先と画面を結ぶ `MLMobileNavHost` |
| `ui/<画面>/` | 画面ごとの Compose の部品 (例: `ui/connect/`) |
| `ui/theme/` | Material 3 の色と文字 |
| `res/values/strings.xml` | 画面に出る文 |

- Activity は 1 つにし, 画面の移り変わりは Navigation Compose で行う. 行き先は `@Serializable` の型で表す (行き先の引数を型で確かめるため)
- DI のライブラリは使わない. 画面が使う物 (通信の層, 保存) は引数で渡す (読む物を減らすため)
- applicationId と namespace は `io.github.victor_von_pooh.mlmobile`. minSdk は 29 (Android 10), targetSdk は 37, compileSdk は 37.1 (Compose の今の版が 37.1 以上を求めるため)

### 道具と版

版は `gradle/libs.versions.toml` だけに書く.

| 役割 | 道具 |
| --- | --- |
| 組み立て | Gradle 9.9 (wrapper), Android Gradle Plugin 9.5 (Kotlin は AGP の組み込みで扱う), Kotlin 2.4 |
| 画面 | Jetpack Compose (BOM で版をそろえる), Material 3, Navigation Compose |
| 非同期 | Kotlin のコルーチンと Flow |
| 通信 | Ktor の client (下の層は OkHttp). 殻とつなぐ PR で入れる |
| JSON | kotlinx.serialization |
| 端末に覚える値 | DataStore (Preferences). 殻とつなぐ PR で入れる |
| テスト | JUnit 4 (単体), Compose の UI テスト (画面) |

- 通信は Ktor の client を使い, Retrofit は使わない. Ktor は Kotlin で書かれ, 呼び出しがそのまま suspend の関数になり, kotlinx.serialization と同じ作者 (JetBrains) の道具で直に組み合わさる. 学習の進みを読み続ける道 (間隔を置いた読み直し) も Flow で書ける. Retrofit は注釈で API を並べる便利さがあるが, Java の道具の上にあり, 変換器と呼び出しの型を足して合わせる手間が増える. 下の層に OkHttp を使うのは, Android で長く使われた通信の実装 (TLS と HTTP/2) に乗るため
- 道具は, それを使うコードと同じ PR で入れる (使わない道具を先に入れないため). 通信 (Ktor) と DataStore は殻とつなぐ PR, カメラ (CameraX, ML Kit のバーコード) は QR コードを読む PR, WorkManager は学習の終わりの知らせの PR で入れる

## 3. 画面

アプリは次の 6 つの画面を持つ. 開いて最初に出るのは殻とつなぐ画面.

| 画面 | 中身 |
| --- | --- |
| 殻とつなぐ | 殻が出す QR コードを読み, 宛先と鍵を覚えてつなぐ |
| 問題の一覧と進み | 殻の問題の一覧と, 問題ごとの段階の進み |
| 学習の進み具合 | 動いている学習のジョブの進み |
| 結果の要約 | 終わった学習の評価の要約 |
| 写真で推論 | カメラで撮った写真を殻に送り, 推論の結果を出す |
| 学習の終わりの知らせ | 殻で学習が終わったら端末の知らせで出す |

- 画面に出る名前は「ML Studio」(殻と同じ物を使っていると分かるようにするため)
- 画面の文は ML-Studio の docs/DESIGN.md の「利用者に出る文の決まり」に合わせる (文は敬体, 見出しとボタンは敬体にしない, 問いに「?」を付けない. 殻と同じ言い方にするため). 殻と同じ物は殻と同じ語で呼ぶ (段階の名前, 段階の状態の名前)
- 見出しは読み上げで見出しとして扱う (`semantics { heading() }`)
- 色は Android 12 以上で端末の壁紙から作る色 (dynamic color) を使い, 端末の暗い表示の設定に合わせる

## 4. 殻の API との約束

アプリが使う殻の API の約束 (経路, 答えの形, 版, 鍵の渡し方) は ML-Studio の docs/DESIGN.md の「スマホ用の API」に置き, このリポジトリには写さない (約束を 1 か所で直せるようにするため).

- アプリは答えの版を確かめ, 知らない版なら画面に知らせて読まない (殻とアプリの版の食い違いを黙って読み違えないため)
- 殻の宛先と鍵は殻が出す QR コードで受け取る (長い鍵を手で打たせないため)

## 5. 安全

- つなぐ道は Tailscale (VPN) を前提にする. 殻は Tailscale の IP (100.64.0.0/10) でだけ待ち受け, インターネットに直に出さない. Tailscale の道は WireGuard で暗号にされるので, 殻との通信が http でも平文のまま網に流れない
- 平文の http は Tailscale の宛先にだけ許す. `res/xml/network_security_config.xml` で MagicDNS の名前 (`ts.net` とその下の名前, `includeSubdomains`) だけに `cleartextTrafficPermitted` を許し, 他の宛先は Android の既定のまま https だけにする. アプリ全体に `usesCleartextTraffic="true"` を付けない (Tailscale の外の宛先に平文で送る道を残さないため). この設定は殻とつなぐ PR で足す
- network_security_config は IP の範囲 (100.64.0.0/10) を書けない (書けるのは名前か 1 つの IP だけ). そこで殻とは MagicDNS の名前でつなぎ, QR コードの宛先が IP だけのときは平文で送らず, つながない理由と次の手 (Tailscale で MagicDNS を入れ, 殻に名前の宛先を出させる) を画面に出す (範囲を許す代わりに IP ごとに許す設定を足すと, 宛先が変わるたびにアプリを組み直すことになるため)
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
- 画面に頼らない決まり (行き先, 殻の API の答えの読み方) は単体テストで確かめ, 画面のテストは利用者に見える文で部品を探して確かめる
