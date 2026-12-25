plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.veila"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.veila"
        minSdk = 30
        targetSdk = 35
        versionCode = 18
        versionName = "0.10.2"
        buildConfigField("String", "API_BASE", "\"https://web-eosin-eta-59.vercel.app\"")
    }

    // For Google Play: an upload key kept by the family, never in the repository. Given through
    // environment variables when building the release bundle (./gradlew bundleRelease).
    val uploadKey = System.getenv("VEILA_UPLOAD_KEYSTORE")
    signingConfigs {
        if (uploadKey != null) create("upload") {
            storeFile = file(uploadKey)
            storePassword = System.getenv("VEILA_UPLOAD_STORE_PASSWORD")
            keyAlias = System.getenv("VEILA_UPLOAD_KEY_ALIAS") ?: "upload"
            keyPassword = System.getenv("VEILA_UPLOAD_KEY_PASSWORD") ?: System.getenv("VEILA_UPLOAD_STORE_PASSWORD")
        }
    }
    buildTypes {
        getByName("release") {
            if (uploadKey != null) signingConfig = signingConfigs.getByName("upload")
        }
    }

    buildFeatures { buildConfig = true }

    androidResources { noCompress += "tflite" }

    lint { checkReleaseBuilds = false }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.systemProperty("veila.live", System.getenv("VEILA_LIVE") ?: "") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation("org.tensorflow:tensorflow-lite:2.17.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}

tasks.withType<Test>().configureEach {
    // Screens drawn by the Robolectric tests land here as PNGs.
    systemProperty("veila.shots", layout.buildDirectory.dir("screens").get().asFile.absolutePath)
}
