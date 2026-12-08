import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

val localProps = Properties().apply {
  val file = rootProject.file("local.properties")
  if (file.exists()) {
    file.inputStream().use { load(it) }
  }
}

fun secretProp(key: String, envKey: String = key): String =
  (localProps.getProperty(key) ?: System.getenv(envKey) ?: "").trim()

val playBillingPublicKey = secretProp("PLAY_BILLING_PUBLIC_KEY", "FOTOMETR_PLAY_BILLING_PUBLIC_KEY")
val privacyPolicyUrl = secretProp("PRIVACY_POLICY_URL", "FOTOMETR_PRIVACY_POLICY_URL")
  .ifBlank { "https://dominik-veare.github.io/fotometr-web/privacy-policy.html" }

val keystorePath = secretProp("FOTOMETR_KEYSTORE_FILE")
val keystorePassword = secretProp("FOTOMETR_KEYSTORE_PASSWORD")
val keystoreAlias = secretProp("FOTOMETR_KEY_ALIAS")
val keystoreKeyPassword = secretProp("FOTOMETR_KEY_PASSWORD")
val hasReleaseSigning = keystorePath.isNotBlank() &&
  keystorePassword.isNotBlank() &&
  keystoreAlias.isNotBlank() &&
  keystoreKeyPassword.isNotBlank() &&
  file(keystorePath).exists()

android {
  namespace = "cz.fotometr.app"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.domek.fotometr"
    minSdk = 26
    targetSdk = 36
    versionCode = 1
    versionName = "1.0.0"

    buildConfigField("String", "PLAY_BILLING_PUBLIC_KEY", "\"${playBillingPublicKey.replace("\"", "\\\"")}\"")
    buildConfigField("String", "PRIVACY_POLICY_URL", "\"${privacyPolicyUrl.replace("\"", "\\\"")}\"")
  }

  signingConfigs {
    if (hasReleaseSigning) {
      create("release") {
        storeFile = file(keystorePath)
        storePassword = keystorePassword
        keyAlias = keystoreAlias
        keyPassword = keystoreKeyPassword
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      if (hasReleaseSigning) {
        signingConfig = signingConfigs.getByName("release")
      }
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    shaders = false
  }

  // Only ship the languages the app is translated into (libraries bring dozens more).
  androidResources {
    localeFilters += listOf("en", "cs")
  }

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
    }
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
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

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  // ARCore, Play Billing & Serialization
  implementation(libs.arcore)
  implementation(libs.billing.ktx)
  implementation(libs.kotlinx.serialization.json)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  // Runs android.graphics / PdfDocument on the JVM so the PDF export can be unit-tested
  testImplementation(libs.robolectric)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}

val missingReleaseConfig: List<String> = buildList {
  if (!hasReleaseSigning) {
    add("Release signing keystore (FOTOMETR_KEYSTORE_FILE / PASSWORD / KEY_ALIAS / KEY_PASSWORD)")
  }
  if (playBillingPublicKey.isBlank()) {
    add("PLAY_BILLING_PUBLIC_KEY (Google Play RSA license key)")
  }
}

val verifyReleaseConfig by tasks.registering {
  group = "verification"
  description = "Fails release builds if signing keystore or PLAY_BILLING_PUBLIC_KEY is missing."
  // Copy into a local so the task action captures only a serializable List<String>
  // (referencing script-level properties here breaks the Gradle configuration cache).
  val missing = missingReleaseConfig
  inputs.property("missingReleaseConfig", missing)
  doLast {
    if (missing.isNotEmpty()) {
      throw GradleException(
        "Release build blocked - missing required Play Store configuration:\n - " +
          missing.joinToString("\n - ")
      )
    }
  }
}

tasks.configureEach {
  if (name == "bundleRelease" || name == "assembleRelease") {
    dependsOn(verifyReleaseConfig)
  }
}
