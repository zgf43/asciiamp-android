import java.util.Properties

plugins { id("com.android.application") }

// Where the key of the published app is. Without it everything but a signed release can still be built.
val signing = providers.environmentVariable("ASCIIAMP_SIGNING").orNull?.let { path -> Properties().apply { file(path).reader().use(::load) } }

android {
    namespace = "io.github.zgf43.asciiamp"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "io.github.zgf43.asciiamp"
        minSdk = 26
        targetSdk = 36
        versionCode = 19
        versionName = "1.3.0"
    }
    if (signing != null) {
        val key = signingConfigs.create("published") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("password")
            keyAlias = "asciiamp"
            keyPassword = storePassword
        }
        buildTypes.getByName("release").signingConfig = key
    }
    dependenciesInfo.includeInApk = false // it is encrypted, so nobody but Google could read it
    buildFeatures { buildConfig = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
