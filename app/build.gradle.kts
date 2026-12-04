import java.net.URL

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.vrbox.mr"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.vrbox.mr"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0-mvp"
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
}

// Auto-download Google MediaPipe Hand Landmarker model on first Gradle sync/build
val downloadHandLandmarkerModel by tasks.registering {
    val assetsDir = file("src/main/assets")
    val modelFile = File(assetsDir, "hand_landmarker.task")
    outputs.file(modelFile)
    doLast {
        if (!modelFile.exists()) {
            assetsDir.mkdirs()
            val modelUrl = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
            println("Downloading MediaPipe hand_landmarker.task...")
            URL(modelUrl).openStream().use { input ->
                modelFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            println("Downloaded hand_landmarker.task successfully.")
        }
    }
}

tasks.named("preBuild") {
    dependsOn(downloadHandLandmarkerModel)
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    // CameraX for low-latency passthrough frames
    val cameraxVersion = "1.3.4"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")

    // Google MediaPipe Hand Landmarker (On-Device AI Hand Tracking)
    implementation("com.google.mediapipe:tasks-vision:0.10.14")
}
