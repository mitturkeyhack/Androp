plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlin)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
}
android {
    namespace = "com.erkamyazilim.androp"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "com.erkamyazilim.androp"
        minSdk = 24
        targetSdk = 35
        versionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 1
        buildConfigField("String","FEED","\"${providers.gradleProperty("updateFeed").orNull ?: "surum.json"}\"")
        versionName = providers.gradleProperty("versionName").orNull ?: "1.0.0"
    }
    val keys = listOf("KEYSTORE","KEYSTORE_PASSWORD","KEY_ALIAS","KEY_PASSWORD").map { System.getenv("ANDROP_$it") }
    val signing = if (keys.all { !it.isNullOrBlank() }) signingConfigs.create("production") {
        storeFile = rootProject.file(keys[0]!!)
        storePassword = keys[1]
        keyAlias = keys[2]
        keyPassword = keys[3]
    } else signingConfigs.getByName("debug")
    buildTypes.getByName("release") {
        signingConfig = signing
        isMinifyEnabled = false
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(project(":link"))
    implementation(libs.zxing)
    implementation(libs.camera2)
    implementation(libs.cameraLifecycle)
    implementation(libs.cameraView)
    testImplementation("junit:junit:4.13.2")
    implementation(platform(libs.bom))
    implementation(libs.nearby)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
}
