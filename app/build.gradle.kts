import java.util.Properties

plugins {
    // AGP 9 compiles Kotlin itself (built-in Kotlin); org.jetbrains.kotlin.android is intentionally NOT applied.
    id("com.android.application")
}

// Release signing is optional: point `signing.properties` in local.properties (not committed) at a file with
// storeFile / storePassword / keyAlias / keyPassword. Without it, only debug builds are signed.
val signingProps: Properties? = rootProject.file("local.properties").takeIf { it.exists() }
    ?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
    ?.getProperty("signing.properties")
    ?.let { file(it) }?.takeIf { it.exists() }
    ?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }

android {
    namespace = "dev.reelautonext"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.reelautonext"
        minSdk = 30
        targetSdk = 36
        versionCode = 3
        versionName = "1.2"
    }

    signingConfigs {
        if (signingProps != null) {
            create("release") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (signingProps != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
