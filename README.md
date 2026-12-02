# ML-Mobile

[ML-Studio](https://github.com/victor-von-pooh/ML-Studio) をスマホから使う Android のアプリ. Mac で動く ML-Studio に家の中や外からつなぎ, 問題の進みや学習の進み具合, 結果の要約を見たり, 写真で推論を試したりする. 問題の設定やモデルの組み立てのような作る作業は Mac の ML-Studio で行う.

アプリの画面に出る名前は「ML-Mobile」. アプリは ML-Studio とスマホ用の版付きの API でつなぎ, つなぐ方法は Tailscale (VPN) を前提にする (ML-Studio をインターネットに直に出さないため). 外のサーバーを通す通知と Play ストアは使わない.

## できること

- **4 つのタブ**: 下のタブで「問題」「学習」「結果」「写真」を切り替える. 4 つとも, 画面を下に引くと読み直す
    - 問題: ML-Studio の問題の一覧と, 5 つの段階 (問題の設定, データの分析, モデルの作成・選定, 学習・評価, 推論) の進みを見る. 押して選んだ問題が, 他のタブにも使われる
    - 学習: 選んだ問題の学習のジョブの状態, エポック, 経過時間と残り時間, 損失の曲線を見る. 動いている学習は確認の後に止められ, 終わった学習は確認の後に同じ設定でやり直せる
    - 結果: 推論の結果の要約 (決めたこと, この結果, 次にすること) と, 学習の評価 (元の実験の判定) を見る. カードの「詳細を見る」で 1 件の詳細の画面が開く. 判定が赤の結果は, 要約を隠して理由を表示する
    - 写真: カメラで撮るかギャラリーで選んだ写真を ML-Studio に送り, 推論の結果 (確からしさの高い種類と結論) を見る. 結果と小さな写真はスマホに履歴として残り, 見返せる
- **学習の終わりの通知**: 学習が完了, 中断, 失敗したときに, 問題の名前を付けた通知で知らせる. 通知はスマホが ML-Studio へ直に確認して出す
- **ホーム画面のウィジェット**: 「学習の進み」のウィジェットで, 選んでいる問題の学習の状態とエポックをホーム画面で見る
- **クイック設定のタイル**: 通知の帯を下ろしたときのクイック設定で, 選んでいる問題について学習の状態とエポックを見る. 押すと学習のタブが開く
- **アイコンの長押しのショートカット**: アプリのアイコンを長押しして学習か写真を選ぶと, つないでいれば, そのタブがすぐ開く
- **横向きと大きな画面**: タブレットや横向きのスマホでは, タブが左端の縦の帯になり, 結果と学習が 2 列になる
- **複数の ML-Studio**: 家の Mac と研究室の Mac など, 5 件までの ML-Studio を覚えて切り替える. 通知とウィジェットは今使っている ML-Studio の分だけ
- **設定**: 上の帯の歯車から, 学習の終わりの通知の入り切り, 確認の間隔, 接続先 (一覧, 切り替え, 削除, 追加), アプリの版を扱う
- **暗い表示と TalkBack**: スマホの暗い表示に合わせ, 色だけに頼らず印の形と文でも示す. TalkBack (読み上げ) で, 見出し, 札, 損失の曲線の要約を読める

## 使い方

### 必要なもの

- Android 10 以上のスマホ (試している機種は Google Pixel 8)
- Mac とスマホの両方に入れた [Tailscale](https://tailscale.com/) (同じアカウントでログインし, Tailscale の管理画面で MagicDNS を入れる)
- Mac で動く ML-Studio. `--mobile` を付けた起動の命令と, Tailscale の IP と MagicDNS の名前の調べ方は, ML-Studio の [操作ガイドの 11 章](https://github.com/victor-von-pooh/ML-Studio/blob/main/docs/GUIDE.md#11-スマホとつなぐ)にある

### 入れ方

入れ方は 2 つある. 普段使うには, 署名した APK を入れる方法が手軽.

- Release の APK を入れる: 下の「Pixel に Release の APK を入れる」
- 手元で組み立てて入れる: 下の「手元の Pixel への入れ方」

### 手元の Pixel への入れ方

組み立てには次のものが要る.

- Android Studio (今の安定版). Android SDK の Platform 37 (Android 17) は組み立ての最初に自動で入る
- JDK 17 以上. Android Studio に入っている JDK (JetBrains Runtime) をそのまま使える
- Mac とつなぐ USB のケーブル

ターミナルから Gradle を動かすときは, 次のどちらかで SDK の場所と JDK を教える.

- SDK の場所: 環境変数 `ANDROID_HOME` に SDK のフォルダを入れるか, リポジトリの根に `local.properties` を作って `sdk.dir=<SDK のフォルダ>` と書く (Android Studio で一度開くと自動で作られる. 人ごとに違うので git には入れない)
- JDK: 環境変数 `JAVA_HOME` に JDK のフォルダを入れる. Android Studio の JDK は macOS では `Android Studio.app/Contents/jbr/Contents/Home` にある

入れる手順は次の通り.

1. Pixel の 設定 > デバイス情報 で「ビルド番号」を 7 回押し, 開発者向けオプションを出す
2. 設定 > システム > 開発者向けオプション で「USB デバッグ」を入れる
3. Pixel を USB で Mac につなぐ. Pixel に出る「USB デバッグを許可しますか」の窓で「このパソコンからの USB デバッグを常に許可する」に印を付けて「許可」を押す (この Mac を信頼する許可. 出ないときは USB のケーブルを抜き差しする)
4. ターミナルで `adb devices` を動かし, Pixel の行が `device` で出るのを確かめる (`adb` は Android SDK の platform-tools にある. `unauthorized` と出るときは 3 の許可がまだ). Android Studio では上の帯のデバイスの欄に Pixel の名前が出る
5. 次のどちらかで入れる
    - Android Studio でこのリポジトリを開き, 上の帯のデバイスの欄で Pixel を選んで Run (緑の三角) を押す
    - ターミナルで `./gradlew installDebug` を動かす

消すときは, 他のアプリと同じにアイコンを長押しして消す.

Release の APK を入れた後に `installDebug` で入れ直すと, 署名が違うので失敗する. 先に Pixel の ML-Mobile を消してから入れる (アプリのデータも消える).

### Pixel に Release の APK を入れる

GitHub の Releases のページに APK が上がっていれば, 次の手順で入れる. まだ上がっていないときは, 上の「手元の Pixel への入れ方」で組み立てて入れる.

1. 手元の USB デバッグで入れた debug の版が Pixel に入っているときは, 先に消す (署名が違うので上書きできない. アプリのデータも消える)
2. Pixel のブラウザーで Releases のページを開き, APK と `.sha256` をダウンロードする (Mac で確かめるなら, 同じフォルダで `shasum -a 256 -c ML-Mobile-v1.2.3.apk.sha256`)
3. ダウンロードした APK を開く. 初めてのときは「提供元不明のアプリ」の許可を求められるので, ダウンロードしたブラウザー (またはファイル) のアプリに許可を出す. 入れた後は許可を戻してよい
4. 次からの Release は同じ鍵の署名なので, 前の版の上に上書きで入る

### つなぐ

入れた後は, Pixel のアプリの一覧の「ML-Mobile」から開く. Mac の ML-Studio を `--mobile` 付きで起動し (起動の命令と, Tailscale の IP と MagicDNS の名前の調べ方は ML-Studio の [操作ガイドの 11 章](https://github.com/victor-von-pooh/ML-Studio/blob/main/docs/GUIDE.md#11-スマホとつなぐ)にある), Mac のターミナルに出た QR コードをアプリの「QR コードを読む」で読むとつながる. 手順と, 画面の順の使い方は [docs/GUIDE.md](docs/GUIDE.md) にある.

### 家の外から使う

家の Wi-Fi の外 (モバイル回線や別の Wi-Fi) からも, Tailscale を挟めば家の中と同じようにつながる. ML-Studio は Tailscale の中でだけ待ち受けるので, ルーターの設定は要らない.

用語は次の通り.

- tailnet: 同じアカウントでつながる自分の機器の集まり
- MagicDNS: IP の代わりに `<名前>.ts.net` で機器を呼べる機能
- IP: 機器の番号

1. Mac と Pixel 8 に Tailscale を入れ, 同じアカウントでログインして同じ tailnet に入れる. Mac は Tailscale の[公式の案内](https://tailscale.com/docs/how-to/quickstart)の手順で入れ, Pixel 8 は Play ストアの「Tailscale」を入れる
2. Tailscale の Web の管理画面 (ブラウザーで Tailscale のサイトにログインして開く) の DNS の項目で, MagicDNS を有効にする (公式の[案内](https://tailscale.com/docs/features/magicdns)). ML-Mobile は `.ts.net` で終わる名前 (`<Mac の名前>.<tailnet の名前>.ts.net`) にだけつなぐ. このため MagicDNS が要る
3. Mac の画面上部のメニューバーにある Tailscale のアイコンを開き, この Mac の IP (`100.` で始まる) と MagicDNS の名前を見る
4. ML-Studio を次の命令で起動する. `--mobile` を付けないと, ML-Mobile 向けの API が載らず, `--mobile-host` を渡すと起動できない. 命令の書き方は ML-Studio の [操作ガイドの 11 章](https://github.com/victor-von-pooh/ML-Studio/blob/main/docs/GUIDE.md#11-スマホとつなぐ)にそろえている

    ```sh
    make serve ARGS="--mobile --host 100.x.y.z --mobile-host <名前>.ts.net"
    ```

    - `--host`: 3 で見た IP
    - `--mobile-host`: 3 で見た MagicDNS の名前. `.ts.net` で終わる名前だけ受け付け, `100.` で始まる IP は渡せない
5. 家の中で, Pixel 8 の Tailscale をつないだ状態で, Mac のターミナルに出た QR コードを Pixel 8 の「QR コードを読む」で読む. 一度つなげば, 次からは QR コードなしでつながる
6. Pixel 8 の Wi-Fi を切り, モバイル回線にする. Tailscale がつながっていることを見てから, 「問題」「学習」「結果」「写真」のタブを開いて使えることを確認する

次の点に注意する.

- ML-Studio のポートを, ルーターのポート開放などでインターネットに出さない. ML-Studio は Tailscale の IP だけで待ち受け, 外からは Tailscale を通してだけ届く
- ML-Mobile は `http` の通信を `ts.net` の宛先にだけ許す. Tailscale の通信は暗号化されるので, この `http` の内容が, 暗号化されないままインターネットに出ることはない
- tailnet に入れる端末と人は, 自分の物だけにする (要るときは Tailscale の ACL で絞る). ポートにはそれらの端末からも届き, 守っているのはトークンだけであるため
- QR コードの接続コードは 5 分で切れ, 1 回しか使えない. 人に見せず, 写真に撮って残さない. 切れたときは, Mac のターミナルで Enter を押して QR コードを出し直す. Enter が効かないときは ML-Studio を起動し直す
- Mac がスリープしているときは, つながらない. ML-Studio を起動し直したときは, 新しい QR コードを読み直す
- つながらないときは, Pixel 8 の Tailscale がオンで, DNS を使う設定になっているかを確かめる
- Tailscale の画面の名前や操作は変わることがある. 迷ったときは Tailscale の[公式の文書](https://tailscale.com/docs)を見る

実機で通す確認の手順は [docs/DEVICE_CHECK.md](docs/DEVICE_CHECK.md) の 9 章にある.

## 文書

| ファイル | 中身 |
| --- | --- |
| [docs/GUIDE.md](docs/GUIDE.md) | 画面の順の操作ガイド. つなぐところから, 4 つのタブ, 通知とウィジェット, 設定まで. 最後の章が「困ったとき」 |
| [docs/DESIGN.md](docs/DESIGN.md) | 今の設計と決まり |
| [TODO.md](TODO.md) | まだやっていないこと |
| [CLAUDE.md](CLAUDE.md) | 進め方と書き方の決まり |

## 開発

```sh
# 検査 (Android lint), 単体テスト, 組み立て (CI の android ジョブの中心. CI は画面のテストの組み立ても行う)
./gradlew lint verifyRoborazziDebug assembleDebug

# 画面のテスト (つないだ実機かエミュレータの上で動く. CI の android-ui も同じ物を回す)
./gradlew connectedDebugAndroidTest
```

- 版は `gradle/libs.versions.toml` にまとめる
- 単体テストは `app/src/test`, 画面のテストは `app/src/androidTest` に置く
- 進め方と決まりは [CLAUDE.md](CLAUDE.md), まだやっていないことは [TODO.md](TODO.md) に置く

CI (GitHub Actions) は次のジョブで動く.

- android: Android lint, 単体テスト, スクリーンショットの比較, debug の版のビルド. 画面のテストはビルドまで行う
- android-ui: エミュレータを起動して画面のテスト (Compose の UI テスト) を回す. カメラと Tailscale のように実機でしか見られないものは含まない
- studio-e2e: 本物の ML-Studio を起動し, エミュレータの ML-Mobile からつないで 4 つのタブ (問題, 学習, 結果, 写真) を通す. 接続コードの交換と API の約束が ML-Studio と合っているかを見る. CI には Tailscale が無いので, この試験だけは ML-Studio をテスト用に手元のネットワーク (127.0.0.1) で待ち受けさせる

## 署名した版を配る (Release)

タグ (`v1.2.3` の形) を push すると, GitHub Actions が署名した APK を組み立てて GitHub Release に上げる. 手元の `assembleDebug` と CI は署名の鍵なしで動く. 鍵が要るのは Release を作るときだけ.

### 署名の鍵を作って登録する (最初の 1 回)

1. 鍵を作る. 名前や所属は仮の値でよい. パスワードは自分で決めて控える (`keytool` は Android Studio に付いている JDK の `bin` にある)

    ```sh
    keytool -genkeypair -v -keystore release.keystore -alias mlmobile \
      -keyalg RSA -keysize 4096 -validity 10000 \
      -dname "CN=ML-Mobile, O=Example"
    ```

2. 鍵のファイル (`release.keystore`) とパスワードは, パスワード管理アプリなど git の外に控え, 2 か所以上に置く. 鍵を無くすと, 同じアプリとして更新できなくなる (署名が違う APK は上書きで入れられず, 消して入れ直すことになり, アプリのデータも消える). `*.keystore` と `*.jks` は `.gitignore` に入れてあるが, リポジトリに入れないよう気を付ける
3. 鍵を base64 の 1 行にして, GitHub の secrets に登録する. `gh` はログイン済みにし, このリポジトリのフォルダで動かすか, どこでも動くよう `-R victor-von-pooh/ML-Mobile` を付ける. 今の keytool (PKCS12) では鍵のパスワードがファイルのパスワードと同じになるので, `ANDROID_KEY_PASSWORD` にも同じパスワードを入れる

    ```sh
    base64 -i release.keystore | tr -d '\n' | gh secret set ANDROID_KEYSTORE_BASE64
    gh secret set ANDROID_KEYSTORE_PASSWORD   # 鍵のファイルのパスワードを入力する
    gh secret set ANDROID_KEY_ALIAS           # 上の例では mlmobile
    gh secret set ANDROID_KEY_PASSWORD        # 上と同じパスワードを入力する
    ```

4. 登録後, ファイルの `release.keystore` は控えを残した上で手元のフォルダから消す

### Release を作る

```sh
git switch main && git pull
git tag v0.1.0
git push origin v0.1.0
```

- タグは `v` の後ろに `主.副.修` の 3 つの数 (副と修は 99 以下) を付ける. 形が合わないと workflow は動かない
- 版の名前はタグから決まる (`v1.2.3` は `1.2.3`). 版の番号 (versionCode) は `主 × 10000 + 副 × 100 + 修` で, 新しいタグほど大きくなる
- 同じタグでやり直すと Release が既にあって失敗する. GitHub で Release とタグを消し (`git push origin :refs/tags/v0.1.0` と手元の `git tag -d v0.1.0`), 打ち直す
- タグは `v0.0.0` にできない (版の番号が 0 になるため)
- 鍵が登録されていないと, 「署名の鍵が登録されていません」と出て止まる
- Actions の画面から手で動かす (workflow_dispatch) と, secrets が揃っているかの確認だけが動く. 鍵を使う step はタグのときだけ動く
- 進み具合は GitHub の Actions で見る. 終わると Releases に APK (`ML-Mobile-v1.2.3.apk`) と SHA-256 の値 (`.sha256`) が並ぶ

## ライセンス

MIT
