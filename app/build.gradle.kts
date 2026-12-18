plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.royalepilot"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.royalepilot"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.6"
    }
}
