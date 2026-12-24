import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

val signingStorePath = providers.environmentVariable("SIGNING_KEYSTORE_PATH").orNull
    ?: keystoreProperties.getProperty("storeFile")
val signingStorePassword = providers.environmentVariable("SIGNING_STORE_PASSWORD").orNull
    ?: keystoreProperties.getProperty("storePassword")
val signingKeyAlias = providers.environmentVariable("SIGNING_KEY_ALIAS").orNull
    ?: keystoreProperties.getProperty("keyAlias")
val signingKeyPassword = providers.environmentVariable("SIGNING_KEY_PASSWORD").orNull
    ?: keystoreProperties.getProperty("keyPassword")

val signingStoreFile = signingStorePath?.takeIf { it.isNotBlank() }?.let { rootProject.file(it) }
val hasReleaseSigning = signingStoreFile != null &&
    signingStoreFile.exists() &&
    !signingStorePassword.isNullOrBlank() &&
    !signingKeyAlias.isNullOrBlank() &&
    !signingKeyPassword.isNullOrBlank()

val baseVersionName = "1.1"
val appVersionCode = providers.environmentVariable("APP_VERSION_CODE")
    .orNull?.toIntOrNull() ?: 1
val appVersionName = providers.environmentVariable("APP_VERSION_NAME")
    .orNull?.takeIf { it.isNotBlank() } ?: baseVersionName

android {
    namespace = "com.joshuajhill.googlehealthlogger"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.joshuajhill.googlehealthlogger"
        minSdk = 37
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = signingStoreFile
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            optimization {
                enable = true
            }
        }
    }
    buildFeatures {
        compose = true
    }

    composeOptions {
        // 1.5.14 matches Kotlin 1.9.24. If using 1.9.22, change to "1.5.8"
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Health Connect Client
    implementation(libs.androidx.connect.client)

    // Image loading
    implementation(libs.coil.compose)

    // Networking
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
}