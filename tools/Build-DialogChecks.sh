#!/bin/bash
# Build a separate test package. Its manifest has no HOME, boot or launcher entry.
set -euo pipefail
project=$(cd "$(dirname "$0")/.." && pwd)
tree=${GLITCHOS_ANDROID_TREE:-"$(dirname "$project")/lineage"}
out="$project/build/dialog-checks"
module="$project/vendor/contour/home"
export PATH="$tree/prebuilts/jdk/jdk21/linux-x86/bin:$PATH"
sdk="$tree/prebuilts/sdk"
bin="$sdk/tools/linux/bin"
rm -rf -- "$out/classes" "$out/dex" "$out/generated"
mkdir -p "$out"/{generated,classes,dex}
python3 - "$module/AndroidManifest.xml" "$out/AndroidManifest.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
android = 'http://schemas.android.com/apk/res/android'
ET.register_namespace('android', android)
k = '{' + android + '}'
tree = ET.parse(sys.argv[1])
root = tree.getroot()
pkg = root.attrib['package']
root.set('package', 'app.contouros.dialogqa')
app = root.find('application')
app.set(k+'label', 'glitchOS · проверка диалога')
app.set(k+'extractNativeLibs', 'true')
for component in list(app):
    if component.get(k+'name') in ('.HomeActivity', '.QuietTile'):
        app.remove(component)
        continue
    component.set(k+'name', pkg+component.get(k+'name'))
    for f in component.findall('intent-filter'):
        component.remove(f)
ET.SubElement(root, 'instrumentation', {k+'name':pkg+'.DialogDeviceChecks', k+'targetPackage':'app.contouros.dialogqa'})
tree.write(sys.argv[2], encoding='UTF-8', xml_declaration=True)
PY
"$bin/aapt2" compile --dir "$module/res" -o "$out/resources.zip"
"$bin/aapt2" link -o "$out/base.apk" -I "$sdk/35/public/android.jar" --manifest "$out/AndroidManifest.xml" \
    --java "$out/generated" --custom-package app.contouros.home -R "$out/resources.zip" --auto-add-overlay
mapfile -t sources < <(find "$module/src" "$out/generated" "$project/tests/dialog" -name '*.java' -print)
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 -cp "$sdk/35/public/android.jar" -d "$out/classes" "${sources[@]}"
jar cf "$out/classes.jar" -C "$out/classes" .
java -cp "$sdk/tools/linux/lib/d8.jar" com.android.tools.r8.D8 --min-api 31 --lib "$sdk/35/public/android.jar" --output "$out/dex" "$out/classes.jar"
cp "$out/base.apk" "$out/unsigned.apk"
python3 - "$out" "$module" <<'PY'
from pathlib import Path
import sys, zipfile
out, module = map(Path, sys.argv[1:])
with zipfile.ZipFile(out/'unsigned.apk','a',zipfile.ZIP_DEFLATED) as z:
    z.write(out/'dex/classes.dex','classes.dex')
    for lib in sorted((module/'native').glob('*/libglitchos_dialog.so')):
        z.write(lib,'lib/'+lib.parent.name+'/'+lib.name)
PY
"$bin/zipalign" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
if [[ ! -f "$out/qa.p12" ]]; then
    keytool -genkeypair -storetype PKCS12 -keystore "$out/qa.p12" -storepass android -keypass android \
        -alias qa -dname "CN=glitchOS Local QA" -keyalg RSA -keysize 2048 -validity 3650 >/dev/null
fi
signer="$sdk/tools/linux/lib/apksigner.jar"
java -jar "$signer" sign --ks "$out/qa.p12" --ks-pass pass:android --out "$out/checks.apk" "$out/aligned.apk"
java -jar "$signer" verify "$out/checks.apk"
