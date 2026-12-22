import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.lumen.network"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lumen.network"
        minSdk = 24
        targetSdk = 35
        versionCode = 27
        versionName = "1.6.3"
        vectorDrawables { useSupportLibrary = true }
    }

    // Produce per-ABI APKs plus one universal APK so every device can pick the smallest package.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }

    // Release signing: passwords come from environment variables first (CI / local shell, never on disk);
    // without them we fall back to keystore.properties in the project root (already in .gitignore).
    // Signing is only enabled when the keystore file really exists, otherwise assembleRelease emits an
    // unsigned APK and CI does not get stuck on validateSigningRelease.
    val keystoreProps = rootProject.file("keystore.properties")
    val props = Properties().apply {
        if (keystoreProps.exists()) keystoreProps.inputStream().use { load(it) }
    }
    val envPass = System.getenv("LUMEN_STORE_PASS")
    val envKeyPass = System.getenv("LUMEN_KEY_PASS")
    val storePath = System.getenv("LUMEN_STORE_FILE") ?: props.getProperty("storeFile")
    val ksFile = storePath?.let { rootProject.file(it) }
    val storePass = envPass ?: props.getProperty("storePassword")
    val keyAliasValue = System.getenv("LUMEN_KEY_ALIAS") ?: props.getProperty("keyAlias")
    val signingReady = ksFile != null && ksFile.exists() &&
        !storePass.isNullOrBlank() && !keyAliasValue.isNullOrBlank()
    if (signingReady) {
        signingConfigs.create("release") {
            storeFile = ksFile
            storePassword = storePass
            keyAlias = keyAliasValue
            keyPassword = envKeyPass ?: storePass
        }
    }

    buildTypes {
        release {
            // R8: shrink, obfuscate and strip resources. JNI facades, manifest components and JSON data
            // classes are kept alive by proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signingReady) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")

    // Do NOT add com.wireguard.android:tunnel back. WireGuard is compiled into liblumenengine.so, which
    // already carries its own Go runtime; two Go runtimes in one process fight over the SIGSEGV handler
    // and crash with signal 11. Keeping that dependency would only waste 8 MB and reintroduce the bug.

    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}