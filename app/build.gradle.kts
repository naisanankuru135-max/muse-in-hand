plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "gg.neighbor.musedive"
    compileSdk = 36

    defaultConfig {
        applicationId = "gg.neighbor.museinhand"
        // 26: notification channels, startForegroundService and continued gestures (UPSTREAM-DESIGN.md "SDK levels").
        minSdk = 26
        targetSdk = 36
        versionCode = 10209
        versionName = "0.1.2-ogawa.9"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val fixedKeystorePath = System.getenv("SIGNING_KEYSTORE_PATH")
    val fixedStorePassword = System.getenv("SIGNING_STORE_PASSWORD")
    val fixedKeyAlias = System.getenv("SIGNING_KEY_ALIAS")
    val fixedKeyPassword = System.getenv("SIGNING_KEY_PASSWORD")
    val hasFixedKeystore = !fixedKeystorePath.isNullOrBlank() &&
        !fixedStorePassword.isNullOrBlank() &&
        !fixedKeyAlias.isNullOrBlank() &&
        !fixedKeyPassword.isNullOrBlank() &&
        file(fixedKeystorePath).exists()

    signingConfigs {
        if (hasFixedKeystore) {
            create("ogawaFixed") {
                storeFile = file(fixedKeystorePath!!)
                storePassword = fixedStorePassword
                keyAlias = fixedKeyAlias
                keyPassword = fixedKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            if (hasFixedKeystore) {
                signingConfig = signingConfigs.getByName("ogawaFixed")
            }
        }
        release {
            isMinifyEnabled = true
            vcsInfo.include = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasFixedKeystore) {
                signingConfig = signingConfigs.getByName("ogawaFixed")
            }
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        // Robolectric screenshot tests need the merged resources.
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":avatar"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)

    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

tasks.withType<Test>().configureEach {
    dependsOn(":avatar:buildHostPixel")
    inputs.files(rootProject.fileTree("avatar/build/host"))
    systemProperty("musedive.avatar.hostLibrary",
        rootProject.file("avatar/build/host/" + System.mapLibraryName("musepixel")).absolutePath)
}
