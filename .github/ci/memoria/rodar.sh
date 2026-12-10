#!/usr/bin/env bash
# Teste de memória do motor de PDF.
#
# O MuPDF da mesma versão do app é compilado com o AddressSanitizer e o PdfEngine.kt
# do app roda no desktop (com o Bitmap/AndroidDrawDevice trocados por equivalentes),
# com o coletor de lixo do Java soltando objetos do MuPDF em paralelo, como no Android.
# Qualquer uso de memória já liberada, liberação dupla ou escrita fora do lugar
# derruba o teste com a pilha de quem alocou, liberou e usou.
#
# Uso: .github/ci/memoria/rodar.sh   (precisa de gcc, make, git, JDK e unzip)
set -euo pipefail

MUPDF_COMMIT=7d31963b0660fc835aa0392f449d1e018bfd6d5a   # MuPDF 1.28.5 = com.artifex.mupdf:fitz:1.28.5
KOTLIN=2.1.0
SEEDS=${SEEDS:-25}
ROUNDS=${ROUNDS:-8}

ROOT=$(cd "$(dirname "$0")/../../.." && pwd)
W=${MEMORIA_DIR:-${RUNNER_TEMP:-/tmp}/memoria}
export MEMORIA_DIR="$W"
mkdir -p "$W"
JAVA_HOME=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
M="$W/mupdf"

if [ ! -f "$M/build/asan/libmupdf_java64.so" ]; then
  echo "== MuPDF ${MUPDF_COMMIT:0:7} com AddressSanitizer"
  rm -rf "$M"; git init -q "$M"
  git -C "$M" remote add origin https://github.com/ArtifexSoftware/mupdf.git
  git -C "$M" fetch -q --depth 1 origin "$MUPDF_COMMIT"
  git -C "$M" checkout -q FETCH_HEAD
  git -C "$M" submodule update -q --init --depth 1
  make -C "$M" -j"$(nproc)" build=debug OUT=build/asan \
    XCFLAGS="-fPIC -fsanitize=address -fno-omit-frame-pointer" \
    HAVE_X11=no HAVE_GLUT=no HAVE_LIBCRYPTO=no HAVE_CURL=no tesseract=no barcode=no libs > "$W/mupdf-build.log" 2>&1 \
    || { tail -40 "$W/mupdf-build.log"; exit 1; }
  gcc -shared -fPIC -g -O1 -fsanitize=address -fno-omit-frame-pointer -DFZ_ENABLE_BARCODE=0 -w \
    -I "$M/include" -I "$M/platform/java" -I "$JAVA_HOME/include" -I "$JAVA_HOME/include/linux" \
    -o "$M/build/asan/libmupdf_java64.so" "$M/platform/java/mupdf_native.c" \
    -Wl,--whole-archive "$M/build/asan/libmupdf.a" "$M/build/asan/libmupdf-third.a" -Wl,--no-whole-archive -lm -lpthread
fi

if [ ! -f "$W/fitz.jar" ]; then
  echo "== API Java do MuPDF"
  rm -rf "$W/fitzcls"; mkdir -p "$W/fitzcls"
  find "$M/platform/java/src" -name '*.java' -not -path '*/android/*' > "$W/fitz-src.txt"
  "$JAVA_HOME/bin/javac" -nowarn -d "$W/fitzcls" @"$W/fitz-src.txt" 2>&1 | grep -v '^Note' || true
  (cd "$W/fitzcls" && "$JAVA_HOME/bin/jar" cf "$W/fitz.jar" .)
fi

KC="$W/kotlinc/bin/kotlinc"
if [ ! -x "$KC" ]; then
  echo "== Kotlin $KOTLIN"
  curl -fsSL -o "$W/kotlinc.zip" "https://github.com/JetBrains/kotlin/releases/download/v$KOTLIN/kotlin-compiler-$KOTLIN.zip"
  (cd "$W" && unzip -q -o kotlinc.zip)
fi
KLIB="$W/kotlinc/lib"

echo "== Compilando o PdfEngine.kt do app"
S="$W/src"; rm -rf "$S"; mkdir -p "$S"
cp "$ROOT/app/src/main/java/com/johankrs/pdfg/pdf/PdfEngine.kt" "$ROOT/app/src/main/java/com/johankrs/pdfg/pdf/AnnotGeometry.kt" "$S/"
sed -i 's/^import com.artifex.mupdf.fitz.android.AndroidDrawDevice$//' "$S/PdfEngine.kt"
cp "$ROOT"/.github/ci/memoria/*.kt "$S/"
"$KC" -nowarn -cp "$W/fitz.jar:$KLIB/kotlinx-coroutines-core-jvm.jar" "$S"/*.kt -d "$W/teste.jar" 2>&1 | grep -v '^warning' || true
[ -f "$W/teste.jar" ] || { echo "Não compilou."; exit 1; }

rm -f "$W"/asan.*
run() {
  env -u _JAVA_OPTIONS LD_PRELOAD="$(gcc -print-file-name=libasan.so)" \
    ASAN_OPTIONS="handle_segv=0:allow_user_segv_handler=1:detect_leaks=0:detect_odr_violation=0:log_path=$W/asan" \
    "$JAVA_HOME/bin/java" -Xss4m -XX:+UseSerialGC -Djava.library.path="$M/build/asan" \
    -cp "$W/teste.jar:$W/fitz.jar:$KLIB/kotlinx-coroutines-core-jvm.jar:$KLIB/kotlin-stdlib.jar" "$@"
}
falhou() {
  echo "::error title=Erro de memória no motor de PDF::$1"
  for f in "$W"/asan.*; do [ -f "$f" ] && sed -n 1,80p "$f"; done
  exit 1
}

echo "== Regressão: desfazer formas com listas de números"
run com.johankrs.pdfg.pdf.RegTestKt || falhou "regressão do desfazer"
ls "$W"/asan.* >/dev/null 2>&1 && falhou "regressão do desfazer"

echo "== Seleção por área e redimensionar texto"
run com.johankrs.pdfg.pdf.SelTestKt || falhou "seleção por área / texto"
ls "$W"/asan.* >/dev/null 2>&1 && falhou "seleção por área / texto"

echo "== Marca-texto sem somar a cor e sem linha vazia"
run com.johankrs.pdfg.pdf.MarcaTestKt || falhou "marca-texto"
ls "$W"/asan.* >/dev/null 2>&1 && falhou "marca-texto"

echo "== Caixa de texto: fonte própria, acentos e largura"
run com.johankrs.pdfg.pdf.TextoTestKt || falhou "caixa de texto"
ls "$W"/asan.* >/dev/null 2>&1 && falhou "caixa de texto"

echo "== Estresse: $SEEDS sementes x $ROUNDS rodadas"
for s in $(seq 1 "$SEEDS"); do
  run com.johankrs.pdfg.pdf.DriverKt "$s" "$ROUNDS" > "$W/saida-$s.txt" 2>&1 || { tail -5 "$W/ops-$s.log" 2>/dev/null; falhou "estresse, semente $s"; }
  ls "$W"/asan.* >/dev/null 2>&1 && { tail -5 "$W/ops-$s.log"; falhou "estresse, semente $s"; }
done
echo "Memória OK: nenhum erro do AddressSanitizer."
