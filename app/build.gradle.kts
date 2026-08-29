import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.starrynight.paperkite"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.starrynight.paperkite"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val props = Properties().apply {
                val f = rootProject.file("keystore.properties")
                if (f.exists()) f.inputStream().use { load(it) }
            }
            storeFile = rootProject.file("release.keystore")
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias", "paperkite")
            keyPassword = props.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            // 关闭 R8 优化/裁剪：Shizuku UserService 依赖系统类反射与 AIDL，
            // 开启 minify 可能误裁剪导致授权失败，暂保持关闭。
            optimization {
                enable = false
            }
        }
    }
    buildFeatures {
        aidl = true
        buildConfig = true
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")

    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.androidx.recyclerview)

    // Navigation
    implementation(libs.navigation.fragment.ktx)
    implementation(libs.navigation.ui.ktx)

    // Lifecycle
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.lifecycle.livedata.ktx)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Gson
    implementation(libs.gson)

    // Fragment KTX
    implementation(libs.androidx.fragment.ktx)

    // FlexboxLayout
    implementation(libs.flexbox)

    // Shizuku
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
