plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.glocus26.planque.glass"
    compileSdk { version = release(37) }

    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.annotation)
}
