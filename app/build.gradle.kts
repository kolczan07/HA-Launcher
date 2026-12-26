plugins {
    id("com.android.application")
}

// Wersja z -P (GitHub Actions) lub domyślna (lokalnie)
val propVersionName = (project.findProperty("versionName") as String?) ?: "0.1"
val propVersionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1

// Klucz podpisu: w CI ścieżka z KEYSTORE_FILE, lokalnie release.jks w katalogu projektu
val ksFile = file(System.getenv("KEYSTORE_FILE") ?: "$rootDir/release.jks")

android {
    namespace = "pl.mdinstal.launcher"
    compileSdk = 37

    defaultConfig {
        applicationId = "pl.mdinstal.launcher"
        minSdk = 29
        // Od 36 system nie wywołuje już onBackPressed, którego używa ekran główny
        targetSdk = 35
        versionCode = propVersionCode
        versionName = propVersionName
    }

    signingConfigs {
        create("release") {
            storeFile = ksFile
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
            keyAlias = System.getenv("KEY_ALIAS") ?: "mdinstal"
            keyPassword = System.getenv("KEY_PASSWORD") ?: ""
        }
    }

    buildTypes {
        // Ten sam podpis w obu wariantach, więc debug i wydanie aktualizują się nawzajem
        debug {
            // To ta wersja trafia na telefon, a tryb debugowania wyłącza optymalizacje Androida i animacje tną
            isDebuggable = false
            if (ksFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // Aplikacja nie idzie do Google Play, targetSdk 35 jest celowy
        disable += "ExpiredTargetSdkVersion"
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // FileProvider: przekazanie pobranego APK instalatorowi
    implementation("androidx.core:core:1.13.1")
    testImplementation("junit:junit:4.13.2")
    // W testach na komputerze klasy org.json z Androida są puste
    testImplementation("org.json:json:20240303")
}
