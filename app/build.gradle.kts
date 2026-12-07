plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.services)
}


android {
    namespace = "com.mcbane23.parentalcontrol"
    compileSdk = 36

    defaultConfig {
        // Must match the package name registered in Firebase (app/google-services.json).
        applicationId = "com.bane23.parentalcontrol"
        minSdk = 28
        targetSdk = 36
        versionCode = 39
        versionName = "0.23.0"

        // Every phone in the family is ARM. Leaving out the emulator builds of the WebRTC
        // library keeps the app much smaller.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // Debug builds, local or on GitHub, are signed with the debug key kept in the repository.
    // Release builds are signed with the private upload key, which is never committed: the
    // Release workflow passes it in through these environment variables (docs/play-release.md).
    // Without them a release build is left unsigned.
    val uploadKeystore = System.getenv("UPLOAD_KEYSTORE_FILE").orEmpty()
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (uploadKeystore.isNotBlank()) {
            create("upload") {
                // A PKCS12 keystore uses one password for the store and the key.
                val password = System.getenv("UPLOAD_KEYSTORE_PASSWORD").orEmpty()
                storeFile = file(uploadKeystore)
                storePassword = password
                keyAlias = System.getenv("UPLOAD_KEY_ALIAS").orEmpty().ifBlank { "upload" }
                keyPassword = password
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("upload")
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
        compose = true
    }
    // The picture check's model is mapped straight from the APK, which needs it uncompressed.
    androidResources {
        noCompress += "tflite"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)

    implementation(libs.play.services.location)
    implementation(libs.osmdroid)

    // Pairing: the child phone draws a QR code (ZXing), the parent's phone reads it with
    // Google's own scanner screen, which needs no camera permission in this app.
    implementation(libs.play.services.code.scanner)
    implementation(libs.zxing.core)
    // Direct phone-to-phone connection for live screenshots and listening.
    implementation(libs.webrtc)

    // The content filter's picture check runs a small image model on the phone (child/NsfwModel.kt).
    implementation(libs.litert)

    testImplementation(libs.junit)
}
