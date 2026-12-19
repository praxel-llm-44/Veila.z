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
        versionCode = 7
        versionName = "0.5.0"
        buildConfigField("String", "API_BASE", "\"https://web-eosin-eta-59.vercel.app\"")
    }

    buildFeatures { buildConfig = true }

    androidResources { noCompress += "tflite" }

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
}
