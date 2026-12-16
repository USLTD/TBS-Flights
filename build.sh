#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$PWD"
find_platform() {
  if [[ -n "${ANDROID_JAR:-}" && -f "$ANDROID_JAR" ]]; then printf '%s\n' "$ANDROID_JAR"; return; fi
  if [[ -f .tools/android.jar ]]; then printf '%s\n' "$ROOT/.tools/android.jar"; return; fi
  local root path
  for root in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/android-sdk" "$HOME/Android/Sdk" "${PREFIX:-/usr}/share/android-sdk" "${PREFIX:-/usr}/opt/android-sdk"; do
    [[ -n "$root" && -d "$root/platforms" ]] || continue
    path=$(find "$root/platforms" -name android.jar -type f | sort -V | tail -1)
    if [[ -n "$path" ]]; then printf '%s\n' "$path"; return; fi
  done
  return 1
}
if [[ "${1:-}" == --check-platform ]]; then find_platform; exit; fi
ANDROID_JAR=$(find_platform) || { echo 'Missing android.jar. Run bash setup-termux.sh or set ANDROID_JAR to API 34+ android.jar.' >&2; exit 1; }
for cmd in aapt2 javac jar java python zip keytool apksigner; do command -v "$cmd" >/dev/null || { echo "Missing $cmd; run bash setup-termux.sh" >&2; exit 1; }; done
if [[ "${1:-}" == --release ]]; then
  : "${R8_JAR:?Set R8_JAR to the standalone R8 jar}"
  DEX=(java -cp "$R8_JAR" com.android.tools.r8.R8 --release --pg-conf release.pro --pg-map-output build/mapping.txt)
elif command -v d8 >/dev/null; then DEX=(d8); elif [[ -f .tools/r8.jar ]]; then DEX=(java -cp "$ROOT/.tools/r8.jar" com.android.tools.r8.D8); else echo 'Missing d8; run setup-termux.sh' >&2; exit 1; fi
rm -rf build
mkdir -p build/classes build/dex dist
bash test.sh
aapt2 compile --dir app/src/main/res -o build/resources.zip
aapt2 link -I "$ANDROID_JAR" --manifest app/src/main/AndroidManifest.xml -o build/unsigned.apk build/resources.zip
mapfile -t SOURCES < <(find app/src/main/java -name '*.java' -type f)
javac -encoding UTF-8 -source 8 -target 8 -classpath "$ANDROID_JAR" -d build/classes "${SOURCES[@]}"
jar cf build/classes.jar -C build/classes .
"${DEX[@]}" --min-api 23 --lib "$ANDROID_JAR" --output build/dex build/classes.jar
(cd build/dex; zip -q -j ../unsigned.apk classes*.dex)
INPUT=build/unsigned.apk
if command -v zipalign >/dev/null; then zipalign -f 4 "$INPUT" build/aligned.apk; INPUT=build/aligned.apk; fi
if [[ "${1:-}" == --release ]]; then
  [[ "$INPUT" == build/aligned.apk ]] || { echo "zipalign required"; exit 1; }
  exit 0
fi
KEY="${APK_KEYSTORE:-$ROOT/.tools/tbs-debug.p12}"
PASS="${APK_KEYSTORE_PASSWORD:-android}"
ALIAS="${APK_KEY_ALIAS:-tbs}"
if [[ ! -f "$KEY" ]]; then mkdir -p "$(dirname "$KEY")"; keytool -genkeypair -storetype PKCS12 -keystore "$KEY" -storepass "$PASS" -keypass "$PASS" -alias "$ALIAS" -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=TBS Flights Local Build'; fi
apksigner sign --ks "$KEY" --ks-key-alias "$ALIAS" --ks-pass "pass:$PASS" --key-pass "pass:$PASS" --out dist/TBS-Flights.apk "$INPUT"
apksigner verify --verbose dist/TBS-Flights.apk
printf '\nAPK: %s/dist/TBS-Flights.apk\n' "$ROOT"
