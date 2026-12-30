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
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  // Owner-authorized AdMob identifiers (verified 2026-12-30 from AdMob console screenshots).
  // Actual App ID is configured in AndroidManifest.xml.
  // Debug/test builds strictly request Google's official test ad units (never live ads).
  // Release builds use the owner-authorized production ad units unless overridden via property/env.
  val verifiedPublisherId = "pub-9786472984542330"
  val verifiedAppId = "ca-app-pub-9786472984542330~4942492290"
  val verifiedBannerUnitId = "ca-app-pub-9786472984542330/5708779058"
  val verifiedInterstitialUnitId = "ca-app-pub-9786472984542330/1881214687"

  val officialTestAppId = "ca-app-pub-3940256099942544~3347511713"
  val officialTestBannerUnitId = "ca-app-pub-3940256099942544/9214589741"
  val officialTestInterstitialUnitId = "ca-app-pub-3940256099942544/1033173712"

  fun resolveAdMobId(key: String, fallback: String): String {
    val fromProp = (project.findProperty(key) as? String)?.trim()
    if (!fromProp.isNullOrEmpty()) return fromProp
    val fromEnv = System.getenv(key)?.trim()
    if (!fromEnv.isNullOrEmpty()) return fromEnv
    return fallback
  }

  val admobPublisherId = resolveAdMobId("ADMOB_PUBLISHER_ID", verifiedPublisherId)
  val admobAppId = resolveAdMobId("ADMOB_APP_ID", verifiedAppId)
  val admobProdBannerUnitId = resolveAdMobId("ADMOB_BANNER_AD_UNIT_ID", verifiedBannerUnitId)
  val admobProdInterstitialUnitId = resolveAdMobId("ADMOB_INTERSTITIAL_AD_UNIT_ID", verifiedInterstitialUnitId)

  defaultConfig {
    applicationId = "com.aistudio.animalbattle.kxmpzq"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    manifestPlaceholders["admobAppId"] = admobAppId
    buildConfigField("String", "ADMOB_PUBLISHER_ID", "\"$admobPublisherId\"")
    buildConfigField("String", "ADMOB_APP_ID", "\"$admobAppId\"")
    buildConfigField("String", "ADMOB_PROD_BANNER_AD_UNIT_ID", "\"$admobProdBannerUnitId\"")
    buildConfigField("String", "ADMOB_PROD_INTERSTITIAL_AD_UNIT_ID", "\"$admobProdInterstitialUnitId\"")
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
      val releaseIsTest =
        admobAppId == officialTestAppId ||
          admobProdBannerUnitId == officialTestBannerUnitId ||
          admobProdInterstitialUnitId == officialTestInterstitialUnitId
      buildConfigField("String", "ADMOB_BANNER_AD_UNIT_ID", "\"$admobProdBannerUnitId\"")
      buildConfigField("String", "ADMOB_INTERSTITIAL_AD_UNIT_ID", "\"$admobProdInterstitialUnitId\"")
      buildConfigField("boolean", "ADMOB_IS_TEST_MODE", releaseIsTest.toString())

      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Development & automated tests strictly use Google's official test ad unit IDs.
      buildConfigField("String", "ADMOB_BANNER_AD_UNIT_ID", "\"$officialTestBannerUnitId\"")
      buildConfigField("String", "ADMOB_INTERSTITIAL_AD_UNIT_ID", "\"$officialTestInterstitialUnitId\"")
      buildConfigField("boolean", "ADMOB_IS_TEST_MODE", "true")

      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all { testTask ->
        // Isolate each test class in its own JVM so shared Robolectric/Compose/Firebase/AdMob
        // globals (e.g., after MainActivityStartupTest) cannot cause cross-class AppNotIdleException.
        testTask.forkEvery = 1
        val cachedRoboDir = file("/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7")
        if (cachedRoboDir.exists()) {
          testTask.systemProperty("robolectric.offline", "true")
          testTask.systemProperty("robolectric.dependency.dir", cachedRoboDir.absolutePath)
        }
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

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
  implementation(project(":combat-core"))
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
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
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  // implementation(libs.androidx.room.ktx)
  // implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  implementation(libs.firebase.firestore)
  implementation(libs.firebase.functions)
  implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.firebase.appcheck.playintegrity)
  debugImplementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.play.services.ads)
  implementation(libs.user.messaging.platform)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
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
  // "ksp"(libs.moshi.kotlin.codegen)
}
