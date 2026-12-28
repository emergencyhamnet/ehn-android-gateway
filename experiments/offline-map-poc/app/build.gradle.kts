plugins {
    id("com.android.application")
}

android {
    namespace = "org.emergencyham.offlinemappoc"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.emergencyham.offlinemappoc"
        minSdk = 29
        targetSdk = 36
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("org.maplibre.gl:android-sdk:13.8.0")
}
