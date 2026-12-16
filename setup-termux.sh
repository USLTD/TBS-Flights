#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if ! command -v pkg >/dev/null; then echo 'Run this script in Termux.' >&2; exit 1; fi
pkg update
pkg install -y openjdk-17 aapt2 apksigner zip unzip python curl
if ! command -v d8 >/dev/null; then pkg install -y d8 || true; fi
if ! command -v zipalign >/dev/null; then pkg install -y zipalign || true; fi
# Use existing Android SDK if supplied. Otherwise get the official API 35 platform archive.
if ! bash build.sh --check-platform >/dev/null 2>&1; then
  mkdir -p .tools
  python - <<'PY'
import urllib.request, xml.etree.ElementTree as ET, pathlib, hashlib, zipfile, shutil
base='https://dl.google.com/android/repository/'
p=pathlib.Path('.tools'); p.mkdir(exist_ok=True)
root=ET.fromstring(urllib.request.urlopen(base+'repository2-1.xml',timeout=60).read())
def local(el):return el.tag.split('}')[-1]
def child(el,name):return next((x for x in el if local(x)==name),None)
package=next(x for x in root.iter() if local(x)=='remotePackage' and x.get('path')=='platforms;android-35')
archives=child(package,'archives'); archive=next(a for a in archives if child(a,'host-os') is None or child(a,'host-os').text=='linux')
complete=child(archive,'complete'); url=child(complete,'url').text; checksum=child(complete,'checksum'); dest=p/'platform.zip'
print('Downloading official Android API 35 platform:',url,flush=True)
with urllib.request.urlopen(base+url,timeout=120) as src, dest.open('wb') as out: shutil.copyfileobj(src,out)
if checksum is not None:
    algo=checksum.get('type') or ('sha1' if len(checksum.text.strip())==40 else 'sha256'); h=hashlib.new(algo.replace('-','').lower())
    with dest.open('rb') as f:
        for chunk in iter(lambda:f.read(1024*1024),b''):h.update(chunk)
    if h.hexdigest()!=checksum.text.strip().lower(): raise SystemExit('Platform checksum mismatch')
with zipfile.ZipFile(dest) as z:
    member=next(n for n in z.namelist() if n.endswith('/android.jar') or n=='android.jar')
    with z.open(member) as src,(p/'android.jar').open('wb') as out: shutil.copyfileobj(src,out)
dest.unlink()
PY
fi
if ! command -v d8 >/dev/null && [[ ! -f .tools/r8.jar ]]; then
  mkdir -p .tools
  curl -fL --retry 2 -o .tools/r8.jar.tmp https://dl.google.com/android/maven2/com/android/tools/r8/8.3.37/r8-8.3.37.jar
  mv .tools/r8.jar.tmp .tools/r8.jar
fi
bash build.sh
