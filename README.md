# ML-Mobile

[ML-Studio](https://github.com/victor-von-pooh/ML-Studio) をスマホから使う Android のアプリ. Mac で動く ML-Studio に家の中や外からつなぎ, 問題の進みや学習の進み具合, 結果の要約を見たり, 写真で推論を試したりする. 問題の設定やモデルの組み立てのような作る作業は Mac の ML-Studio で行う.

アプリの画面に出る名前は「ML-Mobile」. アプリは ML-Studio とスマホ用の版付きの API でつなぎ, つなぐ道は Tailscale (VPN) を前提にする (ML-Studio をインターネットに直に出さないため). 設計は [docs/DESIGN.md](docs/DESIGN.md) にまとめる.

## 必要なもの

- Android Studio (今の安定版). Android SDK の Platform 37 (Android 17) は組み立ての最初に自動で入る
- JDK 17 以上. Android Studio に入っている JDK (JetBrains Runtime) をそのまま使える
- Android 10 以上の Android の端末 (試している端末は Google Pixel 8) と, Mac とつなぐ USB のケーブル

ターミナルから Gradle を動かすときは, 次のどちらかで SDK の場所と JDK を教える.

- SDK の場所: 環境変数 `ANDROID_HOME` に SDK のフォルダを入れるか, リポジトリの根に `local.properties` を作って `sdk.dir=<SDK のフォルダ>` と書く (Android Studio で一度開くと自動で作られる. 人ごとに違うので git には入れない)
- JDK: 環境変数 `JAVA_HOME` に JDK のフォルダを入れる. Android Studio の JDK は macOS では `Android Studio.app/Contents/jbr/Contents/Home` にある

## 手元の Pixel への入れ方

1. Pixel の 設定 > デバイス情報 で「ビルド番号」を 7 回押し, 開発者向けオプションを出す
2. 設定 > システム > 開発者向けオプション で「USB デバッグ」を入れる
3. Pixel を USB で Mac につなぐ. Pixel に出る「USB デバッグを許可しますか」の窓で「このパソコンからの USB デバッグを常に許可する」に印を付けて「許可」を押す (この Mac を信頼する許可. 出ないときは USB のケーブルを抜き差しする)
4. ターミナルで `adb devices` を動かし, Pixel の行が `device` で出るのを確かめる (`adb` は Android SDK の platform-tools にある. `unauthorized` と出るときは 3 の許可がまだ). Android Studio では上の帯の端末の欄に Pixel の名前が出る
5. 次のどちらかで入れる
    - Android Studio でこのリポジトリを開き, 上の帯の端末の欄で Pixel を選んで Run (緑の三角) を押す
    - ターミナルで `./gradlew installDebug` を動かす

入れた後は, Pixel のアプリの一覧の「ML-Mobile」から開く. 消すときは, 他のアプリと同じにアイコンを長押しして消す.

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

- タグは `v` の後ろに `主.副.修` の 3 つの数 (副と修は 99 以下) を付ける. 形が違うと workflow は止まる
- 版の名前はタグから決まる (`v1.2.3` は `1.2.3`). 版の番号 (versionCode) は `主 × 10000 + 副 × 100 + 修` で, 新しいタグほど大きくなる
- 同じタグでやり直すと Release が既にあって失敗する. GitHub で Release とタグを消し (`git push origin :refs/tags/v0.1.0` と手元の `git tag -d v0.1.0`), 打ち直す
- タグは `v0.0.0` にできない (版の番号が 0 になるため)
- 鍵が登録されていないと, 「署名の鍵が登録されていません」と出て止まる
- Actions の画面から手で動かす (workflow_dispatch) と, secrets が揃っているかの確認だけが動く. 鍵を使う step はタグのときだけ動く
- 進み具合は GitHub の Actions で見る. 終わると Releases に APK (`ML-Mobile-v1.2.3.apk`) と SHA-256 の値 (`.sha256`) が並ぶ

### Pixel に Release の APK を入れる

1. Pixel のブラウザーで GitHub の Releases を開き, APK と `.sha256` をダウンロードする (Mac で確かめるなら, 同じフォルダで `shasum -a 256 -c ML-Mobile-v1.2.3.apk.sha256`)
2. ダウンロードした APK を開く. 初めてのときは「提供元不明のアプリ」の許可を求められるので, ダウンロードしたブラウザー (またはファイル) のアプリに許可を出す. 入れた後は許可を戻してよい
3. 同じ鍵の署名なので, 前の版の上に上書きで入る. 手元の USB デバッグで入れた debug の版とは署名が違うため, 先に消してから入れる

## ML-Studio とつなぐ

1. Mac と Pixel に Tailscale を入れて同じ tailnet につなぎ, Tailscale の管理画面で MagicDNS を入れる
2. Mac で ML-Studio を `ml-studio --mobile --host <Mac の Tailscale の IP> --mobile-host <Mac の MagicDNS の名前>` で起動する. 端末に QR コードが出る
3. ML-Mobile の「QR コードを読む」で, 端末の QR コードを読む. つながると ML-Studio の名前と版が出るので, 「問題を見る」で進む

QR コードには, 5 分で切れて 1 回だけ使える接続コードが入っている (スマホ用のトークンは載らない). ML-Mobile は接続コードをトークンと交換し, つながったときにトークンを覚える. 期限が切れたときや, 「QR コードの中の接続コードが使えません」と出たときは, Mac の端末で Enter を押して QR コードを出し直し, 読み直す. Enter が効かないときは ML-Studio を起動し直す. ML-Studio を起動し直した後も, 新しい QR コードを読み直す. 細かい決まりは ML-Studio の docs/DESIGN.md の「スマホ用の API」の「起動と QR コード」にある.

## 開発

```sh
# 検査 (Android lint), 単体テスト, 組み立て (CI と同じ)
./gradlew lint testDebugUnitTest assembleDebug

# 画面のテスト (つないだ端末かエミュレータの上で動く. CI では回さない)
./gradlew connectedDebugAndroidTest
```

- 版は `gradle/libs.versions.toml` にまとめる
- 単体テストは `app/src/test`, 画面のテストは `app/src/androidTest` に置く
- 進め方と決まりは [CLAUDE.md](CLAUDE.md), まだやっていないことは [TODO.md](TODO.md) に置く

## ライセンス

MIT
