# 実機なし検証（Pre-delivery UI verification）

このプロジェクトの交付前チェックの正本。方針は AGENTS.md の
「Pre-delivery UI verification standard — no emulator」：この VM には
KVM が無くエミュレータは使えないので、画面は JVM 上で描いて確かめる。
身体感覚が要る確認（カメラの見え方、ピンの位置一致、TalkBack の
読み上げ等）は従来どおり実機待ち行列の領分で、ここでは扱わない。

## 何が入っているか

| 層 | 道具 | 対象 |
|---|---|---|
| スクリーンショットテスト | Robolectric 4.14.1（GraphicsMode NATIVE）＋ Roborazzi 1.35.0 | 主要4画面＋結果シート（下表） |
| 画面遷移・状態保持テスト | Robolectric ＋ Compose テスト（`MainActivityNavigationTest`） | 実 MainActivity のタブ遷移、作る画面の下書き保持（R2-6） |
| 純粋ロジック単体テスト | JUnit 4（従来どおり） | CodeClassifier / QrFactory / Store の剪定 / AppearanceTracker（自動保存の出現単位重複防止、v0.4.2 で追加） |

バージョンはこの VM のミラーが持つものに固定した
（Robolectric 4.14.1 = SDK 35 の android-all、compose BOM 2024.12.01
の ui-test-junit4 1.7.6）。

### スクリーンショットのカバー範囲

`app/src/test/java/app/qrikkiyomi/ScreenScreenshotTest.kt`、
golden は `app/src/test/screenshots/`。

| ファイル | 画面・状態 |
|---|---|
| `scan_permission.png` | スキャン：カメラ許可前の案内（起動直後の画面。v0.5.0 で連続スキャンのモード帯が加わった） |
| `scan_image_mode.png` | スキャン：画像モード（画像＋ピン2件＋結果リスト、Wi-Fi パスワード伏字を含む） |
| `scan_ledger_active.png` | スキャン：連続モード作業中（SessionCounter＋台帳リスト＋読み済みの警告。プレビュー部は許可案内で代替） |
| `ledger_list.png` | 台帳一覧：終了済み1件＋未終了1件 |
| `ledger_detail.png` | 台帳詳細：種類ごとの個数＋切り替え＋CSV 書き出し |
| `create_url.png` | 作る：URL 入力済み（ライブプレビュー付き） |
| `library_empty.png` | 宝箱：0件の空案内 |
| `library_entries.png` | 宝箱：作成1件＋読取2件（お気に入り・フォルダ・メモあり） |
| `settings.png` | 設定：初期値＋保存3件（v0.5.0 で「連続スキャンで重複を警告」が加わり、v0.9.0 で「読み済みを知らせる」に改めた） |
| `result_short_url.png` | 結果シート：短縮 URL（ホスト確認＋警告バナー） |
| `result_barcode.png` | 結果シート：商品バーコード（QR は作り直したものだと添える、v0.6.0） |
| `result_malformed_host.png` | 結果シート：表記のおかしいドメインへの強い警告（v0.6.0） |
| `ledger_entry.png` | 台帳の行を開いた中（全文と削除、v0.7.0） |
| `large_text_ledger_active.png` | 連続スキャン：幅320dp・文字200%・1234件（v0.7.0） |
| `ledger_detail_once.png` | 台帳詳細：「同じものは1回だけ」。個数の一覧は出ない（v0.10.0） |
| `large_text_ledger_detail.png` | 台帳詳細：未終了、幅320dp・文字200%（v0.10.0） |
| `detection_pins.png` | 映像に重ねる印：番号2桁・3桁、数に入っていない輪（v0.11.0） |
| `ledger_diff.png`・`large_text_ledger_diff.png` | ほかの台帳と比べた結果：標準・幅320dp 文字200%（v0.14.0） |
| `scan_ledger_picture.png` | 連続モード作業中に写真を見ているところ：足す件数と読み済みの印（v0.13.0） |
| `scan_ledger_target.png`・`scan_ledger_no_target.png` | 連続モード作業中：予定の件数あり（残り）・なし（v0.12.0） |
| `large_text_ledger_target.png` | 同じく予定を超えたとき：幅320dp・文字200%（v0.12.0） |
| `count_mode_choice.png`・`light_…` | 数え始める前の、数え方の選択（v0.9.0） |
| `onboarding_*.png` | 初回の案内：全13ページ、明るい配色3枚、幅320dp・文字200%の4枚（v0.8.0） |
| `light_*.png` | 明るい配色の4画面（連続スキャン・作る・結果シートは v0.6.0、台帳詳細は v0.7.0） |

