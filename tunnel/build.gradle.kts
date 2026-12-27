plugins { id("com.android.library") }
android {
    namespace = "com.wireguard.android.tunnel"
    compileSdk = 35
    defaultConfig {
        minSdk = 24
        externalNativeBuild {
            cmake {
                targets("libwg-go.so")
                arguments("-DGRADLE_USER_HOME=${project.gradle.gradleUserHomeDir}", "-DANDROID_PACKAGE_NAME=com.wireguard.android")
            }
        }
    }
    externalNativeBuild { cmake { path("tools/CMakeLists.txt") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { checkReleaseBuilds = false }
}
dependencies {
    implementation("androidx.annotation:annotation:1.9.1")
    implementation("androidx.collection:collection:1.4.5")
    compileOnly("com.google.code.findbugs:jsr305:3.0.2")
}
