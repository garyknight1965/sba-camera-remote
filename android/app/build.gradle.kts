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
        versionCode = 20
        versionName = "0.20"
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
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { t -> System.getenv("ROBOLECTRIC_REPO")?.let { url ->   // another place to download from, when Maven Central is too busy
            t.systemProperty("robolectric.dependency.repo.url", url); t.systemProperty("robolectric.dependency.repo.id", "mirror") } }
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.car.app:app-projected:1.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.car.app:app-testing:1.7.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
