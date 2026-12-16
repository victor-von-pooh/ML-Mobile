<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/logo-mobile-dark.svg">
    <img src="docs/brand/logo-mobile.svg" alt="ML-Mobile" width="360">
  </picture>
</h1>

[ML-Studio](https://github.com/victor-von-pooh/ML-Studio) をスマホから使う Android のアプリ. Mac で動く ML-Studio に家の中や外から接続し, 問題の進捗, 学習の進捗, 結果の要約を見たり, 写真で推論を試したりする. 問題の設定やモデルの作成・選定のような作る作業は Mac の ML-Studio で行う.

アプリの画面に表示される名前は「ML-Mobile」. アプリは ML-Studio とスマホ用のバージョン付きの API で通信する. 接続には Tailscale (VPN) を使う (ML-Studio をインターネットに直接公開しないため). 外のサーバーを通す通知と Play ストアは使わない.

## 画面の例

<table>
  <tr>
    <td width="25%"><img src="docs/images/problems.png" alt="問題の一覧と進捗: 選んでいる問題「3 日後に折り畳み傘を持っていくか」は 5 つの段階が全て済みで, 段階ごとの状態と理由が出る"></td>
    <td width="25%"><img src="docs/images/training.png" alt="学習の進捗 (暗い表示): 2 つの段の学習がどちらも 20 エポックで完了し, loss の曲線を開くリンクと, 同じ設定でやり直すボタンが出る"></td>
    <td width="25%"><img src="docs/images/results.png" alt="結果の要約: 段をつないで出した最終の答えの推論の結果. 決めたこと, 当てになるかの判定と accuracy, 次にすることが出る"></td>
    <td width="25%"><img src="docs/images/result.png" alt="結果の詳細 (暗い表示): 結論と, 当てにできる理由が出る"></td>
  </tr>
  <tr>
    <td><b>問題</b>. 問題ごとに 5 つの段階の進み具合を見て, 使う問題を選ぶ</td>
    <td><b>学習</b>. 学習の状態とエポックを見る. 終わった学習は同じ設定でやり直せる</td>
    <td><b>結果</b>. 推論の結果の要約と, 元の学習の評価を見る</td>
    <td><b>結果の詳細</b>. 結論と理由を見て, 他のアプリに共有する</td>
  </tr>
</table>

画面の例は, ML-Studio の[チュートリアル](https://github.com/victor-von-pooh/ML-Studio/blob/main/docs/TUTORIAL.md)の傘の課題を, 架空の日ごとの観測の表 (200 行) で 5 つの段階に通し, その結果を Pixel 8 のアプリで開いたもの. 1 段目「天気」で予測し, 2 段目「傘」で傘が要るかを決める. 学習と結果の詳細は, スマホを暗い表示にして撮った.

## できること

- **4 つのタブ**: 下のタブで「問題」「学習」「結果」「写真」を切り替える. 4 つとも, 画面を下にスワイプすると再読み込みする
    - 問題: ML-Studio の問題の一覧と, 5 つの段階 (問題の設定, データの分析, モデルの作成・選定, 学習・評価, 推論) の進捗を見る. タップして選んだ問題が, 他のタブでも使われる. 段に分けた問題では, 名前の下に「段: 天気、傘」が出て, 「段ごとの進捗を見る」で段ごとの進捗を開ける
    - 学習: 選んだ問題の学習のジョブの状態, エポック, 経過時間と残り時間, loss の曲線を見る. 動いている学習は確認の後に止められ, 終わった学習は確認の後に同じ設定でやり直せる. タブの頭の「実行中の学習」には, 選んでいる問題に関係なく, 全ての問題の動いている学習が並ぶ. loss が NaN か無限大になったときや下がらないときは, カードに警告の行が出る. 早期終了で止まった学習には「早期終了」のラベルと, 何エポックで止めたかの短い文が出る
    - 結果: 推論の結果の要約 (決めたこと, この結果, 次にすること) と, 学習の評価 (元の実験の判定) を見る. カードの「詳細を見る」で 1 件の詳細の画面が開く. 判定が赤の結果は, 要約を隠して理由を表示する. 結果の詳細と写真の結果は「共有する」で, 他のアプリに文として渡せる
    - 写真: カメラで撮るかギャラリーで選んだ写真を ML-Studio に送り, 推論の結果 (確からしさの高い種類と結論) を見る. 結果と小さな写真はスマホに履歴として残り, 見返せる
- **通知**: 学習が完了, 中断, 失敗したときに, 問題の名前を付けた通知を表示する. 学習の警告 (loss が NaN か無限大になった, 下がらない) と新しい結果も通知できる. 通知はスマホが ML-Studio に直接問い合わせて表示する
- **ホーム画面のウィジェット**: 「学習の進捗」のウィジェットで, 選んでいる問題の学習の状態とエポックをホーム画面で見る
- **クイック設定のタイル**: 通知シェードを下ろしたときのクイック設定で, 選んでいる問題の学習の状態とエポックを見る. タップすると学習のタブが開く
- **アイコンの長押しのショートカット**: アプリのアイコンを長押しして学習か写真を選ぶと, 接続していれば, そのタブがすぐ開く
- **横向きと大きな画面**: タブレットや横向きのスマホでは, タブが左端の縦の帯になり, 結果と学習が 2 列になる
- **複数の ML-Studio**: 家の Mac と研究室の Mac など, 5 件までの ML-Studio を保存して切り替える. 通知とウィジェットは今使っている ML-Studio の分だけ
- **設定**: 上の帯の歯車のアイコンから, 学習の終わりの通知のオンとオフ, 通知する種類 (完了, 中断, 失敗, 学習の警告, 新しい結果), 確認の間隔, 接続先 (一覧, 切り替え, 削除, 追加), アプリのバージョンを扱う
- **暗い表示と TalkBack**: スマホの暗い表示に合わせ, 色だけに頼らず, アイコンの形と文でも示す. TalkBack (読み上げ) で, 見出し, カード, loss の曲線の要約を読める

## 使い方

### 必要なもの

- Android 10 以上のスマホ (試している機種は Google Pixel 8)
- Mac とスマホの両方にインストールした [Tailscale](https://tailscale.com/) (同じアカウントでログインし, Tailscale の管理画面で MagicDNS を有効にする)
- Mac で動く ML-Studio. `--mobile` を付けた起動のコマンドと, Tailscale の IP と MagicDNS の名前の調べ方は, ML-Studio の [操作ガイドの 11 章](https://github.com/victor-von-pooh/ML-Studio/blob/main/docs/GUIDE.md#11-スマホとつなぐ)にある

### インストールする

インストールの方法は 2 つある. 普段使うには, 署名した APK をインストールする方法が手軽.

- Release の APK をインストールする: 下の「Pixel に Release の APK をインストールする」
- 手元でビルドしてインストールする: 下の「手元でビルドしてインストールする」

### 手元でビルドしてインストールする

ビルドには次のものが必要.

- Android Studio (最新の安定バージョン). Android SDK の Platform 37 (Android 17) は最初のビルドで自動でインストールされる
- JDK 17 以上. Android Studio に入っている JDK (JetBrains Runtime) をそのまま使える
- Mac と接続する USB のケーブル

ターミナルから Gradle を動かすときは, 次の方法で SDK の場所と JDK を指定する.

- SDK の場所: 環境変数 `ANDROID_HOME` に SDK のフォルダを設定するか, リポジトリのルートに `local.properties` を作って `sdk.dir=<SDK のフォルダ>` と書く (Android Studio で一度開くと自動で作られる. 人ごとに違うので git には含めない)
- JDK: 環境変数 `JAVA_HOME` に JDK のフォルダを設定する. Android Studio の JDK は macOS では `Android Studio.app/Contents/jbr/Contents/Home` にある

インストールの手順は次の通り.

1. Pixel の 設定 > デバイス情報 で「ビルド番号」を 7 回タップし, 開発者向けオプションを表示する
2. 設定 > システム > 開発者向けオプション で「USB デバッグ」をオンにする
3. Pixel を USB で Mac に接続する. Pixel に表示される「USB デバッグを許可しますか」のダイアログで「このパソコンからの USB デバッグを常に許可する」にチェックを付けて「許可」をタップする (この Mac を信頼する許可. 表示されないときは USB のケーブルを抜き差しする)
4. ターミナルで `adb devices` を実行し, Pixel の行が `device` と表示されることを確認する (`adb` は Android SDK の platform-tools にある. `unauthorized` と表示されるときは 3 の許可がまだ). Android Studio ではツールバーのデバイスの欄に Pixel の名前が表示される
5. 次のどちらかでインストールする
    - Android Studio でこのリポジトリを開き, ツールバーのデバイスの欄で Pixel を選んで Run (緑の三角) をクリックする
    - ターミナルで `./gradlew installDebug` を実行する

アンインストールするときは, 他のアプリと同じにアイコンを長押ししてアンインストールする.

Release の APK をインストールした後に `installDebug` でインストールし直すと, 署名が違うので失敗する. 先に Pixel の ML-Mobile をアンインストールしてからインストールする (アプリのデータも消える).

### Pixel に Release の APK をインストールする

GitHub の Releases のページに APK が公開されていれば, 次の手順でインストールする. まだ公開されていないときは, 上の「手元でビルドしてインストールする」の手順でインストールする.

1. 手元から USB デバッグでインストールした debug ビルドが Pixel にあるときは, 先にアンインストールする (署名が違うので上書きできない. アプリのデータも消える)
2. Pixel のブラウザーで Releases のページを開き, APK と `.sha256` をダウンロードする (Mac で確認するなら, 同じフォルダで `shasum -a 256 -c ML-Mobile-v1.2.3.apk.sha256`)
3. ダウンロードした APK を開く. 初めてのときは「提供元不明のアプリ」の許可を求められるので, ダウンロードに使ったブラウザー (またはファイル) のアプリに許可を与える. インストールした後は許可を戻してよい
4. 次からの Release は同じ鍵で署名するので, 前のバージョンに上書きでインストールできる

### 接続する

インストールした後は, Pixel のアプリの一覧の「ML-Mobile」から開く. Mac の ML-Studio を `--mobile` 付きで起動し (起動のコマンドと, Tailscale の IP と MagicDNS の名前の調べ方は ML-Studio の [操作ガイドの 11 章](https://github.com/victor-von-pooh/ML-Studio/blob/main/docs/GUIDE.md#11-スマホとつなぐ)にある), Mac のターミナルに表示された QR コードをアプリの「QR コードを読み取る」で読み取ると接続できる. 手順と, 画面の順の使い方は [docs/GUIDE.md](docs/GUIDE.md) にある.

### 家の外から使う

家の Wi-Fi の外 (モバイル回線や別の Wi-Fi) からも, Tailscale を経由すれば家の中と同じように接続できる. ML-Studio は Tailscale の中でだけ待ち受けるので, ルーターの設定は必要ない.

用語は次の通り.

- tailnet: 同じアカウントで接続する自分の機器の集まり
- MagicDNS: IP の代わりに `<名前>.ts.net` で機器を呼べる機能
- IP: 機器の番号

1. Mac と Pixel 8 に Tailscale をインストールし, 同じアカウントでログインして同じ tailnet に参加させる. Mac は Tailscale の[公式の案内](https://tailscale.com/docs/how-to/quickstart)の手順でインストールし, Pixel 8 は Play ストアの「Tailscale」をインストールする
2. Tailscale の Web の管理画面 (ブラウザーで Tailscale のサイトにログインして開く) の DNS の項目で, MagicDNS を有効にする (公式の[案内](https://tailscale.com/docs/features/magicdns)). ML-Mobile は `.ts.net` で終わる名前 (`<Mac の名前>.<tailnet の名前>.ts.net`) にだけ接続する. このため MagicDNS が必要
3. Mac の画面上部のメニューバーにある Tailscale のアイコンを開き, この Mac の IP (`100.` で始まる) と MagicDNS の名前を確認する
4. ML-Studio を次のコマンドで起動する. `--mobile` を付けないと, ML-Mobile 向けの API が有効にならない. `--mobile` を付けずに `--mobile-host` を渡すと, 起動できない. コマンドの書き方は ML-Studio の [操作ガイドの 11 章](https://github.com/victor-von-pooh/ML-Studio/blob/main/docs/GUIDE.md#11-スマホとつなぐ)にそろえている

    ```sh
    make serve ARGS="--mobile --host 100.x.y.z --mobile-host <名前>.ts.net"
    ```

    - `--host`: 3 で確認した IP
    - `--mobile-host`: 3 で確認した MagicDNS の名前. `.ts.net` で終わる名前だけ受け付け, `100.` で始まる IP は渡せない
5. 家の中で, Pixel 8 の Tailscale を接続した状態で, Mac のターミナルに表示された QR コードを Pixel 8 の「QR コードを読み取る」で読み取る. 一度接続すれば, 次からは QR コードなしで接続できる
6. Pixel 8 の Wi-Fi をオフにし, モバイル回線にする. Tailscale が接続されていることを確認してから, 「問題」「学習」「結果」「写真」のタブを開いて使えることを確認する

次の点に注意する.

- ML-Studio のポートを, ルーターのポート開放などでインターネットに公開しない. ML-Studio は Tailscale の IP だけで待ち受け, 外からは Tailscale を通してだけ届く
- ML-Mobile は `http` の通信を `ts.net` の宛先にだけ許す. Tailscale の通信は暗号化されるので, この `http` の内容が, 暗号化されないままインターネットに流れることはない
- tailnet に参加させる端末と人は, 自分のものだけにする (必要なら Tailscale の ACL で絞る). ポートにはそれらの端末からも届き, 守っているのはトークンだけであるため
- QR コードの接続コードは 5 分で期限が切れ, 1 回しか使えない. 人に見せず, 写真に撮って残さない. 期限が切れたときは, Mac のターミナルで Enter を押して QR コードを表示し直す. Enter が効かないときは ML-Studio を起動し直す
- Mac がスリープしているときは, 接続できない. ML-Studio を起動し直したときは, 新しい QR コードを読み取る
- 接続できないときは, Pixel 8 の Tailscale がオンで, DNS を使う設定になっているかを確認する
- Tailscale の画面の名前や操作は変わることがある. 迷ったときは Tailscale の[公式の文書](https://tailscale.com/docs)を見る

実機で行う確認の手順は [docs/DEVICE_CHECK.md](docs/DEVICE_CHECK.md) の 9 章にある.

## 文書

| ファイル | 中身 |
| --- | --- |
| [docs/GUIDE.md](docs/GUIDE.md) | 画面の順の操作ガイド. 接続するところから, 4 つのタブ, 通知とウィジェット, 設定まで. 最後の章が「困ったとき」 |
| [docs/DESIGN.md](docs/DESIGN.md) | 今の設計と決まり |
| [TODO.md](TODO.md) | まだやっていないこと |
| [CLAUDE.md](CLAUDE.md) | 進め方と書き方の決まり |

## 開発

```sh
# 検査 (Android lint), 単体テスト, ビルド (CI の android ジョブの中心. CI は画面のテストのビルドも行う)
./gradlew lint verifyRoborazziDebug assembleDebug

# 画面のテスト (接続した実機かエミュレータの上で動く. CI の android-ui も同じテストを実行する)
./gradlew connectedDebugAndroidTest
```

- ライブラリのバージョンは `gradle/libs.versions.toml` にまとめる
- 単体テストは `app/src/test`, 画面のテストは `app/src/androidTest` に置く
- 進め方と決まりは [CLAUDE.md](CLAUDE.md), まだやっていないことは [TODO.md](TODO.md) に置く

CI (GitHub Actions) は次のジョブで動く.

- android: Android lint, 単体テスト, スクリーンショットの比較, debug ビルド. 画面のテストはビルドまで行う
- android-ui: エミュレータを起動して画面のテスト (Compose の UI テスト) を実行する. カメラと Tailscale のように実機でしか確認できないものは含まない
- studio-e2e: 本物の ML-Studio を起動し, エミュレータの ML-Mobile から接続して 4 つのタブ (問題, 学習, 結果, 写真) を一通り操作する. 接続コードの交換と API の約束が ML-Studio と合っているかを確認する. CI には Tailscale が無いので, この試験だけは ML-Studio をテスト用に手元のネットワーク (127.0.0.1) で待ち受けさせる

PR では, 最初の changes のジョブが変えたファイルを見て, 要らないジョブを飛ばす (決まりは `.github/changes.sh`). 文書だけの PR では 3 つとも飛ばす. `app/src/test` だけを変えた PR では android だけを流す. main への push と手で動かしたときは全てを流す.

## 署名した APK を配布する (Release)

タグ (`v1.2.3` の形) を push すると, GitHub Actions が署名した APK をビルドして GitHub Release に公開する. 手元の `assembleDebug` と CI は署名の鍵なしで動く. 鍵が必要なのは Release を作るときだけ.

### 署名の鍵を作って登録する (最初の 1 回)

1. 鍵を作る. 名前や所属は仮の値でよい. パスワードは自分で決めて記録する (`keytool` は Android Studio に付いている JDK の `bin` にある)

    ```sh
    keytool -genkeypair -v -keystore release.keystore -alias mlmobile \
      -keyalg RSA -keysize 4096 -validity 10000 \
      -dname "CN=ML-Mobile, O=Example"
    ```

2. 鍵のファイル (`release.keystore`) とパスワードは, パスワード管理アプリなど git の外に保管し, 2 か所以上に置く. 鍵を無くすと, 同じアプリとして更新できなくなる (署名が違う APK は上書きでインストールできず, アンインストールしてからインストールし直すことになり, アプリのデータも消える). `*.keystore` と `*.jks` は `.gitignore` に書いてあるが, リポジトリに含めないよう気を付ける
3. 鍵を base64 の 1 行にして, GitHub の secrets に登録する. `gh` はログイン済みにし, このリポジトリのフォルダで実行するか, どこでも動くよう `-R victor-von-pooh/ML-Mobile` を付ける. 今の keytool (PKCS12) では鍵のパスワードがファイルのパスワードと同じになるので, `ANDROID_KEY_PASSWORD` にも同じパスワードを設定する

    ```sh
    base64 -i release.keystore | tr -d '\n' | gh secret set ANDROID_KEYSTORE_BASE64
    gh secret set ANDROID_KEYSTORE_PASSWORD   # 鍵のファイルのパスワードを入力する
    gh secret set ANDROID_KEY_ALIAS           # 上の例では mlmobile
    gh secret set ANDROID_KEY_PASSWORD        # 上と同じパスワードを入力する
    ```

4. 登録後, `release.keystore` のファイルはバックアップを残した上で手元のフォルダから削除する

### Release を作る

```sh
git switch main && git pull
git tag v0.1.0
git push origin v0.1.0
```

- タグは `v` の後ろに `主.副.修` の 3 つの数 (副と修は 99 以下) を付ける. 形が合わないと workflow は動かない
- バージョン名はタグから決まる (`v1.2.3` は `1.2.3`). バージョン番号 (versionCode) は `主 × 10000 + 副 × 100 + 修` で, 新しいタグほど大きくなる
- 同じタグでやり直すと Release が既にあって失敗する. GitHub で Release とタグを削除し (`git push origin :refs/tags/v0.1.0` と手元の `git tag -d v0.1.0`), 打ち直す
- タグは `v0.0.0` にできない (バージョン番号が 0 になるため)
- 鍵が登録されていないと, 「署名の鍵が登録されていません」と表示されて止まる
- Actions の画面から手動で実行する (workflow_dispatch) と, secrets が揃っているかの確認だけが実行される. 鍵を使う step はタグのときだけ実行される
- 進捗は GitHub の Actions で見る. 終わると Releases に APK (`ML-Mobile-v1.2.3.apk`) と SHA-256 の値 (`.sha256`) が並ぶ

## ライセンス

MIT
