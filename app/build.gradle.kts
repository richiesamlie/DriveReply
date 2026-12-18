import org.gradle.api.GradleException
import org.gradle.api.tasks.Input
import org.gradle.process.CommandLineArgumentProvider
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import java.io.File
import java.util.Properties

class RoomSchemaArgProvider(
    @get:Input
    val schemaPath: String
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> = listOf("room.schemaLocation=$schemaPath")
}

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.ksp)
  jacoco
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
}

val rawReleaseVersionCode: String? = providers.environmentVariable("RELEASE_VERSION_CODE").orNull
val rawReleaseVersionName: String? = providers.environmentVariable("RELEASE_VERSION_NAME").orNull

if (rawReleaseVersionName != null && rawReleaseVersionCode == null) {
    throw GradleException(
        "RELEASE_VERSION_NAME='$rawReleaseVersionName' was set without RELEASE_VERSION_CODE. " +
            "Set both env vars together."
    )
}

val releaseVersionCode: Int = if (rawReleaseVersionCode != null) {
    val parsed = rawReleaseVersionCode.trim().toIntOrNull()
    if (parsed == null || parsed < 1) {
        throw GradleException(
            "Invalid RELEASE_VERSION_CODE='$rawReleaseVersionCode'. Must be a positive integer (>= 1)."
        )
    }
    parsed
} else {
    55
}

// DriveReply 2.0 ships under a new applicationId: `com.drivereply.app`.
// (The pre-2.0 package `com.example.drivereply` was a Play-blocking
// reserved namespace.) The major version bump signals a *hard* break:
// the new APK uses a different signing-cert-equivalent package, so
// users on v1.x MUST uninstall the old build before installing v2.0
// (the OS will refuse "App not installed" otherwise, because the
// 1.x and 2.x builds have different applicationIds and therefore
// different package identities, even though they share a signature).
val releaseVersionName: String = if (rawReleaseVersionName != null) {
    val trimmed = rawReleaseVersionName.trim()
    val match = Regex("""^(\d+)\.(\d+)\.(\d+)(?:-[a-zA-Z0-9._-]+)?$""").matchEntire(trimmed)
        ?: throw GradleException(
            "Invalid RELEASE_VERSION_NAME='$rawReleaseVersionName'. " +
                "Expected <major>.<minor>.<versionCode>(-<suffix>)? with no leading 'v'."
        )
    val patchCode = match.groupValues[3].toIntOrNull()
    if (patchCode != releaseVersionCode) {
        throw GradleException(
            "Version alignment mismatch: RELEASE_VERSION_NAME='$trimmed' has patch '$patchCode', " +
                "but RELEASE_VERSION_CODE is '$releaseVersionCode'."
        )
    }
    trimmed
} else {
    "2.0.$releaseVersionCode"
}

android {
    namespace = "com.drivereply.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    defaultConfig {
        applicationId = "com.drivereply.app"
        minSdk = 29
        targetSdk = 37
        versionCode = releaseVersionCode
        versionName = releaseVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val envStoreFile = System.getenv("RELEASE_KEYSTORE_PATH")
            val envStorePassword = System.getenv("RELEASE_STORE_PASSWORD")
            val envKeyAlias = System.getenv("RELEASE_KEY_ALIAS")
            val envKeyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            val propStorePath = keystoreProperties.getProperty("storeFile")
            if (keystorePropertiesFile.exists() && !propStorePath.isNullOrBlank()) {
                storeFile = rootProject.file(propStorePath)
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            } else if (!envStoreFile.isNullOrBlank() &&
                file(envStoreFile).isFile &&
                !envStorePassword.isNullOrEmpty() &&
                !envKeyAlias.isNullOrBlank() &&
                !envKeyPassword.isNullOrEmpty()
            ) {
                storeFile = file(envStoreFile)
                storePassword = envStorePassword
                keyAlias = envKeyAlias
                keyPassword = envKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            enableUnitTestCoverage = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val envStoreFile = System.getenv("RELEASE_KEYSTORE_PATH")
            val propStorePath = keystoreProperties.getProperty("storeFile")
            val hasPropSigning = keystorePropertiesFile.exists() && !propStorePath.isNullOrBlank()
            val hasEnvSigning = !envStoreFile.isNullOrBlank() &&
                file(envStoreFile).isFile &&
                !System.getenv("RELEASE_STORE_PASSWORD").isNullOrEmpty() &&
                !System.getenv("RELEASE_KEY_ALIAS").isNullOrBlank() &&
                !System.getenv("RELEASE_KEY_PASSWORD").isNullOrEmpty()
            if (hasPropSigning || hasEnvSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
      compose = true
      aidl = false
      buildConfig = false
      shaders = false
    }

    packaging {
      resources {
        excludes += "/META-INF/{AL2.0,LGPL2.1}"
      }
    }

    testOptions {
        unitTests {
            // android.util.Log.d/w/i/e throw "Method not mocked" in JVM
            // unit tests by default. Returning default values lets the
            // DebugEventLoggerTest exercise the in-memory buffer without
            // pulling in Robolectric.
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
            all {
                it.jvmArgs(
                    "--add-opens=java.base/java.lang=ALL-UNNAMED",
                    "--add-opens=java.base/java.util=ALL-UNNAMED",
                    "--add-opens=java.base/java.io=ALL-UNNAMED",
                    "--add-opens=java.base/java.net=ALL-UNNAMED",
                    "--add-opens=java.base/java.security=ALL-UNNAMED",
                    "--add-opens=java.base/java.text=ALL-UNNAMED",
                    "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                    "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
                    "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED"
                )
                it.extensions.findByType(JacocoTaskExtension::class.java)?.apply {
                    isIncludeNoLocationClasses = true
                    excludes = listOf("jdk.internal.*")
                }
            }
        }
    }
}

ksp {
    arg(RoomSchemaArgProvider(File(projectDir, "schemas").absolutePath))
}

kotlin {
    jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.service)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Robolectric, Room testing
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.room.testing)
  testImplementation(libs.androidx.test.core)
  testImplementation(libs.androidx.test.ext.junit)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)
  implementation(libs.kotlinx.serialization.core)

  // Room
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  ksp(libs.androidx.room.compiler)

  // Play Services Location (Activity Recognition)
  implementation(libs.play.services.location)

  // DataStore Preferences
  implementation(libs.androidx.datastore.preferences)

  // ML Kit GenAI Rewriting (foreground template polishing on AICore devices)
  implementation(libs.mlkit.genai.rewriting)
}
