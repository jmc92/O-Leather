import java.util.Properties
plugins { alias(libs.plugins.android.app); alias(libs.plugins.kotlin.android); alias(libs.plugins.kotlin.compose); alias(libs.plugins.ksp) }
android {
  androidResources {
    noCompress += "tsv"
  }
  namespace = "com.oleather.app"; compileSdk = 35; buildToolsVersion = "34.0.0"
  defaultConfig { applicationId = "com.oleather.app"; minSdk = 29; targetSdk = 35; versionCode = 2; versionName = "1.1" }
  compileOptions { isCoreLibraryDesugaringEnabled = true; sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
  kotlinOptions { jvmTarget = "17" }
  val kpFile = rootProject.file("keystore.properties")
  if (kpFile.exists()) signingConfigs { create("release") { val kp = Properties().apply { kpFile.inputStream().use { load(it) } }; storeFile = rootProject.file(kp.getProperty("storeFile")); storePassword = kp.getProperty("storePassword"); keyAlias = kp.getProperty("keyAlias"); keyPassword = kp.getProperty("keyPassword") } }
  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      if (kpFile.exists()) signingConfig = signingConfigs.getByName("release")
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  buildFeatures { compose = true }
  lint { disable += "NullSafeMutableLiveData"; checkReleaseBuilds = false }
  dependenciesInfo { includeInApk = false; includeInBundle = false }
  packaging { resources { excludes += "META-INF/DEPENDENCIES" } }
}
dependencies {
  implementation(platform(libs.compose.bom)); implementation(libs.compose.ui); implementation(libs.compose.m3); implementation(libs.compose.icons)
  implementation(libs.activity.compose); implementation(libs.nav.compose); implementation(libs.coil.compose); implementation(libs.docfile)
  implementation(libs.room.runtime); implementation(libs.room.ktx); ksp(libs.room.compiler)
  implementation(libs.pdfbox.android); implementation(libs.jsoup); implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation("androidx.media:media:1.7.0")
    implementation(libs.fragment.ktx)
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
}
