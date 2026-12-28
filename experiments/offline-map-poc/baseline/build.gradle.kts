plugins {
    id("com.android.application")
}

android {
    namespace = "org.emergencyham.offlinemapbaseline"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.emergencyham.offlinemapbaseline"
        minSdk = 29
        targetSdk = 36
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
