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
    // 两者都没有时不配置签名，assembleRelease 仍能产出未签名包供验证。
    val keystoreProps = rootProject.file("keystore.properties")
    val envPass = System.getenv("LUMEN_STORE_PASS")
    val envKeyPass = System.getenv("LUMEN_KEY_PASS")
    val signingReady = keystoreProps.exists() || envPass != null
    signingConfigs {
        if (signingReady) {
            create("release") {
                val p = Properties().apply {
                    if (keystoreProps.exists()) keystoreProps.inputStream().use { load(it) }
                }
                storeFile = rootProject.file(System.getenv("LUMEN_STORE_FILE") ?: p.getProperty("storeFile"))
                storePassword = envPass ?: p.getProperty("storePassword")
                keyAlias = System.getenv("LUMEN_KEY_ALIAS") ?: p.getProperty("keyAlias")
                keyPassword = envKeyPass ?: envPass ?: p.getProperty("keyPassword")
            }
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