- オンボーディング（v0.8.0）は `OnboardingTest` が実 MainActivity で
  全ページを通し、`onboarding_*.png` に撮る。カメラを許可しなかった
  ときの「許可前の案内状態」も従来どおりカバーしている。その先の
  初回ヒントは、カメラがライブでないと出ないため JVM では描けず、
  未カバーのままである。
- カメラのライブ映像そのもの（プレビュー＋実検出ピン）は実カメラが
  要るので JVM では描けない。画像モードで「ピン＋リスト」の描画は
  カバーしている。
- v0.4.7 のインカメ（前面カメラ）も同じく JVM では描けない。前面の
  実景、反転プレビューに対するピンの位置一致、前面でのタップ
  フォーカスの追随は**実機未確認**（実機で最初に確かめる項目は
  「インカメに切り替えて、ピンをコードの真上に置けるか」）。
  ツールバーの「切替」ボタンの描画自体は scan_permission /
  scan_image_mode の golden でカバーしている。
- v0.5.0 の Phase 2（連続スキャン／台帳）：台帳の純粋ロジック
  （重複判定・CSV・JSON 往復）は LedgerTest でカバーし、画面は
  golden 3枚（scan_ledger_active／ledger_list／ledger_detail）を
  追加した。ただし**連続読みの実速度と振動フィードバックの体感は
  JVM では確かめられない**：実カメラでの出現判定の追随、大量件数
  でのリストの滑らかさ、新規1回／重複2連の振動の区別、受付・棚卸し
  の実場面での一連の流れ（開始→連続読み→取り消し→終了→CSV を
  表計算で開く）は**実機未確認**。受け入れテスト T-08（30件連続＋
  重複1件警告＋CSV 文字化けなし）も実機項目として残る。

## 実行方法

```bash
./run-tests.sh          # 全部実行。スクショは golden と照合（verify）
./run-tests.sh record   # golden を撮り直す（画面を変えたら実行し、目視してから確定）
```

- 交付前チェックとして、APK を渡す前に必ず `./run-tests.sh`（verify）
  を通すこと。これが今後の標準手順。
- golden を撮り直したら、画像を実際に開いて崩れ・はみ出しが無いか
  目視してから verify が通ることを確認する（撮りっぱなしで通さない）。

- 通常の Mac／Linux では `./run-tests.sh` が `./gradlew` を使う。作者の
  VM では従来の手順になる（以下）。golden は Linux で撮ったものが
  Mac でも一致する（v0.6.0 で確認）。
- `./gradlew :app:lintDebug` で、対応する最も古い Android に無い API の
  使用を検出する。v0.5.4 では Android 8 の設定画面が落ちる不具合が
  これで見つかる状態だった。
- `./smoke-test.sh <APK>` は、起動中のエミュレータで release APK を動かす。
  カメラの接続、台帳、画像の読み取り、設定、配色変更後の下書きを確かめる。
- 以上を GitHub Actions（`.github/workflows/check.yml`）が、PR と main への
  変更で実行する。smoke は Android 8.0 と 16 で動かす。

### なぜ `gradle test` ではないか（この VM の事情）

- Gradle Test Executor のワーカーデーモンは loopback TCP で通信するが、
  この VM では横取りされて動かない。そこで Gradle でコンパイルまで
  行い、AGP が組み立てたテスト用クラスパス
  （`:app:writeTestRuntimeClasspath` が `app/build/test-runtime-classpath.txt`
  に書き出す）を JUnitCore で直接実行する（従来の純粋テストと同じ方式）。
- 依存解決は `QR_FILE_MIRROR=1` のときミラーのディスクキャッシュを
  file リポジトリとして `--offline` で読む（settings.gradle.kts）。
  HTTP ミラーは複数ビルドで共有すると詰まるための回避策で、通常の
  ビルド（build.sh）は従来どおり HTTP ミラーを使う。
  新しいテスト依存を足すときは、先に curl でキャッシュへ取得する
  （AGENTS.md の file:// ミラーキャッシュ方式）。
- Robolectric の android-all jar は、Java から直接ダウンロード
  できないこの VM ではミラーキャッシュの jar を
  `app/build/robolectric-deps/` へコピーして
  `robolectric.offline=true` で読む。通常のマシンでは Robolectric が
  Maven Central から自動取得するので、この仕掛けは要らない。
- GRADLE_USER_HOME は共有の `~/workspace/tools/gradle-home` ではなく
  プロジェクト内 `.local/gradle-home` を使う（共有ホームのジャーナル
  ロックが他ビルドと競合するため）。
