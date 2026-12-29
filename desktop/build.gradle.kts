import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.0.21"
    kotlin("plugin.compose") version "2.0.21"
    kotlin("plugin.serialization") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.3"
}
val surum = providers.gradleProperty("surum").orNull ?: "1.0.0"

// Aktarım dili Android ile tek kaynaktan gelir: dosyalar kopyalanıp düzenlenmez, derlemede buradan alınır.
val ortak = tasks.register<Sync>("ortak") {
    into(layout.buildDirectory.dir("ortak"))
    from("../link/src/main/java") { include("**/Names.kt", "**/Lan.kt", "**/NetLink.kt", "**/NetPipe.kt", "**/Records.kt", "**/Wire.kt") }
    from("../app/src/main/java") { include("**/nearby/Protocol.kt", "**/transfer/Blocks.kt") }
}
kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDir(ortak) }
}
dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    testImplementation(kotlin("test-junit"))
}
tasks.processResources { val v = surum; inputs.property("surum", v); filesMatching("surum.txt") { expand("surum" to v) } }
compose.desktop.application {
    mainClass = "com.erkamyazilim.androp.MainKt"
    jvmArgs("-Xmx768m", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
    nativeDistributions {
        targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg, TargetFormat.Deb)
        packageName = "Androp"
        packageVersion = surum.substringBefore('-')
        // Kurulum aracı (WiX) burada Türkçe harf kabul etmiyor.
        vendor = "Erkam Yazilim"
        description = "Androp"
        modules("jdk.crypto.ec", "jdk.unsupported", "java.instrument")
        windows {
            iconFile = file("simge/androp.ico"); menu = true; menuGroup = "Androp"; shortcut = true
            // Yönetici izni istemeden kullanıcıya kurulur; yeni sürüm eskisinin üstüne geçer.
            perUserInstall = true; upgradeUuid = "6f1a3a5e-6f0b-4a53-9a0e-2d9b2f7c5a11"
        }
        linux { iconFile = file("simge/androp.png") }
    }
}
