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
    from("../link/src/main/java") { include("**/Lan.kt", "**/NetLink.kt", "**/NetPipe.kt", "**/Records.kt", "**/Wire.kt") }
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
    nativeDistributions {
        targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg, TargetFormat.Deb)
        packageName = "Androp"
        packageVersion = surum.substringBefore('-')
        vendor = "Erkam Yazılım"
        description = "Telefon, tablet ve bilgisayar arasında dosya gönder"
    }
}
