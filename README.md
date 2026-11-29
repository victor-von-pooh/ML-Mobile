# ML-Mobile

[ML-Studio](https://github.com/victor-von-pooh/ML-Studio) をスマホから使う Android のアプリ. Mac で動く ML-Studio (殻) に家の中や外からつなぎ, 問題の進みや学習の進み具合, 結果の要約を見たり, 写真で推論を試したりする. 問題の設定やモデルの組み立てのような作る作業は Mac の ML-Studio で行う.

アプリの画面に出る名前は「ML Studio」. 殻とはスマホ用の版付きの API でつなぎ, つなぐ道は Tailscale (VPN) を前提にする (殻をインターネットに直に出さないため). 設計は [docs/DESIGN.md](docs/DESIGN.md) にまとめる.

## 必要なもの

- Android Studio (今の安定版). Android SDK の Platform 37 (Android 17) は組み立ての最初に自動で入る
- JDK 17 以上. Android Studio に入っている JDK (JetBrains Runtime) をそのまま使える
- Android 10 以上の Android の端末 (試している端末は Google Pixel 8) と, Mac とつなぐ USB のケーブル

端末から Gradle を動かすときは, 次のどちらかで SDK の場所と JDK を教える.

- SDK の場所: 環境変数 `ANDROID_HOME` に SDK のフォルダを入れるか, リポジトリの根に `local.properties` を作って `sdk.dir=<SDK のフォルダ>` と書く (Android Studio で一度開くと自動で作られる. 人ごとに違うので git には入れない)
- JDK: 環境変数 `JAVA_HOME` に JDK のフォルダを入れる. Android Studio の JDK は macOS では `Android Studio.app/Contents/jbr/Contents/Home` にある

## 手元の Pixel への入れ方

1. Pixel の 設定 > デバイス情報 で「ビルド番号」を 7 回押し, 開発者向けオプションを出す
2. 設定 > システム > 開発者向けオプション で「USB デバッグ」を入れる
3. Pixel を USB で Mac につなぎ, Pixel に出る「USB デバッグを許可しますか」で許可する
4. 次のどちらかで入れる
    - Android Studio でこのリポジトリを開き, 上の帯の端末の欄で Pixel を選んで Run (緑の三角) を押す
    - 端末で `./gradlew installDebug` を動かす

入れた後は, Pixel のアプリの一覧の「ML Studio」から開く. 消すときは, 他のアプリと同じにアイコンを長押しして消す.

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
