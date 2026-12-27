plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "io.wtune"
    compileSdk = 35
    defaultConfig { applicationId = "io.github.luminouscrystal.warptuner"; minSdk = 24; targetSdk = 35; versionCode = 17; versionName = "1.3.0" }
    buildFeatures { compose = true }
    // CI supplies the permanent key; local builds fall back to the debug key.
    val keystore = System.getenv("KEYSTORE_FILE")
    if (keystore != null) signingConfigs.create("release") {
        storeFile = file(keystore)
        storePassword = System.getenv("KEYSTORE_PASSWORD")
        keyAlias = "warptuner"
        keyPassword = System.getenv("KEYSTORE_PASSWORD")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    lint { checkReleaseBuilds = false }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging {
        jniLibs.useLegacyPackaging = true
        resources.excludes += "META-INF/versions/**"
    }
}
dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.3")
    implementation("com.wireguard.android:tunnel:1.0.20230706")
    implementation("com.materialkolor:material-kolor:2.0.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
}
