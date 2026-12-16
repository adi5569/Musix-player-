plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Cheia fixă face ca actualizările să se instaleze peste versiunea veche.
// Fișierul vine din secretele GitHub; în lipsa lui se folosește cheia temporară de debug.
val keystore = System.getenv("KEYSTORE_FILE")?.let { file(it) }?.takeIf { it.isFile }

android {
    namespace = "ro.adi.nota"
    compileSdk = 36

    defaultConfig {
        applicationId = "ro.adi.nota"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "2.6.1"
        // Telefoane moderne. Pentru emulator x86_64 sau telefoane vechi, adaugă ABI-ul aici.
        ndk { abiFilters += "arm64-v8a" }
    }

    if (keystore != null) {
        val fixed = signingConfigs.create("fixed") {
            storeFile = keystore
            storeType = "pkcs12"
            storePassword = System.getenv("KEYSTORE_PASSWORD").orEmpty().trim()
            keyAlias = "musix"
            keyPassword = storePassword
        }
        buildTypes.getByName("debug").signingConfig = fixed
    }

    buildFeatures { compose = true }
    packaging {
        resources.excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/DEPENDENCIES")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.media3:media3-common:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-cast:1.5.1")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("org.videolan.android:libvlc-all:3.7.6")
    // Servere: FTP, SMB și WebDAV.
    implementation("commons-net:commons-net:3.11.1")
    implementation("com.hierynomus:smbj:0.14.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
