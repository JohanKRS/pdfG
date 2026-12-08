# Regras do R8 para o APK de release do pedefe.

# Nomes legíveis nos relatórios de travamento (ofuscar quase não diminuiria o APK).
-dontobfuscate

# MuPDF: o código nativo acessa classes, campos e métodos Java pelo nome.
-keep class com.artifex.mupdf.fitz.** { *; }
-dontwarn com.artifex.mupdf.**

# O código do próprio app fica inteiro (é pequeno). Os testes instrumentados
# rodam sobre este mesmo APK otimizado e chamam as classes do app diretamente.
-keep class com.johankrs.pdfg.** { *; }

# Também usados pelos testes; mantê-los custa pouco no tamanho.
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
# Usado pelo executor dos testes (androidx.test) a partir do APK do app.
-keep class androidx.tracing.** { *; }
