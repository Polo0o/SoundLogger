plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.polo.soundlogger"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.polo.soundlogger"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    // Signature release : keystore LOCAL non commité, fourni par variables d'env
    // (SOUNDLOGGER_KEYSTORE, SOUNDLOGGER_KEYSTORE_PASSWORD, SOUNDLOGGER_KEY_ALIAS,
    //  SOUNDLOGGER_KEY_PASSWORD). Voir README §Release.
    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("SOUNDLOGGER_KEYSTORE") ?: "../soundlogger-release.jks")
            storePassword = System.getenv("SOUNDLOGGER_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("SOUNDLOGGER_KEY_ALIAS")
            keyPassword = System.getenv("SOUNDLOGGER_KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // Icônes de navigation complètes (BarChart, History, … hors du set core).
    implementation("androidx.compose.material:material-icons-extended:1.6.8")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    // Uploads de l'export auto (spec §5) : GitHub API Contents + WebDAV
    // (OkHttp aussi pour MKCOL, non supporté par HttpURLConnection).
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
