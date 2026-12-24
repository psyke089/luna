plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

android {
  namespace = "app.luna"
  compileSdk { version = release(37) }

  defaultConfig {
    applicationId = "app.luna"
    minSdk = 24
    targetSdk = 37
    versionCode = 1
    versionName = "0.1.0"
  }

  val releaseStore = System.getenv("LUNA_STORE_FILE")
  signingConfigs {
    if (!releaseStore.isNullOrBlank()) {
      create("release") {
        storeFile = file(releaseStore)
        storePassword = System.getenv("LUNA_STORE_PASSWORD")
        keyAlias = System.getenv("LUNA_KEY_ALIAS")
        keyPassword = System.getenv("LUNA_KEY_PASSWORD")
      }
    }
  }

  buildTypes {
    release {
      signingConfig = signingConfigs.findByName("release")
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }
  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(21)
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.material3)
  debugImplementation(libs.androidx.compose.ui.tooling)
  testImplementation(libs.junit)
}
