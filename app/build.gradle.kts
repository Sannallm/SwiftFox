import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.swiftfox.browser"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.swiftfox.browser"
        minSdk = 28
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
        multiDexEnabled = true
        buildConfigField("String", "GITHUB_OWNER", "\"Sannallm\"")
        buildConfigField("String", "GITHUB_REPO", "\"SwiftFox\"")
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
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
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
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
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
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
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
