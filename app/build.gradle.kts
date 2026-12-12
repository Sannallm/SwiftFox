import java.util.Base64

plugins {
    id("com.android.application")
}

// 内置浏览器内核：GeckoView（Mozilla Gecko 引擎），随 APK 打包，不依赖系统 WebView。
val geckoVersion = "162.0.20261204170453"

android {
    namespace = "com.swiftfox.browser"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.swiftfox.browser"
        minSdk = 28
        targetSdk = 37
        versionCode = 2
        versionName = "1.1.0"
        multiDexEnabled = true
        buildConfigField("String", "GITHUB_OWNER", "\"Sannallm\"")
        buildConfigField("String", "GITHUB_REPO", "\"SwiftFox\"")
        // 内置 GeckoView 内核版本（随 APK 打包，不依赖系统 WebView）
        buildConfigField("String", "GECKO_VERSION", "\"$geckoVersion\"")
    }

    signingConfigs {
        create("release") {
            storeFile = file("swiftfox-release.jks")
            storePassword = "123456"
            keyAlias = "swiftfox"
            keyPassword = "123456"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            ndk {
                // 内置 libxul 体积很大，正式包仅保留主流 ARM ABI
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
            ndk {
                // 调试包面向模拟器/真机联调
                abiFilters += listOf("x86_64")
            }
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            // GeckoView 需要按传统方式解压 .so 后才能正常加载
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/license.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/notice.txt",
                "META-INF/*.kotlin_module"
            )
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.mozilla.geckoview:geckoview:$geckoVersion")
}

// GeckoView 会传递依赖较新的 AndroidX 组件，这里统一锁定到与 AGP 8.13 / compileSdk 36 兼容的版本。
configurations.all {
    resolutionStrategy {
        force(
            "org.jetbrains.kotlin:kotlin-stdlib:2.2.0",
            "org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.2.0",
            "org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.2.0",
            "androidx.core:core:1.13.1",
            "androidx.core:core-ktx:1.13.1",
            "androidx.annotation:annotation:1.8.0",
            "androidx.lifecycle:lifecycle-common:2.8.4",
            "androidx.lifecycle:lifecycle-runtime:2.8.4",
            "androidx.lifecycle:lifecycle-runtime-ktx:2.8.4",
            "androidx.lifecycle:lifecycle-viewmodel:2.8.4",
            "androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.4",
            "androidx.lifecycle:lifecycle-livedata:2.8.4",
            "androidx.lifecycle:lifecycle-livedata-core:2.8.4",
            "androidx.lifecycle:lifecycle-process:2.8.4",
            "androidx.lifecycle:lifecycle-service:2.8.4",
            "androidx.media3:media3-common:1.4.1",
            "androidx.media3:media3-exoplayer:1.4.1",
            "androidx.media3:media3-exoplayer-hls:1.4.1",
            "androidx.media3:media3-datasource:1.4.1",
            "androidx.media3:media3-extractor:1.4.1",
            "androidx.media3:media3-decoder:1.4.1",
            "androidx.media3:media3-database:1.4.1",
            "androidx.media3:media3-container:1.4.1",
            "androidx.media3:media3-ui:1.4.1"
        )
    }
}

// 仓库中不提交二进制字体：以 base64 保存，构建时还原 Material Icons 字体。
val materialIconsB64 = rootProject.file("tools/material_icons.ttf.b64")
val materialIconsFont = file("src/main/res/font/material_icons.ttf")
val prepareFont = tasks.register("prepareFont") {
    doLast {
        if (!materialIconsFont.exists() && materialIconsB64.exists()) {
            materialIconsFont.parentFile.mkdirs()
            materialIconsFont.writeBytes(
                Base64.getDecoder().decode(materialIconsB64.readText())
            )
        }
    }
}
tasks.named("preBuild").configure { dependsOn(prepareFont) }
