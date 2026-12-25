import java.net.URI
import java.security.MessageDigest

plugins {
 id("com.android.application")
 id("org.jetbrains.kotlin.android")
 id("org.jetbrains.kotlin.plugin.compose")
 id("org.jetbrains.kotlin.plugin.serialization")
}
android {
 val kp = System.getenv("ANDROID_KEYSTORE_PATH")
 val pw = System.getenv("ANDROID_KEYSTORE_PASSWORD")
 val alias = System.getenv("ANDROID_KEY_ALIAS")
 val keypw = System.getenv("ANDROID_KEY_PASSWORD")
 val signed = listOf(kp, pw, alias, keypw).all { !it.isNullOrBlank() }
 signingConfigs { if (signed) create("persistentRelease") { storeFile = file(kp!!); storePassword = pw; keyAlias = alias; keyPassword = keypw } }
 buildTypes { getByName("release") { isMinifyEnabled = false; if (signed) signingConfig = signingConfigs.getByName("persistentRelease") } }
 namespace = "fr.adrien.aparte"
 compileSdk = 35
 defaultConfig {
  applicationId = "fr.adrien.aparte"; minSdk = 29; targetSdk = 35; versionCode = 2; versionName = "1.1.0"
  testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
 }
 testOptions { unitTests.isReturnDefaultValues = true; animationsDisabled = true }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
 buildFeatures { compose = true }
}
// Polices officielles Google Fonts (licence OFL dans assets), version figée et empreinte vérifiée.
val fetchFonts = tasks.register("fetchFonts") {
 val base = "https://raw.githubusercontent.com/google/fonts/ba5b6e57f9ba58c967fbe54dafb5eaa12fcc77c9/ofl"
 val fonts = mapOf(
  "bricolage.ttf" to ("$base/bricolagegrotesque/BricolageGrotesque%5Bopsz,wdth,wght%5D.ttf" to "413e7357809ddd12fd80a96a8a396de0e401638d4acd3cb3e37532f0472ac682"),
  "onest.ttf" to ("$base/onest/Onest%5Bwght%5D.ttf" to "966c5c29b4755da84b6854d5c21dd4eaa2420225d0e9874de602de176d4a9f31"),
 )
 val out = layout.buildDirectory.dir("generated/fonts")
 inputs.property("fonts", fonts.toString()); outputs.dir(out)
 doLast {
  val dir = out.get().dir("font").asFile.apply { mkdirs() }
  fonts.forEach { (name, f) ->
   // Les machines de compilation partagent leur adresse : GitHub peut répondre 429, d'où les reprises espacées.
   var bytes = ByteArray(0)
   for (attempt in 1..14) {
    try { bytes = URI(f.first).toURL().openStream().use { it.readBytes() }; break } catch (e: java.io.IOException) {
     if (attempt == 14) throw e
     logger.lifecycle("$name : ${e.message}, nouvel essai")
     Thread.sleep(minOf(30_000L, attempt * 5_000L))
    }
   }
   val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
   check(sha == f.second) { "Empreinte inattendue pour $name : $sha" }
   dir.resolve(name).writeBytes(bytes)
  }
 }
}
listOf("test", "androidTest").forEach { android.sourceSets.getByName(it).kotlin.srcDir("src/sharedTest/java") }
android.sourceSets.getByName("main").res.srcDir(layout.buildDirectory.dir("generated/fonts"))
tasks.named("preBuild") { dependsOn(fetchFonts) }
dependencies {
 implementation(platform("androidx.compose:compose-bom:2024.12.01"))
 implementation("androidx.activity:activity-compose:1.9.3")
 implementation("androidx.core:core-ktx:1.15.0")
 implementation("androidx.compose.ui:ui")
 implementation("androidx.compose.animation:animation")
 implementation("androidx.compose.foundation:foundation")
 implementation("androidx.compose.material3:material3")
 implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
 implementation("androidx.work:work-runtime-ktx:2.9.1")
 implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
 implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

 testImplementation("junit:junit:4.13.2")

 androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
 androidTestImplementation("androidx.compose.ui:ui-test-junit4")
 androidTestImplementation("androidx.test.ext:junit:1.2.1")
 androidTestImplementation("androidx.test:core:1.6.1")
 androidTestImplementation("androidx.test:runner:1.6.2")
 androidTestImplementation("androidx.test:rules:1.6.1")
 androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
 debugImplementation("androidx.compose.ui:ui-test-manifest")
}
