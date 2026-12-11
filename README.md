# Android GUI for [WireGuard](https://www.wireguard.com/)

**[Download from the Play Store](https://play.google.com/store/apps/details?id=com.wireguard.android)**

This is an Android GUI for [WireGuard](https://www.wireguard.com/). It [opportunistically uses the kernel implementation](https://git.zx2c4.com/android_kernel_wireguard/about/), and falls back to using the non-root [userspace implementation](https://git.zx2c4.com/wireguard-go/about/).

## このフォークについて

WireGuard for Android 1.0.20260315 をベースに、トンネル名の日本語・絵文字、
一覧のドラッグによる並び替え、詳細画面のピア欄の下からのQRコード表示と
`.conf` 出力を追加しています。

スマートフォンでは、ZIPをインポートする際に個別追加とグループ化を選べます。
グループを開くと国から接続先を選べます。国が分からない接続先ばかりの場合は接続先を直接表示します。
グループのスイッチは前回の接続先を使い、「詳細」から現在または前回の接続先を開けます。
グループは個別トンネルと同じ一覧で並び替えられ、設定を選んで別のZIPに書き出せます。

公式版と同じ端末にインストールできます。設定を移す場合は、公式版の設定画面で
トンネルをZIPにエクスポートし、このアプリの一覧で「＋」からファイルを読み込んでください。
クイック設定には、このアプリのタイルを追加してください。

試用版APKは、サブモジュールを含めて取得し、`./gradlew :ui:assembleDebug` でビルドできます。

## Building

```
$ git clone --recurse-submodules https://git.zx2c4.com/wireguard-android
$ cd wireguard-android
$ ./gradlew assembleRelease
```

macOS users may need [flock(1)](https://github.com/discoteq/flock).

## Embedding

The tunnel library is [on Maven Central](https://search.maven.org/artifact/com.wireguard.android/tunnel), alongside [extensive class library documentation](https://javadoc.io/doc/com.wireguard.android/tunnel).

```
implementation 'com.wireguard.android:tunnel:$wireguardTunnelVersion'
```

The library makes use of Java 8 features, so be sure to support those in your gradle configuration with [desugaring](https://developer.android.com/studio/write/java8-support#library-desugaring):

```
compileOptions {
    sourceCompatibility JavaVersion.VERSION_17
    targetCompatibility JavaVersion.VERSION_17
    coreLibraryDesugaringEnabled = true
}
dependencies {
    coreLibraryDesugaring "com.android.tools:desugar_jdk_libs:2.0.3"
}
```

## Translating

Please help us translate the app into several languages on [our translation platform](https://crowdin.com/project/WireGuard).