- ビルド直列化ルール（AGENTS.md、2026-11-23）：VM 全体の Gradle／
  Flutter ビルドは同時2本まで。build.sh と run-tests.sh の Gradle
  起動はすべて `~/workspace/tools/with-build-lock.sh`（flock 2枠）
  経由が標準。横展開時は他プロジェクトと順番待ちになるため、
  実行には時間がかかることがある（2026-11-23 の初回セットアップでは
  混雑のため各ランに 10〜30 分を要した）。

### ハマりどころ（2026-11-23 のセットアップで踏んだもの）

- `:app:writeTestRuntimeClasspath`：Test タスクの classpath を
  `inputs.files` に渡すと testDebugUnitTest 自体がタスクグラフに
  入り、動かない Test Executor が実行されて失敗する。compile タスクへ
  明示的に dependsOn し、classpath は doLast で遅延読みすること。
- 純粋テストの org.json は android.jar のスタブ（"not mocked"）に
  当たるため、`org.json:json:20240303` を testImplementation に
  入れて実物を先行させる。
- ML Kit は Robolectric では初期化プロバイダが動かず、ScanScreen の
  組成で `MlKitContext has not been initialized` になる。テスト専用
  Application（`QrTestApplication`）の onCreate で `MlKit.initialize`
  する。サンドボックス再利用で2回目以降は「already initialized」に
  なるので、その例外は握って冪等にする。
- Compose テストルールの ComponentActivity はマニフェストに無いため
  Robolectric が解決できない。スクショは Roborazzi の composable 版
  `captureRoboImage(file) { … }`（自前の登録済み Activity を使う）を
  直接呼ぶ。RoborazziRule 方式は使わない（他プロジェクトの実績でも
  captureRoot 必須エラーで失敗している）。
- スクショ撮影時はテーマ背景の Surface で包むこと。実画面は
  MainActivity の Scaffold が content color を供給するが、単体撮影では
  LocalContentColor が黒のままになり、色指定のない Text が
  黒背景に黒で描かれて見えなくなる（実機の不具合ではない）。
  あわせて修飾子 `-night` でダーク配色に固定し golden を安定させる。

## 直近の実行結果

2026-12-24 v0.16.0（読めた合図の音）：

- 全テスト195件合格、lint エラー0件。設定画面の見本を目視した。
- 鳴らす指示が出ることまでは自動テストで確かめた。実際の聞こえ方は実機で未確認。

2026-12-24 v0.15.0（数えている途中の写真の共有）：

- 全テスト193件合格、lint エラー0件。共有の操作は、エミュレータの通し操作でも確かめる（CI）。

2026-12-24 v0.14.0（台帳どうしの比較）：

- 全テスト193件合格、lint エラー0件。新規2枚を目視した。

2026-12-24 v0.13.0（写真から足す）：

- 全テスト189件合格、lint エラー0件。新規1枚を目視した。
- 端末の画像選択から台帳に足す操作は、エミュレータの通し操作で確かめる（CI）。実機ではまだ確かめていない。

2026-12-24 v0.12.0（予定の件数と残り）：

- 全テスト185件合格、lint エラー0件。変わった見本と新規3枚を目視した。
- 予定の件数を打ち込む操作は、エミュレータの通し操作で確かめる（CI）。

2026-12-24 v0.11.0（映像の番号と、まとめて戻す）：

- 全テスト180件合格、lint エラー0件。変わった見本と新規1枚を目視した。
- 実カメラの映像の上で番号が台帳と一致して見えることは**実機未確認**
  （番号の対応は単体テスト、印の見た目は見本画像で確認）。

2026-12-24 v0.10.0（種類ごとの個数と、その CSV）：

- 全テスト177件合格、lint エラー0件。変わった見本5枚と新規2枚を目視した。
- 画像の上の番号は、最初の描画では出ず、見本に写らないことがあった。
  画像と同時に出るように直し、番号の入った見本に替えた。
- 個数の CSV を表計算で開くことは**未確認**（中身は単体テストで確認）。

2026-12-24 v0.9.0（数え方の選択と、見つけた分から数え始める入口）：

- 全テスト172件合格、lint エラー0件。変わった見本8枚と新規2枚を目視した。
- release ビルドとエミュレータでの通し操作は CI の結果を正とする。
- 実カメラで「この○件から数える」を押したとき、写ったままの分が
  二重に数えられないことは**実機未確認**（規則は単体テストで確認）。

