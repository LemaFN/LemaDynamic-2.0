plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.akira.island"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.akira.island"
        minSdk = 26
        targetSdk = 35
        versionCode = 16
        versionName = "1.7.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Ключ подписи в репозитории не хранится: релизный APK собирается без подписи,
    // а подписывает его CI ключом из секретов GitHub (см. .github/workflows/android.yml).
    // Отладочная сборка подписывается обычным отладочным ключом Android Studio.
    // Feste Debug-Signatur (nur Debug, kein Geheimnis): Ohne sie erzeugt jeder GitHub-Lauf einen neuen Zufallsschlüssel,
    // und Android lehnt Updates der Debug-App mit "Paket steht in Konflikt" ab.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        // Debug-Version läuft neben dem Original (com.akira.island), ohne Signatur-Konflikt
        debug {
            applicationIdSuffix = ".lema"
        }
        // Schnelle Variante für den eigenen Gebrauch: wie "release" (R8-optimiert, nicht debugbar, deutlich flüssiger als
        // Debug, vor allem auf Mittelklasse-Handys), aber mit der festen Debug-Signatur und der ID .lema, damit sie sich
        // über die bisherige Debug-App installieren und aktualisieren lässt.
        create("lema") {
            initWith(getByName("release"))
            applicationIdSuffix = ".lema"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        // Kein Lint-Lauf beim Bauen (dauert lange, CI baut ohne Tests)
        checkReleaseBuilds = false
    }
    buildFeatures {
        compose = true
        aidl = true
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")
    implementation("androidx.palette:palette-ktx:1.0.0")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
}
