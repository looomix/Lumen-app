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
        versionCode = 22
        versionName = "1.5.0"
        vectorDrawables { useSupportLibrary = true }
    }

    // 按 ABI 产出独立包 + 一个通用包，方便不同设备选择最小安装包。
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    // 发布签名：口令优先从环境变量读（CI/本地 shell 注入，不会落盘明文）；
    // 没有环境变量时回落到项目根的 keystore.properties（已在 .gitignore 里）。
    // 只有 keystore 文件真的存在才启用签名，否则 assembleRelease 产出未签名包，
    // 不会在 CI 里卡在 validateSigningRelease。
    val keystoreProps = rootProject.file("keystore.properties")
    val props = Properties().apply {
        if (keystoreProps.exists()) keystoreProps.inputStream().use { load(it) }
    }
    val envPass = System.getenv("LUMEN_STORE_PASS")
    val envKeyPass = System.getenv("LUMEN_KEY_PASS")
    val storePath = System.getenv("LUMEN_STORE_FILE") ?: props.getProperty("storeFile")
    val ksFile = storePath?.let { rootProject.file(it) }
    val storePass = envPass ?: props.getProperty("storePassword")
    val signingReady = ksFile != null && ksFile.exists() && !storePass.isNullOrBlank()
    if (signingReady) {
        signingConfigs.create("release") {
            storeFile = ksFile
            storePassword = storePass
            keyAlias = System.getenv("LUMEN_KEY_ALIAS") ?: props.getProperty("keyAlias")
            keyPassword = envKeyPass ?: storePass
        }
    }

    buildTypes {
        release {
            // R8：压缩 + 混淆 + 资源裁剪。JNI / WireGuard / 系统组件靠 proguard-rules.pro 保命。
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")

    // Cloudflare WARP 走标准 WireGuard 协议，直接复用官方 userspace 后端（wireguard-go）。
    implementation("com.wireguard.android:tunnel:1.0.20260102")

    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}

