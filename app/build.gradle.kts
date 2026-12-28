plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "dev.arib.canonpocket"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.arib.canonpocket"; minSdk = 26; targetSdk = 35
        versionCode = 3; versionName = "0.1.2-hardware-alpha"
    }
    buildTypes { release { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    if (providers.gradleProperty("nativeCodec").orNull == "true") {
        ndkVersion = "26.3.11579264"
        externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    }
}
dependencies { testImplementation("junit:junit:4.13.2") }
