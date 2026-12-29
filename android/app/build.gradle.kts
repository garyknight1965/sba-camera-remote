plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "nl.sba.cam"
    compileSdk = 35
    defaultConfig {
        applicationId = "nl.sba.cam"
        minSdk = 29
        targetSdk = 34
        versionCode = 11
        versionName = "0.11"
    }
    buildFeatures { buildConfig = true }
    // One lasting key, so a new version installs over the old one. GitHub fetches it; see .github/workflows/android.yml
    val key = System.getenv("SBA_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    if (key != null) signingConfigs.getByName("debug") {
        storeFile = key; storePassword = System.getenv("SBA_KEYPASS"); keyAlias = "sba"; keyPassword = System.getenv("SBA_KEYPASS")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { testImplementation("junit:junit:4.13.2") }
