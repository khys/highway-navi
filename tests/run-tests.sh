#!/bin/bash
# Logic tests without Gradle: javac against android.jar, run on the JVM.
set -e
cd "$(dirname "$0")/.."
TC="${ANDROID_TOOLCHAIN:-$HOME/workspace/android-toolchain}"
export JAVA_HOME="${JAVA_HOME:-$TC/jdk}"
AJAR="$TC/sdk/platforms/android-34/android.jar"
OUT=tests/build
rm -rf "$OUT"; mkdir -p "$OUT"
unzip -q -p libs/app-1.8.0.aar classes.jar > "$OUT/car-app.jar"
CP="$AJAR:$OUT/car-app.jar:libs/lifecycle-common-jvm-2.8.7.jar"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -cp "$CP" -d "$OUT" \
  app/src/main/java/io/github/khys/highwaynavi/SampleRoutes.java \
  app/src/main/java/io/github/khys/highwaynavi/RouteProgress.java \
  app/src/main/java/io/github/khys/highwaynavi/Facilities.java \
  app/src/main/java/io/github/khys/highwaynavi/Settings.java \
  app/src/main/java/io/github/khys/highwaynavi/DiagLog.java \
  app/src/main/java/io/github/khys/highwaynavi/ReportSender.java \
  app/src/main/java/io/github/khys/highwaynavi/NaviLauncher.java \
  tests/HighwayNaviLogicTest.java
"$JAVA_HOME/bin/java" -cp "$OUT:$CP" HighwayNaviLogicTest
