plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
}
android {
    namespace = "app.blob"
    compileSdk = 35
    defaultConfig { applicationId = "app.blob"; minSdk = 29; targetSdk = 35; versionCode = 16; versionName = "2.4.1" }
    signingConfigs { getByName("debug") { storeFile = file("blob.jks"); storePassword = "blobplayer"; keyAlias = "blob"; keyPassword = "blobplayer" } }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("dev.chrisbanes.haze:haze:1.3.1")
    implementation("com.google.guava:guava:33.3.1-android")
}
