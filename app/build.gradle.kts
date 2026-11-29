import java.io.File
import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

// Each distribution channel signs with its own key (docs/DECISIONS.md D-004).
// play   → Google Play upload key   (CADUCEUS_PLAY_*,   .keystore/play-release-signing.properties)
// github → standalone APK key       (CADUCEUS_GITHUB_*, .keystore/github-release-signing.properties)
// Values come from environment variables (CI) or git-ignored properties files.
fun loadProperties(file: File): Properties = Properties().apply {
  if (file.exists()) file.inputStream().use(::load)
}

data class ChannelSigning(val storeFile: String?, val storePassword: String?, val keyAlias: String?, val keyPassword: String?) {
  val isComplete: Boolean get() = listOf(storeFile, storePassword, keyAlias, keyPassword).all { !it.isNullOrBlank() }
}

fun channelSigning(prefix: String, file: File): ChannelSigning {
  val props = loadProperties(file)
  fun value(suffix: String): String? =
    providers.environmentVariable("${prefix}_$suffix").orNull ?: props.getProperty("${prefix}_$suffix")
  return ChannelSigning(value("STORE_FILE"), value("STORE_PASSWORD"), value("KEY_ALIAS"), value("KEY_PASSWORD"))
}

val playSigning = channelSigning("CADUCEUS_PLAY", rootProject.file(".keystore/play-release-signing.properties"))
val githubSigning = channelSigning("CADUCEUS_GITHUB", rootProject.file(".keystore/github-release-signing.properties"))

val requireReleaseSigning = providers.gradleProperty("caduceus.requireReleaseSigning")
  .map(String::toBoolean).orElse(false).get()

if (requireReleaseSigning) {
  for ((channel, signing) in listOf("play" to playSigning, "github" to githubSigning)) {
    if (!signing.isComplete) {
      throw GradleException("Release signing is required, but the $channel signing values are incomplete (CADUCEUS_${channel.uppercase()}_*).")
    }
    if (!rootProject.file(signing.storeFile!!).exists()) {
      throw GradleException("Release signing is required, but the $channel keystore does not exist: ${signing.storeFile}")
    }
  }
}

android {
  namespace = "com.jeiel85.caduceus"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.jeiel85.caduceus"
    minSdk = 26
    targetSdk = 36
    versionCode = 11
    versionName = "0.4.2"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  dependenciesInfo {
    includeInApk = false
    includeInBundle = false
  }

  signingConfigs {
    for ((name, signing) in listOf("play" to playSigning, "github" to githubSigning)) {
      if (signing.isComplete) {
        create(name) {
          storeFile = rootProject.file(signing.storeFile!!)
          storePassword = signing.storePassword
          keyAlias = signing.keyAlias
          keyPassword = signing.keyPassword
        }
      }
    }
  }

  // One build per distribution channel (docs/DECISIONS.md D-004). Same applicationId,
  // different signing keys, so one cannot be installed over the other.
  flavorDimensions += "channel"
  productFlavors {
    create("play") {
      dimension = "channel"
      buildConfigField("String", "CHANNEL", "\"play\"")
      if (playSigning.isComplete) signingConfig = signingConfigs.getByName("play")
    }
    create("github") {
      dimension = "channel"
      buildConfigField("String", "CHANNEL", "\"github\"")
      // Where the in-app updater looks (src/github/.../update/GithubUpdates.kt, docs/DECISIONS.md D-012).
      buildConfigField("String", "UPDATE_REPO", "\"jeiel85/caduceus-android\"")
      // SHA-256 of the GitHub release certificate: an install signed with any other key is not
      // offered an in-place update (Android would refuse it). Same value as GITHUB_APK_SHA256 in
      // .github/workflows/android.yml. -Pcaduceus.updateSignerSha256=<hex> points it at another key
      // (e.g. the debug key, to try the updater on an emulator).
      val updateSigner = (findProperty("caduceus.updateSignerSha256") as String?)
        ?: "6531be7344170474da76db78fb20e53be0e85327f158362adbe23beb475304f7"
      require(Regex("[0-9a-f]{64}").matches(updateSigner)) { "caduceus.updateSignerSha256 must be 64 lower-case hex digits" }
      buildConfigField("String", "UPDATE_SIGNER_SHA256", "\"$updateSigner\"")
      if (githubSigning.isComplete) signingConfig = signingConfigs.getByName("github")
    }
  }

  buildTypes {
    debug {
      applicationIdSuffix = ".debug"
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
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  packaging {
    resources.excludes += listOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/DEPENDENCIES")
  }
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.core.splashscreen)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.okhttp)
  // Background work: the cron check (D-013) and each build's 12-hour update check (D-012, D-014).
  implementation(libs.androidx.work.runtime.ktx)
  // Play build only: asks the Google Play app whether a newer version is out (D-014).
  "playImplementation"(libs.play.app.update)
  // QR scan without a camera permission: Google Play services shows its own scanner UI.
  implementation(libs.play.services.code.scanner)
  // SSH tunnel to a dashboard that only listens on the server's loopback (docs/DESIGN.md §5.3).
  implementation(libs.jsch)
  // Ed25519 / modern KEX for JSch on Android, whose JCE lacks them.
  implementation(libs.bouncycastle)

  testImplementation(libs.junit)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.test.core)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.okhttp.mockwebserver)
  debugImplementation(libs.androidx.compose.ui.tooling)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Robolectric fetches its Android jar from Maven Central while the tests run, outside Gradle's
// retries and cache, and CI runs failed on that download (#16). Gradle resolves it instead and
// Robolectric runs offline from that copy. The version is the one Robolectric 4.16.1 uses for
// sdk=34 (app/src/test/resources/robolectric.properties): change both together, or the tests
// stop with "unable to find" for the new jar.
val robolectricAndroidAll: Configuration by configurations.creating { isTransitive = false }
dependencies { robolectricAndroidAll("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7") }
val robolectricJars = tasks.register<Copy>("robolectricJars") {
  from(robolectricAndroidAll)
  into(layout.buildDirectory.dir("robolectric-jars"))
}
tasks.withType<Test>().configureEach {
  dependsOn(robolectricJars)
  systemProperty("robolectric.offline", "true")
  systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric-jars").get().asFile.absolutePath)
}
