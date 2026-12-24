plugins { id("com.android.application") }

android {
    namespace = "dev.arnold.ahorroextremo"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "dev.arnold.ahorroextremo"
        minSdk = 28
        targetSdk = 34
        versionCode = 2
        versionName = "0.2-seguro"
    }
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        getByName("release") { isMinifyEnabled = false }
    }
}

dependencies {
    val shizuku = "13.1.5"
    implementation("dev.rikka.shizuku:api:" + shizuku)
    implementation("dev.rikka.shizuku:provider:" + shizuku)
}
