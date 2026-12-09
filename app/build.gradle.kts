plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.kidstube.home"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kidstube.home"
        minSdk = 24
        targetSdk = 35
        versionCode = 7
        versionName = "1.6"

        val repo = providers.gradleProperty("kt.repo").get()
        val branch = providers.gradleProperty("kt.branch").getOrElse("main")
        val rulesRepo = providers.gradleProperty("kt.rulesRepo").get()
        buildConfigField("String", "UPDATE_BASE", "\"https://raw.githubusercontent.com/$repo/$branch/\"")
        buildConfigField("String", "RULES_BASE", "\"https://raw.githubusercontent.com/$rulesRepo/main/\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core-ktx:1.13.1")
}
