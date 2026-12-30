#!/bin/bash
# Builds and signs out/Pedal.apk without Gradle.
#
# Needs (default locations are under ~/android-tools, override with ANDROID_TOOLS):
#   jdk25/<jdk>/        JDK 25
#   sdk/bt/<version>/   Android build-tools
#   sdk/pf/<version>/   Android platform (android.jar)
#   r8.jar              D8/R8
#   KEYSTORE and KEYPASS point to the signing key and its password file
set -eo pipefail
cd "$(dirname "$0")"

TOOLS=${ANDROID_TOOLS:-$HOME/android-tools}
command -v cygpath >/dev/null && TOOLS=$(cygpath -m "$TOOLS")
JDK=$(ls -d "$TOOLS"/jdk25/*/ | head -1)
BUILD_TOOLS=$(ls -d "$TOOLS"/sdk/bt/*/ | head -1)
ANDROID_JAR=$(ls "$TOOLS"/sdk/pf/*/android.jar | head -1)
KEYSTORE=${KEYSTORE:-$TOOLS/dennis.keystore}
KEYPASS=${KEYPASS:-$TOOLS/dennis.keypass}
export JAVA_HOME=$JDK

rm -rf out/w
mkdir -p out/w/{cls,dex}

# Resources, manifest and web assets
"$BUILD_TOOLS/aapt2" compile --dir res -o out/w/res.zip
"$BUILD_TOOLS/aapt2" link -o out/w/app.apk -I "$ANDROID_JAR" --manifest AndroidManifest.xml \
  -A web out/w/res.zip --auto-add-overlay -0 woff2 --java out/w/gen

# Java to dex
"$JDK/bin/javac" -nowarn -Xlint:-options -source 11 -target 11 -encoding UTF-8 -cp "$ANDROID_JAR" \
  -d out/w/cls src/app/pedal/*.java out/w/gen/app/pedal/R.java
"$JDK/bin/java" -cp "$TOOLS/r8.jar" com.android.tools.r8.D8 --release --min-api 29 --lib "$ANDROID_JAR" \
  --output out/w/dex $(find out/w/cls -name "*.class")
"$JDK/bin/jar" --update --file out/w/app.apk --no-manifest -C out/w/dex .

# Align and sign
"$BUILD_TOOLS/zipalign" -f 4 out/w/app.apk out/w/aligned.apk
"$JDK/bin/java" -jar "$BUILD_TOOLS/lib/apksigner.jar" sign --ks "$KEYSTORE" --ks-pass "file:$KEYPASS" \
  --out out/Pedal.apk out/w/aligned.apk
"$JDK/bin/java" -jar "$BUILD_TOOLS/lib/apksigner.jar" verify out/Pedal.apk
ls -l out/Pedal.apk
