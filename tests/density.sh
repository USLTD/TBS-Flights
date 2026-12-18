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
export ANDROID_AVD_HOME="$tmp/avd"
mkdir -p "$ANDROID_AVD_HOME"
avdmanager create avd -n board -k "$image" --path "$ANDROID_AVD_HOME/board.avd" --force <<<no
test -f "$ANDROID_AVD_HOME/board.avd/config.ini"
printf 'avd.ini.encoding=UTF-8\npath=%s/board.avd\ntarget=android-34\n' "$ANDROID_AVD_HOME" >"$ANDROID_AVD_HOME/board.ini"
emulator -list-avds | grep -Fx board
emulator -avd board -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect >emulator.log 2>&1 &
pid=$!
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
# A second APK signed with this test's disposable key exercises the real
# archive, version, certificate and digest checks without an external release.
manifest=app/src/main/AndroidManifest.xml
cp "$manifest" original.xml
sed -Ei 's/versionName="[^"]+"/versionName="99.0.0-dev.1"/;s/versionCode="[0-9]+"/versionCode="999"/' "$manifest"
bash build.sh
mkdir -p app/src/main/res/raw
cp dist/TBS-Flights.apk app/src/main/res/raw/fixture.bin
mv original.xml "$manifest"
python3 - <<'PY'
from pathlib import Path
p=Path('app/src/main/java/ge/usltd/tbsflights/TavApi.java')
s=p.read_text().replace('final class TavApi {','final class TavApi { static volatile boolean changeGate,fullBoard; static volatile int stage;')
a=s.index('        HttpURLConnection conn=')
b=s.index('    static String unwrap',a)
p.write_text(s[:a]+'''        JSONArray rows=new JSONArray();
        if(fullBoard){
            boolean arr=leg.equals("ARR");
            String end=arr?"origin":"destination";
            String[] codes=arr?new String[]{"J2","TK","WZ"}:new String[]{"LY","LH","G9"};
            String[] routes=arr?new String[]{"GYD","IST","KUF"}:new String[]{"TLV","MUC","SHJ"};
            for(int i=0;i<12;i++){
                long scheduled=w.start+(arr?7:120)*60000L+i*900000L;
                String planned=FlightLogic.fmt(scheduled,"dd.MM.yyyy HH:mm");
                String actual=FlightLogic.fmt(scheduled+(i%2==0?41:-6)*60000L,"dd.MM.yyyy HH:mm");
                String gate=arr?"":stage<3?"102":i==0?(stage==3?"":"100B"):i==1&&stage==4?"104":"102";
                String remark=arr?"LANDED":"DEPARTED";
                if(stage>=3&&!arr&&i==2)remark=stage==3?"1:14 HRS DELAYED":"GO TO GATE";
                rows.put(new JSONObject().put("flightLeg",arr?"ARRIVAL":"DEPARTURE")
                    .put("stad",planned).put("etad",planned).put("atad",actual)
                    .put("flightNumber",Integer.toString((arr?2823:5108)+i))
                    .put("airlineIata",codes[i%3]).put("airlineName",codes[i%3]+" Airlines")
                    .put("path",new JSONObject().put(end,new JSONObject().put(end+"Iata",routes[i%3])))
                    .put("checkin",arr?"":"03").put("carousel",arr?"02":"").put("gate",gate)
                    .put("remark",new JSONObject().put("remarkEn",remark)));
            }
            return new JSONObject().put("flights",rows);
        }
        if("ARR".equals(leg))rows.put(new JSONObject().put("flightLeg","ARRIVAL")
            .put("stad",FlightLogic.fmt(w.start+(w.start==FlightLogic.window(System.currentTimeMillis(),true).start?10800000L:60000L),"dd.MM.yyyy HH:mm"))
            .put("flightNumber","G9298").put("remark",new JSONObject().put("remarkEn","ON TIME")));
        if("DEP".equals(leg)){
            long next=FlightLogic.window(System.currentTimeMillis(),true).handling;
            rows.put(new JSONObject().put("flightLeg","DEPARTURE").put("afskey","shared")
                .put("stad",FlightLogic.fmt(next+7200000L,"dd.MM.yyyy HH:mm"))
                .put("airlineIata","G9").put("airlineName","Air Arabia")
                .put("path",new JSONObject().put("destination",new JSONObject().put("destinationIata","SHJ")
                    .put("destinationEn","Sharjah").put("destinationKa","შარჯა")))
                .put("flightNumber","999").put("seatCount",150).put("aircraftType","A320").put("registration","TEST").put("checkin","30").put("gate",changeGate?"102":"101")
                .put("remark",new JSONObject().put("remarkEn","ON TIME")));
        }
        return new JSONObject().put("flights",rows);
    }
'''+s[b:])
# Substitute only the HTTP transport in an isolated copy of the updater.
import hashlib,json
binary=Path('app/src/main/res/raw/fixture.bin').read_bytes()
hash=hashlib.sha256(binary).hexdigest()
name='TBS-Flights-v99.0.0.apk'
release=dict(tag_name='v99.0.0-dev.1',prerelease=True,
             assets=[dict(name=name,state='uploaded',size=len(binary),digest='sha256:'+hash),
                     dict(name=name+'.sha256',state='uploaded')],
             body='## 99.0.0\n\n- Check **signed** downloads.\n\n## 98.0.0\n\n- Previous changes.')
