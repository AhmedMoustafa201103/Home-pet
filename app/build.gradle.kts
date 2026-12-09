plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.homepet"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example.homepet"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "2.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("com.airbnb.android:lottie:6.4.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
}
