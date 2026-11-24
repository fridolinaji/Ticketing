#!/usr/bin/env bash
# Decompile korpus APK LOKET (.corpus/loket_apk) menjadi source .java
#
# PERLUKAN:
#   - JDK 17:            ~/jdk-17.0.13+11  (set JAVA_HOME)
#   - jadx-headless-mcp: ~/.hermes/tools/jadx-headless-mcp/jadx-headless-mcp-0.7.1-all.jar
#     (berisi jadx API + CLI internal; MCP server TIDAK perlu dijalankan)
#
# Output: .corpus/jadx_apiutils/sources/<package>/*.java
#
# Catatan: .corpus/jadx_apiutils/ pernah KOSONG setelah scratch di-prune.
# Jalankan script ini untuk regenerate.-quick re-run hanya overwrite.
set -euo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CORPUS="$REPO/.corpus"
APK_DIR="$CORPUS/loket_apk"
OUT_DIR="$CORPUS/jadx_apiutils"
SCRATCH="${TMPDIR:-/tmp}/loket_decomp_$$"

JAVA_HOME="${JAVA_HOME:-$HOME/jdk-17.0.13+11}"
JAVA="$JAVA_HOME/bin/java"
JAVAC="$JAVA_HOME/bin/javac"
JADX_JAR="${JADX_JAR:-$HOME/.hermes/tools/jadx-headless-mcp/jadx-headless-mcp-0.7.1-all.jar}"

[ -x "$JAVA" ]  || { echo "FATAL: java tidak ditemukan di $JAVA"; exit 1; }
[ -f "$JADX_JAR" ] || { echo "FATAL: jadx jar tidak ditemukan: $JADX_JAR"; exit 1; }
[ -d "$APK_DIR" ] || { echo "FATAL: $APK_DIR tidak ada"; exit 1; }

mkdir -p "$SCRATCH" "$OUT_DIR"
trap 'rm -rf "$SCRATCH"' EXIT

# 1) Driver jadx via API (CLI jadx tidak dibundel di jar headless-mcp)
cat > "$SCRATCH/Decomp.java" <<'JAVA'
import jadx.api.*;
import java.io.File;

public class Decomp {
    public static void main(String[] args) throws Exception {
        File apk = new File(args[0]);
        File out = new File(args[1]);
        out.mkdirs();
        JadxArgs jargs = new JadxArgs();
        jargs.setInputFile(apk);
        jargs.setOutDir(out);
        jargs.setOutDirSrc(new File(out, "sources"));
        jargs.setOutDirRes(new File(out, "resources"));
        jargs.setCommentsLevel(CommentsLevel.NONE);
        jargs.setThreadsCount(4);
        jargs.setDeobfuscationOn(false);
        jargs.setSkipResources(false);
        jargs.setUseKotlinMethodsForVarNames(JadxArgs.UseKotlinMethodsForVarNames.DISABLE);
        try (JadxDecompiler jd = new JadxDecompiler(jargs)) {
            jd.load();
            System.out.println("LOADED classes=" + jd.getClasses().size());
            jd.save();
            System.out.println("SAVED errors=" + jd.getErrorsCount() + " warns=" + jd.getWarnsCount());
        }
    }
}
JAVA

"$JAVAC" -cp "$JADX_JAR" -d "$SCRATCH" "$SCRATCH/Decomp.java"

# 2) Rebuild APK dari corpus (jadx butuh manifest + resources utuh)
echo "==> Membangun APK rekonstruksi..."
mkdir -p "$SCRATCH/apk"
cp "$APK_DIR/AndroidManifest.xml" "$APK_DIR/resources.arsc" "$SCRATCH/apk/"
for d in res lib assets META-INF; do
    [ -d "$APK_DIR/$d" ] && cp -r "$APK_DIR/$d" "$SCRATCH/apk/"
done
( cd "$SCRATCH/apk" && zip -qr "$SCRATCH/loket.apk" . )

# 3) Decompile
echo "==> Decompile..."
"$JAVA" -cp "$JADX_JAR:$SCRATCH" Decomp "$SCRATCH/loket.apk" "$OUT_DIR" 2>&1 \
    | grep -E "LOADED|SAVED|ERROR" || true

# 4) Ringkasan
COUNT=$(find "$OUT_DIR/sources" -name "*.java" 2>/dev/null | wc -l)
echo "==> Selesai: $COUNT file .java di $OUT_DIR/sources"
[ "$COUNT" -gt 1000 ] || { echo "FATAL: hasil decompile tidak wajar"; exit 1; }
