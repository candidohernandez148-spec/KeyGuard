plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}
android {
    namespace = "mx.keyguard"
    compileSdk = 35
    defaultConfig {
        applicationId = "mx.keyguard"
        minSdk = 28
        targetSdk = 35
        versionCode = 4
        versionName = "0.3.1"
    }
}

dependencies { testImplementation("junit:junit:4.13.2") }
