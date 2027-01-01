plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "id.ciro.code"
    compileSdk = 35
    defaultConfig { applicationId = "id.ciro.code"; minSdk = 26; targetSdk = 28; versionCode = 7; versionName = "0.5.2"; ndk { abiFilters += "arm64-v8a" } }
    signingConfigs {
        create("persistentDebug") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        debug {
            val ks = file("${rootDir}/debug.keystore")
            if (ks.exists()) {
                signingConfig = signingConfigs.getByName("persistentDebug")
            }
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("com.github.termux.termux-app:terminal-view:v0.118.0") }
