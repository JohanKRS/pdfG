plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.johankrs.pdfg"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.johankrs.pdfg"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1)
        versionName = System.getenv("VERSION_NAME") ?: "dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // GWP-ASan (verificador de memória do Android, por amostragem): ligado nos testes do CI
        // (debug e o teste de uso, -Ppedefe.gwpAsan=true) para pegar erro de memória nativa com a
        // pilha de quem alocou e liberou. No APK de quem usa fica o padrão do sistema.
        manifestPlaceholders["gwpAsanMode"] = if (project.findProperty("pedefe.gwpAsan") == "true") "always" else "default"
    }

    // Chave de release: fica só nos segredos do GitHub (o repositório é público).
    // O CI decodifica o segredo num arquivo e passa o caminho e a senha por variáveis.
    val keystoreFile = System.getenv("PEDEFE_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.let { file(it) }
    val keystorePassword = System.getenv("PEDEFE_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
    // O teste de uso no emulador assina o APK de release com a chave de debug (a assinatura não muda o código).
    val debugSigning = project.findProperty("pedefe.debugSigning") == "true"
    signingConfigs {
        if (keystoreFile != null && keystoreFile.exists() && keystorePassword != null) {
            create("release") {
                storeFile = keystoreFile
                storePassword = keystorePassword
                keyAlias = "pedefe"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        debug {
            manifestPlaceholders["gwpAsanMode"] = "always"
        }
        release {
            // R8: tira código não usado das bibliotecas e otimiza o resto (APK menor, app mais rápido).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = when {
                debugSigning -> signingConfigs.getByName("debug")
                else -> signingConfigs.findByName("release")
            }
            // Tablets Android usam ARM; tirar x86 deixa o APK bem menor.
            // O emulador do CI é x86_64, então o teste de uso pede essa arquitetura a mais só lá.
            val extraAbi = (project.findProperty("pedefe.extraAbi") as String?)?.takeIf { it.isNotBlank() }
            ndk { abiFilters += listOfNotNull("arm64-v8a", "armeabi-v7a", extraAbi) }
        }
    }

    // O MuPDF traz bibliotecas nativas para várias arquiteturas.
    packaging {
        jniLibs { useLegacyPackaging = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // Motor de PDF: renderização, busca de texto e anotações padrão do PDF.
    implementation("com.artifex.mupdf:fitz:1.28.5")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
}
