// TurboReady Probe: tiny test consumer. Reads the engine state exactly like the YT Music patch will
// (permission + ContentProvider + broadcast) and shows the subtitle that Android Auto would get.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    sourceSets["main"].java.srcDir("../shared/contract")
    namespace = "com.turboready.probe"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.turboready.probe"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // One fixed signing key for every build, so TurboReady updates install over the old version
    // (a new key would need an uninstall, which also takes YouTube Music's TurboReady permission).
    // CI decodes the key from the repo secrets into TR_KEYSTORE; without it: the usual debug key.
    System.getenv("TR_KEYSTORE")?.takeIf { file(it).exists() }?.let { path ->
        signingConfigs.create("fixed") {
            storeFile = file(path)
            storePassword = System.getenv("TR_KEYSTORE_PASSWORD")
            keyAlias = "turboready"
            keyPassword = System.getenv("TR_KEYSTORE_PASSWORD")
        }
        buildTypes.getByName("debug").signingConfig = signingConfigs.getByName("fixed")
    }
    lint { abortOnError = false }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
}
