plugins {
    id("com.android.application")      // AGP 9 ya trae Kotlin
}

android {
    namespace = "com.xeland314.pixeldesk"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.xeland314.pixeldesk"
        minSdk = 27                    // WallpaperColors y lockHardwareCanvas
        targetSdk = 36
        versionCode = 3
        versionName = "0.2.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

// Sin dependencias en la app: solo el framework de Android.
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")     // en las pruebas, el de Android está vacío
}
