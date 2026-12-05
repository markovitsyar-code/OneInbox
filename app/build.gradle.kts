import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Sign-in IDs live in secrets.properties (not committed). See docs/SETUP.md.
val secrets = Properties().apply {
    val f = rootProject.file("secrets.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(key: String, fallback: String) = (secrets.getProperty(key) ?: fallback).trim()

val googleClientId = secret("GOOGLE_CLIENT_ID", "REPLACE_ME.apps.googleusercontent.com")
val microsoftClientId = secret("MICROSOFT_CLIENT_ID", "00000000-0000-0000-0000-000000000000")
// Google's redirect scheme is the client ID reversed, e.g. com.googleusercontent.apps.1234-abcd
val googleRedirectScheme = "com.googleusercontent.apps." + googleClientId.removeSuffix(".apps.googleusercontent.com")

android {
    namespace = "com.oneinbox.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.oneinbox.app"
        minSdk = 29
        targetSdk = 35
        // Every GitHub build gets a higher number, so each one installs as an update over the last (data, passwords and sign-ins kept).
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = 100 + build
        versionName = "0.2.$build"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$googleClientId\"")
        buildConfigField("String", "GOOGLE_REDIRECT_URI", "\"$googleRedirectScheme:/oauth2redirect\"")
        buildConfigField("String", "MICROSOFT_CLIENT_ID", "\"$microsoftClientId\"")
        buildConfigField("String", "MICROSOFT_REDIRECT_URI", "\"com.oneinbox.app://auth\"")

        manifestPlaceholders["appAuthRedirectScheme"] = "com.oneinbox.app"
        manifestPlaceholders["googleRedirectScheme"] = googleRedirectScheme
    }

    // One fixed key, so every build installs over the previous one and Google sign-in can trust its fingerprint.
    // CI can override it with its own key through environment variables (see .github/workflows/build.yml).
    signingConfigs {
        create("shared") {
            storeFile = System.getenv("ONEINBOX_KEYSTORE")?.let { file(it) } ?: rootProject.file("keystore/oneinbox-debug.jks")
            storePassword = System.getenv("ONEINBOX_KEYSTORE_PASSWORD") ?: "oneinbox-debug"
            keyAlias = System.getenv("ONEINBOX_KEY_ALIAS") ?: "oneinbox"
            keyPassword = System.getenv("ONEINBOX_KEY_PASSWORD") ?: "oneinbox-debug"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("shared")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/NOTICE.md", "/META-INF/LICENSE.md", "/META-INF/*.kotlin_module")
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.navigation.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.appauth)
    implementation(libs.play.services.auth)
    implementation(libs.security.crypto)
    implementation(libs.biometric)
    implementation(libs.javamail)
    implementation(libs.javamail.activation)
    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext)
}