2026-12-24 v0.8.0（初回のオンボーディング。設計は `docs/ONBOARDING.md`）：

- 全テスト165件（従来152件＋新規13件 `OnboardingTest`）。手元では
  164件が合格し、残る1件は `settings.png` のバージョン表記の差だった。
  見本を差し替えたあとの全件合格は、CI の結果を正とする。
- golden は `settings.png` を差し替え、新規20枚を目視した。
- release ビルドと、エミュレータ（API 26・36）での通し操作は CI の
  結果を正とする。`smoke-test.sh` が、試し操作のドラッグ、カメラの
  許可、2回目の起動で案内が出ないことまで動かす。
- 触覚、動きの心地よさ、TalkBack での通し操作は**実機未確認**。
  初めて見る人に伝わるかも**未確認**（聞く内容は設計書の末尾）。

2026-12-23 v0.7.0（デザインの統一。方針は `docs/ART_DIRECTION.md` v1.2）：

- 全テスト：**152件合格**（従来144件＋新規8件：RowTextTest 4件、
  行を開いて削除する操作1件、見本画像3件）。
- golden は既存16枚を撮り直し、新規3枚を加え、画像を目視した。
- lint：エラー0件。警告10件は今回の変更箇所の外。
- release ビルド・エミュレータでの動作は CI の結果を正とする。
- カメラ上のピンの見え方、台帳の行シートと右上メニューの実機での
  使い心地は**実機未確認**。

2026-12-23 v0.6.0（厳しいレビューへの対応。詳細は
`docs/STRICT_REVIEW_2026-12-23.md`）：

- `./run-tests.sh`（verify）相当：**全144件合格**（従来105件＋回帰
  テスト34件＋見本画像5件）。回帰テストのうち9件分は、v0.5.4 で
  失敗することを先に確かめてある。golden は変更5枚と新規5枚を目視した。
- lint・release ビルド・エミュレータでの動作は CI の結果を正とする。
- 実カメラでの読み取り精度・発熱・ピンの一致は**実機未確認**
  （確認する順は上の文書の末尾）。

2026-12-14 v0.5.4（GAP_GAMMA：方針に合う不足分4件を実装。詳細は
`docs/GAP_GAMMA_v1.md`）：

- `./run-tests.sh`（verify）：**全105件合格**（従来92件＋新規13件：
  AutoCopyTest 5件、CodeClassifierTest 追加7件＝URL のスキーム／
  ユーザー情報判定と連絡先住所の抽出、スクショ新規1件）。golden
  は変更3枚を再記録し全枚を目視確認した：
  `settings.png`（「読んだら自動でコピー」トグル、既定オフ＋差分
  説明2事実）、`result_short_url.png`（スキーム分離表示＋末尾の
  QR プレビュー）、新規 `result_contact.png`（住所行＋「住所を
  地図で開く」＋QR プレビュー）。他の8枚はピクセル差分 0。
- リリースビルド成功（`-x lintVitalAnalyzeRelease`、既知の環境
  要因）。apksigner 検証済み（証明書 SHA-256 76a232cb…、従来と
  同一鍵で上書き可）。aapt で versionCode 17／versionName 0.5.4／
  INTERNET 権限なしを確認。APK は `QRいっき読み_17.apk`
  （35,014,048 bytes）。
- 環境メモ：初回の record 実行が /tmp（512MB tmpfs）満杯による
  Kotlin キャッシュ書き込み失敗と、他プロジェクトのビルド並行時の
  メモリ不足による OOM kill で2度中断した。TMPDIR をプロジェクト
  内のディスク側（`.local/tmp`）へ向けることと、並行ビルドの終了を
  待つことで解消。以後の実行は TMPDIR 指定を前提とする。

2026-12-14 v0.5.3（最新化：版上げのみ、コード変更なし）：

- リモート確認：fetch 時点で HEAD = origin/main = 32f9367、未コミット
  変更なし。取り込む新規コミットは無かった。
- `./run-tests.sh`（verify）：**全92件合格**。golden 全10枚すべて
  ピクセル差分 0（changed:false）で照合一致、再記録なし。
- リリースビルド成功（`-x lintVitalAnalyzeRelease`、既知の環境要因）。
  apksigner 検証済み（証明書 SHA-256 76a232cb…、従来と同一鍵で
  上書き可）。aapt で versionCode 16／versionName 0.5.3／INTERNET
  権限なしを確認。APK は `QRいっき読み_16.apk`（35,014,048 bytes）。

2026-11-27 v0.5.0（Phase 2：連続スキャン台帳モード＋CSV）：