updates=p.with_name('Updates.java')
source=updates.read_text()
begin=source.index('    private static InputStream get(')
end=source.index('    private static String read(',begin)
source=source[:begin]+'''
    private static android.content.res.Resources fixture;
    private static int reads;
    private static InputStream get(String address)throws IOException{
        if(address.equals(API+\"/latest\"))throw new IOException(\"fixture offline\");
        if(address.startsWith(API))return new ByteArrayInputStream(ROWS.getBytes(\"UTF-8\"));
        if(address.endsWith(\".sha256\"))return new ByteArrayInputStream(CHECKSUM.getBytes(\"UTF-8\"));
        if(++reads>1)throw new AssertionError(\"Unexpected second APK download\");
        return fixture.openRawResource(fixture.getIdentifier(\"fixture\",\"raw\",\"ge.usltd.tbsflights\"));
    }
'''.replace('ROWS',json.dumps(json.dumps([release]))).replace('CHECKSUM',json.dumps(hash+'  '+name))+source[end:]
updates.write_text(source.replace('a=activity;','a=activity;fixture=a.getResources();'))
# Exercise settings round trips and overnight quiet hours on Android's actual JSON implementation.
activity=p.with_name('MainActivity.java')
text=activity.read_text().replace('routeSheet.bind(f);',"""routeSheet.bind(f);
        if(!TavApi.changeGate)handler.postDelayed(()->{TavApi.changeGate=true;refresh();},1500);""")
activity.write_text(text.replace('        black=prefs.getBoolean("black",false);','''        try{
            int sample=getIntent().getIntExtra("sample",-1);
            TavApi.fullBoard=sample>=0;TavApi.stage=sample;
            if(TavApi.fullBoard)prefs.edit().putBoolean("black",true).putBoolean("ka",false)
                .putBoolean("all",true).putBoolean("counter",true).putBoolean("bags",true).putBoolean("gate",true)
                .putInt("density",sample>=3?0:sample).apply();
            SharedPreferences fixture=getSharedPreferences("roundtrip",0);
            fixture.edit().clear().putInt("lead",137).putInt("muteFrom",1380).putInt("muteTo",420).apply();
            String json=DutyData.config(fixture);
            fixture.edit().clear().apply();
            DutyData.validate(fixture,json).apply();
            if(fixture.getInt("lead",0)!=137||!DutyData.quiet(fixture,FlightLogic.stamp("17.12.2026 00:01"))
               ||DutyData.quiet(fixture,FlightLogic.stamp("17.12.2026 07:00")))throw new AssertionError("quiet hours");
            if(!fixture.getBoolean("showChanges",false))throw new AssertionError("default row changes");
            JSONObject backup=new JSONObject(json);
            backup.getJSONObject("settings").put("showChanges",false);
            DutyData.validate(fixture,backup.toString()).apply();
            if(new JSONObject(DutyData.config(fixture)).getJSONObject("settings").getBoolean("showChanges"))
                throw new AssertionError("hidden row changes");
            backup.getJSONObject("settings").remove("showChanges");
            DutyData.validate(fixture,backup.toString()).apply();
            if(!fixture.getBoolean("showChanges",false))throw new AssertionError("legacy settings");
            JSONObject bad=new JSONObject(json);bad.getJSONObject("settings").put("lead",0);
            try{DutyData.validate(fixture,bad.toString());throw new AssertionError("invalid settings");}catch(JSONException expected){}
            JSONObject obj=new JSONObject().put("flightLeg","DEPARTURE").put("flightNumber","G9999")
                .put("stad","17.12.2026 11:50").put("seatCount",150).put("aircraftType","A320");
            FlightLogic.Window duty=FlightLogic.window(FlightLogic.stamp("17.12.2026 09:59"),false);
            DutyData.Report report=new DutyData.Report(fixture,Arrays.asList(new Flight(obj)),duty,null,duty.end);
            if(!report.export(0).contains("G9999")||!report.export(1).contains("A320")||!report.export(2).contains("120 (80%)"))
                throw new AssertionError("report exports");
        }catch(JSONException e){throw new AssertionError(e);}
        black=prefs.getBoolean("black",false);'''))
PY
bash build.sh
kill -0 "$pid" || { tail -50 emulator.log; exit 1; }
timeout 120 adb wait-for-device || { tail -50 emulator.log; exit 1; }
timeout 180 bash -c 'until [[ $(adb shell getprop sys.boot_completed | tr -d "\r") == 1 ]]; do sleep 2; done'
adb shell wm size 1080x2400
adb shell wm density 420
adb shell wm dismiss-keyguard
adb shell input keyevent 82
adb install dist/TBS-Flights.apk
adb shell settings put global animator_duration_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global window_animation_scale 0
python3 tests/density.py || { adb exec-out screencap -p > "$RUNNER_TEMP/tbs-ui/failure.png"; adb logcat -d -s AndroidRuntime:E | tail -40; exit 1; }
