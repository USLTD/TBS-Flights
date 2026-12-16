#!/usr/bin/env bash
set -euo pipefail
# Isolate fixture data and the disposable signing key from production artifacts.
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
git archive HEAD | tar -x -C "$tmp"
cd "$tmp"
export PATH="$ANDROID_HOME/build-tools/35.0.0:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
image='system-images;android-34;default;x86_64'
sdkmanager 'platforms;android-35' 'build-tools;35.0.0' emulator "$image" >/dev/null
echo no | avdmanager create avd -n board -k "$image" --force
emulator -avd board -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect >emulator.log 2>&1 &
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
python3 - <<'PY'
from pathlib import Path
p=Path('app/src/main/java/ge/usltd/tbsflights/TavApi.java')
s=p.read_text()
a=s.index('        HttpURLConnection conn=')
b=s.index('    static String unwrap',a)
p.write_text(s[:a]+'''        JSONArray rows=new JSONArray();
        if("ARR".equals(leg))rows.put(new JSONObject().put("flightLeg","ARRIVAL")
            .put("stad",FlightLogic.fmt(w.start+60000,"dd.MM.yyyy HH:mm"))
            .put("flightNumber","G9298").put("remark",new JSONObject().put("remarkEn","ON TIME")));
        return new JSONObject().put("flights",rows);
    }
'''+s[b:])
PY
bash build.sh
timeout 200 adb wait-for-device || { tail -50 emulator.log; exit 1; }
timeout 180 bash -c 'until [[ $(adb shell getprop sys.boot_completed | tr -d "\r") == 1 ]]; do sleep 2; done'
adb shell wm size 1080x2400
adb shell wm density 420
adb shell input keyevent 82
adb install dist/TBS-Flights.apk
python3 tests/density.py || { adb logcat -d -s AndroidRuntime:E | tail -40; exit 1; }
