#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
BUILD_DIR="$ROOT_DIR/build"

# Locate android.jar & r8.jar without duplicating 40MB jars on Termux
ANDROID_JAR="${ANDROID_JAR:-}"
R8_JAR="${R8_JAR:-}"
for candidate_dir in "$ROOT_DIR/.build-tools" "/root/TiangongLite/.build-tools"; do
    if [ -z "$ANDROID_JAR" ] && [ -f "$candidate_dir/android.jar" ]; then
        ANDROID_JAR="$candidate_dir/android.jar"
    fi
    if [ -z "$R8_JAR" ] && [ -f "$candidate_dir/r8.jar" ]; then
        R8_JAR="$candidate_dir/r8.jar"
    fi
done

if [ ! -f "$ANDROID_JAR" ] || [ ! -f "$R8_JAR" ]; then
    echo "Missing android.jar or r8.jar. Set ANDROID_JAR and R8_JAR." >&2
    exit 1
fi

AAPT2="$(command -v aapt2 || echo /data/data/com.termux/files/usr/bin/aapt2)"
ZIPALIGN="$(command -v zipalign || echo /data/data/com.termux/files/usr/bin/zipalign)"
APKSIGNER="$(command -v apksigner || echo /data/data/com.termux/files/usr/bin/apksigner)"

KEYSTORE="${AIPULSE_KEYSTORE:-$HOME/.local/share/aipulse-signing/aipulse.keystore}"
PW_FILE="${AIPULSE_SIGNING_PASSWORD_FILE:-$HOME/.local/share/aipulse-signing/signing-password}"
CERT_SHA_FILE="$ROOT_DIR/signing-certificate.sha256"

if [ ! -f "$KEYSTORE" ] || [ ! -r "$PW_FILE" ]; then
    echo "缺少独立签名密钥或密码文件：$KEYSTORE" >&2
    exit 1
fi

if [ -f "$CERT_SHA_FILE" ]; then
    EXPECTED_SHA="$(tr -d ' \r\n' < "$CERT_SHA_FILE")"
    ACTUAL_SHA="$(keytool -exportcert -keystore "$KEYSTORE" -storepass:file "$PW_FILE" -alias aipulse | sha256sum | cut -d ' ' -f 1)"
    if [ "$ACTUAL_SHA" != "$EXPECTED_SHA" ]; then
        echo "签名证书指纹不匹配，已中止构建以防生成无法覆盖更新的安装包。" >&2
        exit 1
    fi
fi

VERSION_NAME="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$ROOT_DIR/AndroidManifest.xml" | head -n 1)"
OUT_APK="$BUILD_DIR/AIPulse-${VERSION_NAME}.apk"

rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR/gen" "$BUILD_DIR/obj" "$BUILD_DIR/dex" "$BUILD_DIR/res_compiled"

echo "[1/6] Compiling resources with aapt2..."
"$AAPT2" compile --dir "$ROOT_DIR/res" -o "$BUILD_DIR/res_compiled/resources.zip"

echo "[2/6] Linking resources and generating R.java..."
"$AAPT2" link \
    -o "$BUILD_DIR/unaligned.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$ROOT_DIR/AndroidManifest.xml" \
    --java "$BUILD_DIR/gen" \
    -A "$ROOT_DIR/assets" \
    --min-sdk-version 26 \
    --target-sdk-version 34 \
    "$BUILD_DIR/res_compiled/resources.zip"

echo "[3/6] Compiling Java 8 sources..."
find "$ROOT_DIR/src" "$BUILD_DIR/gen" -name "*.java" | sort > "$BUILD_DIR/java_files.txt"
javac \
    --release 8 \
    -encoding UTF-8 \
    -cp "$ANDROID_JAR" \
    -d "$BUILD_DIR/obj" \
    @"$BUILD_DIR/java_files.txt"

echo "[4/6] Converting bytecode to DEX via D8..."
find "$BUILD_DIR/obj" -name "*.class" | sort > "$BUILD_DIR/class_files.txt"
CLASS_FILES=()
while IFS= read -r f; do
    CLASS_FILES+=("$f")
done < "$BUILD_DIR/class_files.txt"
java -Xmx512m -cp "$R8_JAR" com.android.tools.r8.D8 \
    --min-api 26 \
    --lib "$ANDROID_JAR" \
    --output "$BUILD_DIR/dex" \
    "${CLASS_FILES[@]}"

echo "[5/6] Packaging DEX into APK and running zipalign..."
python3 - "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/dex" <<'PY'
import glob, os, sys, zipfile
apk_path, dex_dir = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk_path, "a", compression=zipfile.ZIP_DEFLATED) as zf:
    for dex in sorted(glob.glob(os.path.join(dex_dir, "classes*.dex"))):
        zf.write(dex, os.path.basename(dex))
PY
"$ZIPALIGN" -f -p 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

echo "[6/6] Signing APK with apksigner..."
"$APKSIGNER" sign \
    --ks "$KEYSTORE" \
    --ks-key-alias aipulse \
    --ks-pass "file:$PW_FILE" \
    --key-pass "file:$PW_FILE" \
    --out "$OUT_APK" \
    "$BUILD_DIR/aligned.apk"

"$APKSIGNER" verify --verbose "$OUT_APK" >/dev/null
ls -lh "$OUT_APK"
echo "BUILD SUCCESS: $OUT_APK"
