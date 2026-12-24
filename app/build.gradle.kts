plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

// 每次交付递增 versionCode，避免系统提示「安装同一版本」；
// APK 文件名带 V<versionCode> 便于识别，防止装错版本。
val appVersionCode = 105
val appVersionName = "3.01"

android {
    namespace = "com.parcel.redesign"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.parcel.redesign"
        minSdk = 24
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        // 仅保留中文/英文资源，剔除依赖库里的其它语言（安全的体积瘦身）
        resourceConfigurations += listOf("zh", "en")
    }
    // 说明：不启用 R8 代码压缩/资源压缩——上一版 v2.18 开启后导致运行时闪退，
    // 为保证稳定性已回退；保留删除冗余代码/资源 + 语言限制 + 后台异步加载等改动。

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("io.github.moriafly:salt-ui:3.1.0")
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("io.nayuki:qrcodegen:1.8.0")
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
    implementation("org.jetbrains.compose.runtime:runtime:1.13.0")
    implementation("org.jetbrains.compose.ui:ui:1.13.0")
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("androidx.compose.material:material-icons-core:1.7.3")
}

// 自定义 APK 文件名：带 V<versionCode> 与构建类型，便于识别、防止装错版本
androidComponents {
    onVariants(selector().all()) { variant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("parcel-redesign-V${appVersionCode}-${variant.buildType}.apk")
        }
    }
}
