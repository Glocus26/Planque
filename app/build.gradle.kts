import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Coordonnées publiques du serveur : local.properties (supabase.url, supabase.publishableKey), ou
// variables d'environnement SUPABASE_URL et SUPABASE_PUBLISHABLE_KEY. Sans elles, l'app se compile
// mais indique qu'elle n'est reliée à aucun serveur. Ne jamais y mettre la clé secrète.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use(::load)
}
fun serverSetting(property: String, variable: String): String =
    (localProperties.getProperty(property) ?: providers.environmentVariable(variable).orNull).orEmpty().trim()

val supabaseUrl = serverSetting("supabase.url", "SUPABASE_URL")
val supabaseKey = serverSetting("supabase.publishableKey", "SUPABASE_PUBLISHABLE_KEY")
require(!supabaseKey.startsWith("sb_secret_")) { "supabase.publishableKey contient la clé secrète" }

// Clé de signature de release, jamais versionnée. Sans elle, la release se construit non signée.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}

android {
    namespace = "io.github.glocus26.planque"
    compileSdk { version = release(37) }

    defaultConfig {
        applicationId = "io.github.glocus26.planque"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "0.10.0"

        // Les téléphones. Les PC et émulateurs x86 ne servent qu'au développement.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }

        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabaseKey\"")
    }

    signingConfigs {
        if (!keystoreProperties.isEmpty) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            ndk { abiFilters += "x86_64" }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // L'APK s'échange en 4G : mieux vaut un fichier compressé qu'une installation plus légère.
    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":glass"))

    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.livekit)
    implementation(libs.maplibre)
    implementation(libs.material)
    implementation(libs.supabase.auth)
    implementation(libs.supabase.functions)
    implementation(libs.supabase.postgrest)
    implementation(libs.supabase.realtime)
    implementation(libs.zxing.core)
    implementation(libs.zxing.embedded)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
