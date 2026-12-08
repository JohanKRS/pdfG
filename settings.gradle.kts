pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // MuPDF (motor de PDF da Artifex)
        maven { url = uri("https://maven.ghostscript.com") }
    }
}
rootProject.name = "pdfG"
include(":app")
