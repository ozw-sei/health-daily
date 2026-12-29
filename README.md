# 日次ヘルス

個人用のサイドロード Android アプリです。Health Connect に入っているその日の歩数、距離、消費カロリー、睡眠、心拍、心拍変動、運動、体重、体脂肪、食事、水分を読み、JSON で webhook に POST します。1日分の中身は `health-daily/v1`（タイムゾーン `Asia/Tokyo`）のまま、同期で送る日は `health-daily/v1-batch` にまとめます。1回の POST は最大3日で、古い日から順に送ります。その JSON が 16 KiB を超えるときは、そのまとまりをさらに分けます。Play ストアには出しません。

取れなかった項目は `null` のまま送ります。権限が一部だけのときも、Health Connect が無いときも、送れる分だけ送ります。睡眠は、その日（日本時間）に終わったセッションです。自動送信は毎日 21:00（Asia/Tokyo）です。失敗したヘルスの日と、まだ Drive に上がっていない位置の日は、成功するまで端末内のキューに残します。

位置の記録は別系統です。オンにすると約5分ごとに端末内へ点を残し、約3時間ごとに自分の Google Drive へ、日本時間の日付ごとの JSONL を上げます。位置は webhook には送りません。

## リクエストの形

1回の POST は最大3日です。今日と昨日の手動送信は1日なので POST は1回です。21:00 の自動送信は、その日とキューに残っている失敗日をまとめて送ります。過去7日や指定期間の再送は、古い日から最大3日ずつに分けて順番に送ります。1日分が大きく、3日まとめると 16 KiB を超えるときは、さらに少ない日数になります。ボディは次の形です。

```json
{
  "schema": "health-daily/v1-batch",
  "days": [
    {
      "schema": "health-daily/v1",
      "date": "2026-10-18",
      "timezone": "Asia/Tokyo",
      "steps": 8123
    }
  ]
}
```

上の日オブジェクトは形を短くしたものです。実際の各要素は、これまで1日ずつ送っていた `health-daily/v1` と同じフィールドをすべて含み、`schema` も `health-daily/v1` のままです。取れなかった項目は `null` です。受信側は `days` の要素を、中身を変えずに1日分として保存できます。

- 送る日が1日でも、このバッチ形式を使います。
- `days` は `date` の昇順です。POST も古い日付から順に送ります。
- 同じ同期に同じ日付が複数あるときは1件にまとめ、後から用意したデータを残します。
- まず最大3日（`MAX_BATCH_DAYS`）ずつ区切ります。日付の昇順のまま、先頭から3日、次の3日、という順です。
- そのボディ（UTF-8）が 16 KiB（`MAX_BATCH_BYTES` = 16×1024 バイト）を超えるときは、その3日の中だけをさらに分け、1日まで小さくします。1日分だけで上限を超える場合は、その1日を単独で送ります。次の3日枠の日を前の枠へ戻して詰め直すことはしません。
- URL、認証ヘッダー、各日の `health-daily/v1` の中身は変えません。
- POST は1件ずつ順番に送ります。1件が失敗しても残りの POST は送ります。自動送信の再試行は、これまでどおり失敗したリクエスト単位です（通信失敗、HTTP 408、429、5xx を WorkManager が指数バックオフでやり直します）。1件の POST にまとめた日をばらしてやり直すことはしません。
- 21:00 の自動送信は、その日に加えて、キューに残っている失敗日も古い順に送ります。WorkManager の再試行を使い切っても、失敗日は捨てません。

## 失敗キューと再送

送信に失敗したヘルスの日と、Drive にまだ上がっていない位置の日は、アプリ専用の `failed-sends.txt` に残します。画面の「失敗した送信」に、日付、HTTP ステータス、最後のエラー（HTTP の本文または例外メッセージ）が出ます。バックアップには含めません。位置は webhook には送りません。

- **失敗分をまとめて再送** は、キューにあるヘルスの日を既存の分割ルール（最大3日、16 KiB、古い日から）で送り、続けて未アップロードの位置日を Drive へ上げます。
- **この期間のヘルスを再送** は、開始日と終了日（`YYYY-MM-DD`）を指定して、そのあいだのヘルスだけを送ります。初期値は20日前から昨日です。たとえば `2026-12-09` から `2026-12-28` を指定できます。
- Health Connect は、履歴の読み取りを許可していないと、原則として直近30日より前を返しません。許可が無いときは、読めない日を空の JSON で送らず、キューに理由を残します。30日より前を再送するときは、権限リクエストで履歴の読み取りを許可してください。
- 通信失敗や 5xx は、これまでどおり WorkManager がやり直します。やり直しの上限に達したあともキューは残り、接続できるときに再度送ります。

## Actions の成果物から入れる

動作確認用のデバッグ APK です。実行のたびに別のデバッグ鍵で署名されるので、更新には使えません。インストールと更新は「リリース」です。

1. このリポジトリの **Actions** を開きます。
2. ワークフロー **Build debug APK** の、成功した実行を開きます。
3. 成果物 **health-daily-debug-apk** をダウンロードし、中の APK を端末へ転送します。
4. 提供元不明アプリのインストールを許可し、APK を入れます。

`main` への push、pull request、手動実行（workflow_dispatch）でデバッグ APK が作られます。署名のシークレットは要りません。

## リリース

Obtainium は、このリポジトリの GitHub Releases を追跡してインストールと更新をします。

1. `main` の履歴に含まれるコミットへ、タグ `vX.Y.Z`（例: `v1.2.3`）を打ちます。
2. そのタグを push します。
3. ワークフローが、タグの付いたコミットがデフォルトブランチの履歴に含まれることを確認し、通常の Release を作ります。履歴に無いタグは失敗します。

