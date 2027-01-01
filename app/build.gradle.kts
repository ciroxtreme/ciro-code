plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "id.ciro.code"
    compileSdk = 35
    defaultConfig { applicationId = "id.ciro.code"; minSdk = 26; targetSdk = 28; versionCode = 6; versionName = "0.5.1"; ndk { abiFilters += "arm64-v8a" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("com.github.termux.termux-app:terminal-view:v0.118.0") }
