import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    id("org.jetbrains.compose")
}

kotlin {
    sourceSets["main"].kotlin.srcDir("../../shared/src/main/kotlin")
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-moshi:2.11.0")
    implementation("com.squareup.moshi:moshi-kotlin:1.15.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("org.xerial:sqlite-jdbc:3.45.3.0")
    implementation("org.apache.commons:commons-csv:1.10.0")
}

compose.desktop {
    application {
        mainClass = "com.attendance.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "AttendanceJournal"
            packageVersion = "2.0.0"
            description = "Журнал посещаемости"
            copyright = "2025"
            windows {
                menuGroup = "AttendanceJournal"
                upgradeUuid = "a1b2c3d4-e5f6-7890-abcd-ef1234567890"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                // Icon is optional: the repository build uses jpackage and ships without a binary icon asset.
            }
        }
    }
}