- `./run-tests.sh record` → `./run-tests.sh`（verify）：**全91件合格**
  （従来79件＋LedgerTest 9件＋スクショ新規3件）。golden は新規
  `scan_ledger_active.png`／`ledger_list.png`／`ledger_detail.png` を
  登録し、`scan_permission.png`（モード帯の追加）と `settings.png`
  （新トグル「連続スキャンで重複を警告」の追加）を再記録。全枚を
  目視確認し、崩れ・はみ出しなし。台帳詳細では重複チップが
  重複ペアの両行に出ること、台帳一覧では未終了チップが出ることを確認。
- 注意：この回、他チャットのビルドが同じプロジェクトで並行実行され、
  ビルド出力（テストクラス・golden）が巻き戻る干渉が起きた。単独で
  再実行した record／verify はどちらも全件合格。並行実行時は
  `./run-tests.sh` の結果を信用せず、単独で再確認すること。
- リリースビルド成功（`-x lintVitalAnalyzeRelease`、既知の環境要因）。
  apksigner 検証済み（証明書 SHA-256 76a232cb…、v0.4.x と同一鍵で
  上書き可）。aapt で versionCode 13／versionName 0.5.0／INTERNET
  権限なしを確認。実機未確認の範囲は PHASE2_2026-11-27.md と
  MVP_SPEC §12 の注記どおり（連続読みの実速度・振動の体感・
  受け入れテスト T-08）。

2026-11-24 v0.4.2（自動保存オンデテクト＋結果リスト拡大）：

- `./run-tests.sh record` → `./run-tests.sh`（verify）：**全59件合格**
  （従来52件＋AppearanceTrackerTest 7件）。golden の差分は
  `settings.png` のみ（新トグル「スキャンしたら自動で履歴に保存」の
  追加と既存トグルの改名に伴う再記録、目視で崩れ・はみ出しなしを
  確認）。`scan_permission.png`（検出ゼロ＝従来配分）と
  `scan_image_mode.png`（画像モード＝配分変更の対象外）は無変更で
  照合一致。カメラ＋検出ありの新配分（プレビュー：リスト＝2：3）は
  ライブカメラ必須のため JVM では描けず未カバー（実機確認待ち）。
- 注意：この回、初回の record で 11 件失敗した。原因はアプリではなく
  テスト基盤側で、実行時クラスパスの `bundleDebugClassesToRuntimeJar`
  の jar が再生成されず前日分のままだった（新規クラスが
  NoClassDefFoundError）。run-tests.sh の Gradle タスク列に
  `:app:bundleDebugClassesToRuntimeJar` を明示追加して解消済み。
- リリースビルドは `lintVitalAnalyzeRelease` が SDK android-37.2 の
  版文字列で落ちる既知の環境要因のため `-x lintVitalAnalyzeRelease`
  で除外して成功（アプリ側の問題ではない）。

2026-11-23 初回セットアップ（v0.4.0 のコードに対して実施）：

- `./run-tests.sh record`：**全52件合格**（既存42件＋スクショ7件＋
  遷移3件）。内訳：CodeClassifierTest 21件／QrFactoryTest 16件／
  StorePruneTest 5件／ScreenScreenshotTest 7件／
  MainActivityNavigationTest 3件。所要 94 秒（JUnitCore 部分）。
- golden 7枚を生成し、全枚を目視確認した：レイアウト崩壊・
  はみ出し・見切れなし。確認できた要点は、スキャン許可案内の文と
  ボタン、画像モードのピン2件と検出リスト（Wi-Fi は
  `P:••••` と伏字表示）、作る画面の QR ライブプレビューと
  「example.com」見出し、宝箱の空案内文と3件の行（見出し・値・
  日付・お気に入り星）、設定の全項目（タイトル・説明・スイッチ・
  チップ・保存件数3件・バージョン表記 0.4.0 (5)）、結果シートの
  「開く前に確認 bit.ly」見出しと短縮URL警告バナー。
- `./run-tests.sh`（verify）：**全52件合格**（golden 7枚すべて照合
  一致）。同ランの Gradle ステップで assembleDebug も
  BUILD SUCCESSFUL。JUnitCore 部分の所要 79 秒。
  → 初回セットアップ完了。以後の交付前チェックは verify を正とする。
- 未カバーのまま残るもの：カメラのライブプレビュー状態と初回
  ヒント行（実カメラ必須）、ライト配色での見た目（golden はダーク
  固定）、TalkBack 読み上げ、Wi-Fi 実接続。これらは従来どおり
  実機待ち行列の領分。

