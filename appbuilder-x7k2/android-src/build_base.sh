#!/bin/bash
# Builds the client template APK (base.apk) that the builder bot patches.
# Needs: aapt2, javac, d8, zipalign, apksigner, openssl  (all preinstalled here).
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE"
OUT="$HERE/build"
SDK=/usr/lib/android-sdk
AJAR="$SDK/platforms/android-35/android.jar"
BT="$SDK/build-tools/35.0.0"
KEYDIR="$HERE/../bot/template"

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/res"

echo "[1/6] aapt2 compile"
"$BT/aapt2" compile --dir "$SRC/res" -o "$OUT/res.zip"

echo "[2/6] aapt2 link"
"$BT/aapt2" link -o "$OUT/base-unsigned.apk" \
  -I "$AJAR" \
  --manifest "$SRC/AndroidManifest.xml" \
  "$OUT/res.zip" \
  --min-sdk-version 19 \
  --target-sdk-version 29 \
  --version-code 1 --version-name 1.0 \
  --auto-add-overlay

echo "[3/6] javac"
find "$SRC/java" -name '*.java' > "$OUT/sources.txt"
if ! javac -nowarn -source 8 -target 8 -encoding UTF-8 \
  -classpath "$AJAR" -d "$OUT/classes" @"$OUT/sources.txt" 2> "$OUT/javac.log"; then
  echo "JAVAC FAILED"; cat "$OUT/javac.log"; exit 1
fi

echo "[4/6] d8"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --release --min-api 21 --lib "$AJAR" --output "$OUT/dex" @"$OUT/classes.txt"

echo "[5/6] package"
python3 - "$OUT" "$SRC" <<'PY'
import os, sys, zipfile, shutil
out, src = sys.argv[1], sys.argv[2]
apk = os.path.join(out, "base-unsigned.apk")
tmp = os.path.join(out, "base-pkg.apk")
with zipfile.ZipFile(apk) as zin, zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as zout:
    for it in zin.infolist():
        zout.writestr(it, zin.read(it.filename))
    zout.write(os.path.join(out, "dex", "classes.dex"), "classes.dex")
    cfg = os.path.join(src, "assets", "cfg.json")
    if os.path.exists(cfg):
        zout.write(cfg, "assets/cfg.json")
shutil.move(tmp, apk)
PY

echo "[6/6] align + sign"
"$BT/zipalign" -f -p 4 "$OUT/base-unsigned.apk" "$OUT/base-aligned.apk"
openssl pkcs8 -topk8 -nocrypt -in "$KEYDIR/key.pem" -outform DER -out "$OUT/key.pk8" 2>/dev/null
"$BT/apksigner" sign --key "$OUT/key.pk8" --cert "$KEYDIR/cert.pem" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --min-sdk-version 19 --out "$OUT/base.apk" "$OUT/base-aligned.apk"
"$BT/apksigner" verify --min-sdk-version 19 "$OUT/base.apk" && echo "SIGNED OK"
ls -l "$OUT/base.apk"
