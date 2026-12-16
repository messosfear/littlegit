import java.security.KeyStore
import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

val debugKeystoreFile = rootProject.file("keystore/littlegit-debug.jks")
val debugKeystoreAlias = "littlegit-debug"
val debugKeystorePassword = "littlegit"

// Kept as base64 as well so a checkout that lost the binary (CRLF conversion,
// partial clone, archive tool that skips binaries) can restore the same key.
if (!debugKeystoreFile.isFile) {
    val encoded = rootProject.file("keystore/littlegit-debug.jks.base64")
    if (encoded.isFile) {
        debugKeystoreFile.parentFile.mkdirs()
        debugKeystoreFile.writeBytes(Base64.getMimeDecoder().decode(encoded.readText()))
        logger.lifecycle("Restored the shared debug keystore from ${encoded.name}")
    }
}

// A missing or unreadable keystore must not stop the build, but it must be
// loud: falling back to the per-machine Android debug key silently brings back
// the "app not installed" update failures this key exists to prevent.
val debugKeystoreProblem: String? = when {
    !debugKeystoreFile.isFile ->
        "Debug keystore not found at ${debugKeystoreFile.absolutePath}"
    else -> runCatching {
        KeyStore.getInstance("PKCS12").apply {
            debugKeystoreFile.inputStream().use { load(it, debugKeystorePassword.toCharArray()) }
        }.getKey(debugKeystoreAlias, debugKeystorePassword.toCharArray())
    }.exceptionOrNull()?.let { error ->
        "Debug keystore ${debugKeystoreFile.absolutePath} cannot be opened (${error.message})"
    }
}

if (debugKeystoreProblem != null) {
    logger.warn(
        """
        |
        |WARNING: $debugKeystoreProblem
        |         Debug builds will be signed with the machine's default debug key,
        |         so they will not install over APKs from CI or another computer.
        |         Restore the shared key with:
        |           git checkout -- keystore/littlegit-debug.jks
        |         and check that .gitattributes keeps the file binary.
        |
        """.trimMargin()
    )
}

android {
    namespace = "io.github.messosfear.littlegit"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.messosfear.littlegit"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    signingConfigs {
        // A checked-in key keeps debug builds from CI and every developer
        // installable over each other; the default debug key is per machine.
        if (debugKeystoreProblem == null) {
            getByName("debug") {
                storeFile = debugKeystoreFile
                storePassword = debugKeystorePassword
                keyAlias = debugKeystoreAlias
                keyPassword = debugKeystorePassword
            }
        }
        if (keystoreProperties.getProperty("storeFile") != null) {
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
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystoreProperties.getProperty("storeFile") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/LICENSE.md",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/NOTICE.md",
                "META-INF/INDEX.LIST",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.documentfile)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.jgit)
    implementation(libs.jgit.ssh.jsch)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.sora.editor)
    implementation(libs.sora.language.monarch)
    implementation(libs.monarch.language.pack)

    debugImplementation(libs.androidx.compose.ui.tooling)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.json)
}
