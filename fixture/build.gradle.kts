plugins { id("com.android.application") }
android {
    namespace = "app.darrio.fixture"
    compileSdk = 36
    sourceSets.getByName("main").assets.srcDir("../app/src/main/assets")
    buildToolsVersion = "36.0.0"
    defaultConfig { applicationId = "app.darrio.fixture"; minSdk = 26; targetSdk = 36 }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

dependencies {
    implementation("androidx.core:core:1.16.0")
    implementation("com.google.zxing:core:3.5.3")
}
