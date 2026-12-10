plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Imza bilgisi yalniz ortam degiskenlerinden gelir (GitHub Actions); depoda sir yok.
val keystoreYolu: String? = System.getenv("KEYSTORE_PATH")

android {
    namespace = "tv.canli.basit"
    compileSdk = 35

    defaultConfig {
        applicationId = "tv.canli.basit"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.9"
    }

    signingConfigs {
        if (keystoreYolu != null) {
            create("release") {
                storeFile = file(keystoreYolu)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = "canlitv"
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystoreYolu != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-ui:$media3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
