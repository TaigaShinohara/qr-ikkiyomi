#!/bin/bash
# QRいっき読み — 起動中のエミュレータで、release APK を実際に動かす確認。
#
#   ./smoke-test.sh <APK> [画像の保存先]
#
# JVM 上のテストでは見えないもの（縮小後のコードの欠け、ML Kit の読み取り、
# カメラの接続、実画面の余白）を見る。署名なしの APK には、この場限りの
# 鍵で署名する。端末に入っている同じアプリは消えるので、エミュレータ専用。
set -euo pipefail
cd "$(dirname "$0")"
APK="$1"
OUT="${2:-app/build/smoke}"
PKG=app.qrikkiyomi
SDK="${ANDROID_HOME:?ANDROID_HOME を設定してください}"
TOOLS="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
mkdir -p "$OUT"

if [ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" != 1 ] &&
   [ "$(adb shell getprop ro.boot.qemu | tr -d '\r')" != 1 ]; then
  echo "エミュレータではないため中止します" >&2
  exit 1
fi

KEY="$OUT/smoke.keystore"
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass smoketest -keypass smoketest \
  -alias smoke -keyalg RSA -keysize 2048 -validity 30 -dname "CN=smoke" >/dev/null 2>&1
"$TOOLS/zipalign" -f -P 16 4 "$APK" "$OUT/smoke.apk"
"$TOOLS/apksigner" sign --ks "$KEY" --ks-pass pass:smoketest "$OUT/smoke.apk"

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
screen() {
  adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1 || true
  adb shell cat /data/local/tmp/ui.xml 2>/dev/null || true
}
# 文字が画面に出るまで待つ。出なければ画面とログを残して失敗する。
expect() {
  for _ in $(seq 1 20); do
    if screen | grep -qF "$1"; then echo "確認：$1"; return; fi
    sleep 1
  done
  shot failed
  screen > "$OUT/failed.xml"
  adb logcat -d > "$OUT/logcat.txt"
  echo "画面に「$1」が出ません" >&2
  exit 1
}
# 文字、読み上げ名、id のどれかが一致する部品の、左・上・右・下。
bounds() {
  screen | tr '>' '\n' | grep -F "$1\"" | head -1 |
    sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/'
}
tap() {
  expect "$1"
  # shellcheck disable=SC2046
  set -- $(bounds "${2-\"}$1")
  adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
  sleep 1
}

# 端末の画像選択で、見本の写真を選ぶ。Android の版により、ファイル名か
# 撮影日の読み上げ名で並ぶ。
pick_photo() {
  local at
  for _ in $(seq 1 20); do
    at=$(screen | tr '>' '\n' | grep -E 'text="qr\.png"|content-desc="(Photo taken|Media item|Image)' | head -1 |
      sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' || true)
    if [ -n "$at" ]; then
      # shellcheck disable=SC2086
      set -- $at
      adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
      return
    fi
    sleep 1
  done
  expect "qr.png"
}

adb uninstall "$PKG" >/dev/null 2>&1 || true
adb install "$OUT/smoke.apk"
adb logcat -c || true

echo "== オンボーディングから、カメラの許可まで"
adb shell am start -W -n "$PKG/.MainActivity"
expect "かざせば、"
shot 00_onboarding_1
tap "次へ"
tap "件数が分からなくなる"
expect "読むたびに、アプリが数えます"
shot 00_onboarding_2
for _ in 1 2 3 4; do tap "次へ"; done
STAGE="棚に並んだ6つのコードと、その横のスマホ"
expect "$STAGE"
shot 00_onboarding_3
# スマホの枠をつかんで、棚の上まで動かす。
# shellcheck disable=SC2046
set -- $(bounds "$STAGE")
adb shell input swipe $(($3 - 30)) $((($2 + $4) / 2)) $(($1 + 30)) $((($2 + $4) / 2)) 800
expect "6件を、1回で読めました"
shot 00_onboarding_4
for _ in 1 2 3 4 5; do tap "次へ"; done
tap "カメラで読む"
expect "id/permission_allow"
shot 00_onboarding_5
if [ -n "$(bounds "id/permission_allow_foreground_only_button")" ]; then
  tap "id/permission_allow_foreground_only_button" ""
else
  tap "id/permission_allow_button" ""
fi

echo "== カメラ"
expect "連続スキャンを開始"
expect "下のボタンで数え始めます"
sleep 5
shot 01_camera
adb shell am force-stop "$PKG"
adb shell am start -W -n "$PKG/.MainActivity"
# 2回目からは、すぐスキャン画面が出る。
expect "連続スキャンを開始"

echo "== 台帳と戻る操作"
tap "連続スキャンを開始"
expect "どう数えますか"
shot 02_count_mode
tap "同じものは1回だけ"
expect "一時停止"
shot 02_ledger
tap "予定の件数を入れる"
expect "決める"
adb shell input text 3
tap "決める"
expect "あと3件"
shot 02_ledger_target

echo "== 数えている途中の台帳に、写真から足す"
# 見本画像の中の QR（https://bit.ly/3AbCdEf）。
adb push app/src/test/screenshots/result_short_url.png /sdcard/Download/qr.png >/dev/null
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
  -d file:///sdcard/Download/qr.png >/dev/null
sleep 2
tap "画像から読む"
pick_photo
expect "台帳に1件足す"
shot 02_ledger_picture
tap "台帳に1件足す"
expect "あと2件"
expect "一時停止"
shot 02_ledger_picture_added

echo "== 数えている途中に、ほかのアプリから写真を共有する"
adb push app/src/test/screenshots/result_short_url.png /data/local/tmp/qr.png >/dev/null
adb shell chmod 644 /data/local/tmp/qr.png
adb shell am start -W -n "$PKG/.MainActivity" -a android.intent.action.SEND -t image/png \
  --eu android.intent.extra.STREAM file:///data/local/tmp/qr.png
expect "すべて読み済みです"
shot 02_ledger_shared
tap "カメラに戻る"
expect "あと2件"
adb shell input keyevent 4
expect "連続スキャンを終了しますか"
tap "終了"
expect "CSVで書き出す"
shot 03_ledger_detail
adb shell input keyevent 4
adb shell input keyevent 4
expect "連続スキャンを開始"

echo "== 共有された画像を読む"
# 見本画像の中の QR（https://bit.ly/3AbCdEf）を、縮小後の ML Kit で読む。
adb push app/src/test/screenshots/result_short_url.png /data/local/tmp/qr.png >/dev/null
adb shell chmod 644 /data/local/tmp/qr.png
adb shell am start -W -n "$PKG/.MainActivity" -a android.intent.action.SEND -t image/png \
  --eu android.intent.extra.STREAM file:///data/local/tmp/qr.png
expect "bit.ly"
shot 04_shared_image

echo "== 写真で見つけた分から、個数を数える"
tap "この1件から数える"
tap "個数を数える"
expect "一時停止"
adb shell input keyevent 4
expect "連続スキャンを終了しますか"
tap "終了"
expect "個数をCSVで書き出す"
expect "1個"
shot 04_counts
adb shell input keyevent 4
adb shell input keyevent 4
expect "連続スキャンを開始"

echo "== 設定"
tap "設定"
expect "台帳 2 件"
shot 05_settings

echo "== 作る画面の下書きは、配色が変わっても残る"
adb shell am start -W -n "$PKG/.MainActivity" -a android.intent.action.SEND -t text/plain \
  --es android.intent.extra.TEXT smoke-draft
expect "smoke-draft"
shot 06_create
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 29 ]; then
  adb shell cmd uimode night yes
  sleep 3
  expect "smoke-draft"
  shot 07_create_dark
  adb shell cmd uimode night no
fi

adb logcat -d > "$OUT/logcat.txt"
if grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "$PKG"; then
  grep -A25 "FATAL EXCEPTION" "$OUT/logcat.txt" >&2
  exit 1
fi
adb shell pidof "$PKG" >/dev/null
echo "すべて確認できました：$OUT"
