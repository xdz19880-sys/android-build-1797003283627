plugins { id("com.android.application") }

android {
    namespace = "com.titanai.offline"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.titanai.offline"
        minSdk = 26
        targetSdk = 35
        versionCode = 9
        versionName = "3.3.0"
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild {
            cmake { cppFlags += listOf("-std=c++17", "-O3") }
        }
    }
    buildFeatures { buildConfig = true }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    packaging { jniLibs { useLegacyPackaging = true } }
}
