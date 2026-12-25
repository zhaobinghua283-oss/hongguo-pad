plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.hongguo.android"
    compileSdk = 36
    defaultConfig {
        // 独立包名，可以和原版 OOIUa/hongguo-android 同时装在一台机器上，互不覆盖数据。
        applicationId = "com.hongguo.pad"
        minSdk = 26
        targetSdk = 36
    versionCode = providers.gradleProperty("appVersionCode").orElse("131").get().toInt()
    versionName = providers.gradleProperty("appVersionName").orElse("1.3.1-pad").get()
        // 应用内更新走自建发布仓库的 update.json（界面不展示仓库地址）；包名/签名与官方发布版不同，不能混用。
        buildConfigField("String", "UPDATE_REPOSITORY", "\"zhaobinghua283-oss/hongguo-pad\"")
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"https://github.com/zhaobinghua283-oss/hongguo-pad/releases/latest/download/update.json\"")
        testInstrumentationRunner = "com.hongguo.android.HongguoTestRunner"
    }
    signingConfigs {
        create("release") {
            storeFile = file("../keystore/hongguo-pad.jks")
            storePassword = providers.gradleProperty("hongguoStorePassword").orElse("hongguo2024").get()
            keyAlias = "hongguo"
            keyPassword = providers.gradleProperty("hongguoKeyPassword").orElse("hongguo2024").get()
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // 用本地 keystore 自签，保证升级安装时签名一致。
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2025.08.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.79")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.08.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
