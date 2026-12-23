plugins { alias(libs.plugins.android); alias(libs.plugins.kotlin); alias(libs.plugins.compose) }
android {
    namespace = "com.erkamyazilim.androp.kablo"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "com.erkamyazilim.androp.kablo"
        minSdk = 24; targetSdk = 35
        versionCode = providers.gradleProperty("kabloKod").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("kabloAd").orNull ?: "1"
    }
    val keys = listOf("KEYSTORE","KEYSTORE_PASSWORD","KEY_ALIAS","KEY_PASSWORD").map { System.getenv("ANDROP_$it") }
    val signing = if (keys.all { !it.isNullOrBlank() }) signingConfigs.create("production") { storeFile = rootProject.file(keys[0]!!); storePassword = keys[1]; keyAlias = keys[2]; keyPassword = keys[3] } else signingConfigs.getByName("debug")
    buildTypes.getByName("release") { signingConfig = signing; isMinifyEnabled = false }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(project(":link"))
    implementation(platform(libs.bom))
    implementation("androidx.compose.ui:ui"); implementation("androidx.compose.material3:material3"); implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.10.0"); implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
}
