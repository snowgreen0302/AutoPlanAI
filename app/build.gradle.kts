import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// local.properties에서 TMAP_API_KEY 안전하게 불러오기 (GitHub 비공개)
val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localPropertiesFile.inputStream().use { localProperties.load(it) }
}
val tmapApiKey = localProperties.getProperty("TMAP_API_KEY")
    ?.trim()
    ?.removeSurrounding("\"")
    ?: ""

android {
    namespace = "com.autoplan.ai"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.autoplan.ai"
        minSdk = 26
        targetSdk = 34
        versionCode = 15
        versionName = "15.0"

        // Kotlin 코드에서 BuildConfig.TMAP_API_KEY로 접근
        buildConfigField("String", "TMAP_API_KEY", "\"$tmapApiKey\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.cardview:cardview:1.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // PyTorch Mobile Lite 2.1.0 (PyTorch 2.x / bytecode v10 .ptl 모델 지원)
    implementation("org.pytorch:pytorch_android_lite:2.1.0")

    // JSON 직렬화
    implementation("com.google.code.gson:gson:2.11.0")
}
