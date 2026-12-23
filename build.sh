#!/bin/bash
# QRいっき読み build helper.
#
# On a normal machine (JDK 17 and an Android SDK) this is just the Gradle
# wrapper; without arguments it builds the debug APK. In the author's
# build VM (see AGENTS.md "Android build in this VM") it uses the same
# recipe as Scriptlet's build.sh: local mirror + IPv4 + in-process Gradle 8.9.
set -e
cd "$(dirname "$0")"
[ $# -gt 0 ] || set -- :app:assembleDebug
if [ ! -d ~/workspace/tools/gradle-8.9 ]; then
  exec ./gradlew "$@"
fi
export QR_LOCAL_MIRROR=1
export JAVA_HOME=~/workspace/tools/jdk21
export GRADLE_USER_HOME=~/workspace/tools/gradle-home
export GRADLE_OPTS="-Xmx768m -Dfile.encoding=UTF-8 -Djava.net.preferIPv4Stack=true"
if ! curl -s -o /dev/null --max-time 3 http://127.0.0.1:18080/central/; then
  (cd ~/workspace/tools && nohup python3 mirror.py > /tmp/mirror.log 2>&1 &)
  sleep 1
fi
# Build serialization rule (AGENTS.md, 2026-11-23): at most 2 builds
# at a time on this VM — go through the global flock wrapper.
exec ~/workspace/tools/with-build-lock.sh \
  ~/workspace/tools/gradle-8.9/bin/gradle "$@" \
  -Pqr.minify=false \
  -Dorg.gradle.jvmargs=-Xmx768m -Dorg.gradle.daemon=false -Dkotlin.daemon.enabled=false --max-workers=1
