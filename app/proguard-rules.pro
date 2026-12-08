# Regras do R8 para o APK de release do pedefe.

# Nomes legíveis nos relatórios de travamento (ofuscar quase não diminuiria o APK).
-dontobfuscate

# MuPDF: o código nativo acessa classes, campos e métodos Java pelo nome.
-keep class com.artifex.mupdf.fitz.** { *; }
-dontwarn com.artifex.mupdf.**

# O código do próprio app fica inteiro (é pequeno): nada dele é carregado por
# nome de um jeito que o R8 não enxergue, mas assim não há surpresa.
-keep class com.johankrs.pdfg.** { *; }
