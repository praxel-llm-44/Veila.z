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
        versionCode = 13
        versionName = "0.8.1"
        buildConfigField("String", "API_BASE", "\"https://web-eosin-eta-59.vercel.app\"")
    }

    buildFeatures { buildConfig = true }

    androidResources { noCompress += "tflite" }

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
