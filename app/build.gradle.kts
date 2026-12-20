plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// This library is also included as :controller in the integrated receiver build.
// Keep generated files separate from standalone :app checks (different project identity).
if (project.name == "controller") {
    layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("teslahub-controller"))
}

android {
    namespace = "com.teslahub.app"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        targetSdk = 35
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    testImplementation("junit:junit:4.13.2")
}
