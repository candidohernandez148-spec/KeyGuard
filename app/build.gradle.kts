plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}
android {
    namespace = "mx.keyguard"
    compileSdk = 35
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "mx.keyguard"
        minSdk = 28
        targetSdk = 35
        versionCode = 5
        versionName = "0.4"
    }
}

dependencies { testImplementation("junit:junit:4.13.2") }

kotlin { jvmToolchain(17) }