このアプリは本番用です。`vX.Y.Z` は通常リリースです。`vX.Y.Z-beta.N` はプレリリース用の形式ですが、このリポジトリでは使わず、そのタグは失敗します。

付くファイルは `health-daily-vX.Y.Z.apk` と `health-daily-vX.Y.Z.apk.sha256`（`sha256sum` の形式）だけです。

`versionName` はタグから先頭の `v` を除いた値です。`versionCode` は `X*1000000 + Y*10000 + Z*100 + 99` です。どちらも CI が渡すので、リリースのたびにソースは書き換えません。手元のビルドは versionName `1.0.0`、versionCode `1` のままです。

署名鍵は Actions のシークレット `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` です。どれか無いとリリースは失敗します。デバッグ鍵にはフォールバックしません。キーストアはリポジトリに入れません。

## 位置の記録

設定画面の「位置を記録する」をオンにすると、前景サービスが balanced power の位置を約5分間隔で取り、アプリ専用領域の日次 JSONL に追記します。各行は次の形です。座標の実例はリポジトリに置きません。

```json
{"timestamp":"2026-12-29T14:30:00+09:00","lat":35.0,"lon":139.0,"accuracy_m":12.5,"provider":"fused"}
```

`speed_mps` は端末が速度を返したときだけ付きます。同じ日本時間の日の再アップロードは、Drive 上の `YYYY-MM-DD.jsonl` を置き換えます。ファイルは `health-daily/location/` に作ります。アップロードが確認できるまで端末内の点は残し、アップロード済みの日は 14 日後に端末から消します。未アップロードの日は消しません。

Drive の権限は `https://www.googleapis.com/auth/drive.file` だけです。アプリが作ったファイル以外は見えません。アクセストークンは保存せず、アップロードのたびに Google Play 開発者サービスから取ります。

電池のため、位置は高精度 GPS ではなく balanced power を使い、最大約10分までまとめて受け取ります。Doze やプロセス終了のあとは、15分ごとの watchdog と再起動後の再開で記録を続けます。画面には最終記録時刻と最終アップロード時刻が出ます。

### Google Cloud で OAuth クライアントを作る

アプリにクライアント ID や秘密鍵は入れません。所有者の Google アカウントで、次を一度だけ行います。

1. [Google Cloud Console](https://console.cloud.google.com/) でプロジェクトを作るか、既存のプロジェクトを開きます。
2. **API とサービス** → **ライブラリ** で **Google Drive API** を有効にします。
3. **Google Auth Platform**（以前の OAuth 同意画面）を開きます。User type は **外部** で構いません。公開ステータスが **テスト** のあいだは、使う Google アカウントをテストユーザーに追加します。
4. データアクセス（スコープ）に `https://www.googleapis.com/auth/drive.file` を追加します。`drive` や `drive.readonly` は付けません。
5. **クライアント** で **Android** クライアントを作ります。パッケージ名は `jp.healthsync.daily` です。
6. SHA-1 を入れます。リリース APK を入れるなら、リリース用キーストアの SHA-1 です。

```bash
keytool -list -v -keystore /path/to/release.keystore -alias YOUR_ALIAS
```

Actions のデバッグ APK は実行ごとにデバッグ鍵が変わるので、Drive 接続の確認には向きません。手元の debug ビルドで試すときは、その debug.keystore の SHA-1 を別クライアントとして追加します。

```bash
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
```

7. ウェブアプリケーションのクライアント ID は、このアプリの端末内アップロードには不要です。バックエンドもリフレッシュトークンも使いません。

### 端末での許可

1. アプリを開き、「位置を記録する」をオンにします。
2. 位置情報を許可します。可能なら正確な位置を選びます。
3. 通知の許可を求められたら許可します。記録中は常駐通知が出ます。
4. 「位置情報を常に許可する」から、アプリの権限で位置を **常に許可** にします。Android 11 以降は設定画面で選びます。
5. 「Google Drive に接続」を押し、自分のアカウントで `drive.file` を許可します。
6. 必要なら電池の最適化からこのアプリを外します。外さないと、メーカーによっては記録やアップロードが遅れます。
7. 「今すぐアップロード」で、Drive に `health-daily/location/YYYY-MM-DD.jsonl` ができることを確認します。

## 設定はアプリの中で入れる

Webhook の URL と `Authorization` ヘッダーは、このリポジトリには入っていません。インストールしたあと、アプリの設定画面で入力します。値は端末内の暗号化ストレージに保存され、ソースや送信ログには残りません。

- URL は実行時に貼ります。
- ヘッダー名の初期値は `Authorization` です。受信側が別の名前を指定したときだけ変えます。
- ヘッダー値は、渡された文字列をそのまま貼ります。アプリは接頭辞を足したり削ったりしません。空ならヘッダー自体を送りません。

## 手元でビルドする

JDK 17 以上と Android SDK（platform `android-37.2`、build-tools `36.0.0`）が必要です。SDK の場所は環境変数 `ANDROID_HOME` か、gitignore 済みの `local.properties`（`sdk.dir`）で指定します。

```bash
./gradlew test
./gradlew assembleDebug
```

APK は `app/build/outputs/apk/debug/app-debug.apk` にできます。

リリース署名は、次の四つが環境変数か Gradle プロパティ（`-P`）で揃ったときだけ付きます。`ANDROID_KEYSTORE_PATH`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` です。無いときの `assembleRelease` は未署名のままです。`versionName` と `versionCode` は `-PversionName=` と `-PversionCode=`、または環境変数 `VERSION_NAME` と `VERSION_CODE` で上書きできます。
