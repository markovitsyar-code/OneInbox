import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.0.21"
    kotlin("plugin.serialization") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.0"
}

// 1.0.<GitHub run number> on the build server, 1.0.0 locally.
val appVersion = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")

/*
 * Code shared with the Android app: the logic (sorting, learning, filters), the connectors
 * (Gmail, Outlook, Teams, email, Jira, Confluence, Slack, Zoho), Google Drive sync, the 5 designs and the message rows.
 * Copied from ../app at build time so both apps always use the same code.
 */
val sharedSources = tasks.register<Sync>("sharedSources") {
    from("../app/src/main/java/com/oneinbox/app") {
        include(
            "domain/**", "cloud/**",
            "data/SettingsModel.kt", "data/Contracts.kt", "data/Accounts.kt",
            "sync/Http.kt", "sync/GmailConnector.kt", "sync/GraphConnectors.kt", "sync/ImapConnector.kt",
            "sync/TokenConnectors.kt", "sync/SyncEngine.kt",
            "ui/theme/Theme.kt", "ui/Common.kt", "ui/home/Rows.kt",
        )
    }
    into(layout.buildDirectory.dir("shared/com/oneinbox/app"))
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    sourceSets["main"].kotlin.srcDir(sharedSources)
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

val generateVersion = tasks.register("generateVersion") {
    val out = layout.buildDirectory.dir("generated/version")
    outputs.dir(out)
    inputs.property("v", appVersion)
    doLast {
        val f = out.get().file("com/oneinbox/app/desktop/Version.kt").asFile
        f.parentFile.mkdirs()
        f.writeText("package com.oneinbox.app.desktop\n\nconst val APP_VERSION = \"$appVersion\"\n")
    }
}
kotlin.sourceSets["main"].kotlin.srcDir(generateVersion)

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.sun.mail:javax.mail:1.6.2")
    implementation("com.sun.activation:javax.activation:1.2.0")
    implementation("net.java.dev.jna:jna-platform:5.14.0")
    testImplementation(kotlin("test"))
}

compose.desktop {
    application {
        mainClass = "com.oneinbox.app.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "OneInbox"
            packageVersion = appVersion
            description = "All your messages in one inbox"
            vendor = "One Inbox"
            includeAllModules = true
            windows {
                iconFile.set(project.file("packaging/OneInbox.ico"))
                upgradeUuid = "6f1c3a52-6a7e-4f4f-9a43-0b1e1d0c7a11"
                menuGroup = "One Inbox"
            }
        }
    }
}

// Screenshots for the user guide (runs on the build server, no window needed).
tasks.register<JavaExec>("screenshots") {
    dependsOn("classes")
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.oneinbox.app.desktop.ScreenshotsKt")
    val out = layout.buildDirectory.dir("shots").get().asFile
    args(out.absolutePath)
    environment("LOCALAPPDATA", layout.buildDirectory.dir("shotsdata").get().asFile.absolutePath)
    systemProperty("java.awt.headless", "true")
}
