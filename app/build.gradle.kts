plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.smsmax"
    compileSdk = 34

    defaultConfig {
        applicationId = "ru.smsmax"
        minSdk = 26
        targetSdk = 34
        versionCode = 5
        versionName = "0.4.1"
    }

    // Постоянный ключ подписи. Без него CI подписывает каждую сборку новым
    // debug-ключом, и Android отказывается ставить обновление поверх —
    // приходится удалять приложение и заново логиниться в MAX.
    val ks = file("keystore.jks")
    if (ks.exists()) {
        signingConfigs {
            create("stable") {
                storeFile = ks
                storePassword = "smsmax2026"
                keyAlias = "smtomax"
                keyPassword = "smsmax2026"
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (ks.exists()) signingConfig = signingConfigs.getByName("stable")
        }
        getByName("release") {
            isMinifyEnabled = false
            if (ks.exists()) signingConfig = signingConfigs.getByName("stable")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
