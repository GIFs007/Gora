import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = "com.gora.vpn"
    minSdk = 24
    targetSdk = 36
    // Fresh start: version reset to 1.0.0 with the Muse-style UI redesign.
    // Keep versionName in step with the release tag: About and
    // Diagnostics show BuildConfig.VERSION_NAME, so a stale value here
    // makes every build report the same version and a wrong build
    // cannot be told apart from the right one.
    versionCode = 1
    versionName = "1.0.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    // Monetization & update config (spec §13.2.1) — override via Gradle properties in release
    val checkoutUrl = (project.findProperty("GORA_CHECKOUT_URL") as? String) ?: ""
    val priceLabel = (project.findProperty("GORA_PRICE_LABEL") as? String) ?: "$4.99"
    val storeName = (project.findProperty("GORA_STORE_NAME") as? String) ?: "Gora Store"
    val licensePublicKey = (project.findProperty("GORA_LICENSE_PUBLIC_KEY") as? String) ?: ""
    val licenseCheckUrl = (project.findProperty("GORA_LICENSE_CHECK_URL") as? String) ?: ""
    val githubRepo = (project.findProperty("GORA_GITHUB_REPO") as? String) ?: "gora-vpn/gora-android"
    val adsEnabled = ((project.findProperty("GORA_ADS_ENABLED") as? String) ?: "true").toBoolean()

    buildConfigField("boolean", "ADS_ENABLED", "$adsEnabled")
    buildConfigField("String", "CHECKOUT_URL", "\"$checkoutUrl\"")
    buildConfigField("String", "PRICE_LABEL", "\"$priceLabel\"")
    buildConfigField("String", "STORE_NAME", "\"$storeName\"")
    buildConfigField("String", "LICENSE_PUBLIC_KEY", "\"$licensePublicKey\"")
    buildConfigField("String", "LICENSE_CHECK_URL", "\"$licenseCheckUrl\"")
    buildConfigField("String", "GITHUB_REPO", "\"$githubRepo\"")
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Use the upload keystore only when it actually exists with both passwords
      // (e.g. a local release machine). Otherwise fall back to the debug keystore
      // so a release build still succeeds in environments without an upload key
      // (e.g. AI Studio). The release signingConfigs block above is kept as-is.
      val keystoreFile = file(System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks")
      val hasUploadKeystore = keystoreFile.exists() &&
          !System.getenv("STORE_PASSWORD").isNullOrBlank() &&
          !System.getenv("KEY_PASSWORD").isNullOrBlank()
      signingConfig = if (hasUploadKeystore) signingConfigs.getByName("release")
          else signingConfigs.getByName("debugConfig")
      val releaseBannerId = (project.findProperty("GORA_ADMOB_BANNER_ID") as? String) ?: ""
      buildConfigField("String", "ADMOB_BANNER_UNIT_ID", "\"$releaseBannerId\"")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
      // Google's published test anchored adaptive banner unit ID (debug builds only)
      buildConfigField("String", "ADMOB_BANNER_UNIT_ID", "\"ca-app-pub-3940256099942544/9214589741\"")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    isCoreLibraryDesugaringEnabled = true
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  // MASQUE engine (step 4): cargo-ndk writes libgora_masque.so per ABI
  // into app/src/main/jniLibs/ — declare it explicitly so the .so files
  // are packaged into the APK whenever they exist. When they do not
  // exist (no Rust toolchain), the APK still builds and MASQUE reports
  // "not ready" at runtime (WireGuard fallback).
  sourceSets {
    getByName("main") {
      jniLibs.srcDirs("src/main/jniLibs")
    }
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  packaging {
    jniLibs {
      // Compress libbox.so inside the APK so streaming/device installs stay well under size limits
      // while keeping all ABIs intact (Android extracts the native libs on install).
      useLegacyPackaging = true
      // Only pure-Java com.wireguard.crypto.KeyPair is used; the VPN tunnel runs via libbox.so.
      // Drop legacy 32-bit x86 so the APK stays well under 100 MB for device/emulator installs.
      excludes += listOf("**/libwg.so", "**/libwg-go.so", "**/libwg-quick.so", "lib/x86/**")
    }
  }
}

// MASQUE engine (step 4): build libgora_masque.so with cargo-ndk before
// the native libraries are merged into the APK. The script
// (scripts/build-masque-android.sh) is graceful by design: if Rust,
// cargo-ndk, or the NDK is missing it only warns and exits 0, so local
// and AI Studio builds without a Rust toolchain keep working
// (WireGuard-only APK). CI sets GORA_MASQUE_STRICT=1 so a missing
// toolchain fails the release build instead of silently shipping
// without MASQUE. The task is an Exec so a script failure fails the
// Gradle build with the script's own error message.
val buildMasqueEngine = tasks.register("buildMasqueEngine", Exec::class) {
    description = "Build the Rust MASQUE engine (libgora_masque.so) per ABI with cargo-ndk; warns and skips if the Rust toolchain is absent."
    group = "build"
    // NOTE: this build script lives in the app module, but the Rust crate
    // and the build script live at the REPO ROOT (rust/masque-engine/,
    // scripts/). Gradle resolves a task's relative input/output paths
    // against this module's projectDir (app/), NOT against workingDir —
    // so relative paths here would wrongly point at
    // app/rust/masque-engine/... and fail input validation (v1.0.12 run:
    // "property '$1' specifies directory '.../app/rust/masque-engine/src'
    // which doesn't exist"). Resolve every path from the root project.
    workingDir = rootDir
    commandLine("bash", rootProject.file("scripts/build-masque-android.sh").absolutePath)
    // Re-run when the Rust sources or the script change.
    inputs.dir(rootProject.file("rust/masque-engine/src"))
    inputs.file(rootProject.file("rust/masque-engine/Cargo.toml"))
    inputs.file(rootProject.file("scripts/build-masque-android.sh"))
    outputs.dir(rootProject.file("app/src/main/jniLibs"))
    // The CI workflow already builds the .so files in its own MASQUE step
    // before Gradle runs. Gradle's up-to-date check (inputs above vs the
    // outputs above) then skips this task as UP-TO-DATE instead of
    // rebuilding — no double build. A local build without the workflow
    // step builds the .so here instead.
}
// Hook into every variant's native-libs merge so the .so is built before
// packaging, for both debug and release. BOTH merge*NativeLibs AND
// merge*JniLibFolders must depend on it: AGP's MergeSourceSetFolders
// (mergeReleaseJniLibFolders) reads app/src/main/jniLibs — which is
// buildMasqueEngine's output — and Gradle 9.3 fails the build with an
// implicit-dependency error if only merge*NativeLibs declares the
// dependency (v1.0.13 run). An explicit dependsOn on both task families
// satisfies the validation.
tasks.matching {
    it.name.startsWith("merge") &&
        (it.name.endsWith("NativeLibs") || it.name.endsWith("JniLibFolders"))
}.configureEach { dependsOn(buildMasqueEngine) }

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  // implementation(libs.androidx.room.ktx)
  // implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  implementation(libs.wireguard.tunnel)
  implementation(libs.libbox.android)
  implementation(libs.play.services.ads)
  implementation(libs.ump)
  implementation(libs.androidx.browser)
  implementation(libs.bouncycastle)
  implementation(libs.bouncycastle.pkix)
  // Play Billing disabled per MY-APP-SPEC.md v1.1 (uses external checkout + offline Ed25519 license codes)
  // implementation(libs.billing.ktx)
  coreLibraryDesugaring(libs.desugar.jdk.libs)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  // "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}
