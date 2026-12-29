import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val signingFile = rootProject.file("private/signing.properties")
val signing = Properties().also { if (signingFile.exists()) signingFile.inputStream().use(it::load) }

android {
    namespace = "app.darrio.guard"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "app.darrio.guard"
        minSdk = 26
        targetSdk = 36
        versionCode = 10001
        versionName = "1.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }
    signingConfigs {
        if (signingFile.exists()) create("publisher") {
            storeFile = rootProject.file("private/darrio.p12")
            storePassword = signing.getProperty("password")
            keyAlias = "darrio"
            keyPassword = storePassword
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".dev" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signingFile.exists()) signingConfig = signingConfigs.getByName("publisher")
        }
    }
    splits {
        abi {
            isEnable = !project.hasProperty("quick")
            reset()
            include("armeabi-v7a","arm64-v8a","x86_64","x86")
            isUniversalApk = true
        }
    }
    if (project.hasProperty("quick")) defaultConfig.ndk.abiFilters.add("x86_64")
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true; buildConfig = true; aidl = true }
    packaging {
        jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/*.so" }
        resources.excludes += listOf("META-INF/AL2.0","META-INF/LGPL2.1","META-INF/DEPENDENCIES")
        resources.merges += listOf("META-INF/LICENSE","META-INF/NOTICE")
    }
    testOptions { animationsDisabled = true }
    lint { abortOnError = true; disable += "GradleDependency" }
}
kotlin { jvmToolchain(21); compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

val verifyRules by tasks.registering {
    val input = file("src/main/assets/routing-v2.json")
    inputs.file(input)
    doLast {
        val hash = MessageDigest.getInstance("SHA-256").digest(input.readBytes()).joinToString("") { "%02x".format(it) }
        check(hash == "be61afeabf0c952bd8b1b485fb782207c98cd09bd1d0ac6f999e128fcb9e7c57") { "二维码原始规则发生变化，构建已中止" }
    }
}
tasks.named("preBuild") { dependsOn(verifyRules) }

dependencies {
    implementation(files("libs/libv2ray.aar"))
    implementation(platform("androidx.compose:compose-bom:2025.08.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.yaml:snakeyaml:2.4")
    testImplementation("org.json:json:20250517")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}

