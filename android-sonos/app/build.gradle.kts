plugins {
    id("com.android.application") version "8.4.1"
    id("org.jetbrains.kotlin.android") version "1.9.24"
}

android {
    namespace = "os.son.trinhduyetweb"
    compileSdk = 34

    defaultConfig {
        applicationId = "os.son.trinhduyetweb.v0_0_1"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "0.0.1"
        buildConfigField("String", "SONOS_PRODUCT_ID", "\"Os.Son.trinhduyetweb.0.0.1\"")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.webkit:webkit:1.11.0")
}
