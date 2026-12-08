# Regras para o APK de testes instrumentados (só usado no CI).
-dontobfuscate
-dontoptimize
-dontwarn **
-keepattributes *Annotation*
-keep class com.johankrs.pdfg.** { *; }
-keep class org.junit.** { *; }
-keep class junit.** { *; }
-keep class org.hamcrest.** { *; }
-keep class androidx.test.** { *; }
