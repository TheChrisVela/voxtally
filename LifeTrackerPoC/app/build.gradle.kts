plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "email.vela.voxtally"
    compileSdk = 36
    defaultConfig {
        applicationId = "email.vela.voxtally"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    flavorDimensions += "engine"
    productFlavors {
        create("llm") {
            dimension = "engine"
            manifestPlaceholders["appLabel"] = "Voxtally LLM"
        }
        create("deterministic") {
            dimension = "engine"
            applicationIdSuffix = ".fast"
            manifestPlaceholders["appLabel"] = "Voxtally Fast"
        }
        create("hybrid") {
            dimension = "engine"
            applicationIdSuffix = ".hybrid"
            manifestPlaceholders["appLabel"] = "Voxtally Hybrid"
        }
        create("adaptive") {
            dimension = "engine"
            applicationIdSuffix = ".adaptive"
            manifestPlaceholders["appLabel"] = "Voxtally Adaptive"
        }
    }
    
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
      compose = true
      aidl = false
      buildConfig = false
      shaders = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
      resources {
        excludes += "/META-INF/{AL2.0,LGPL2.1}"
      }
      jniLibs {
        useLegacyPackaging = false
      }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)
  
  // Added for LifeTracker PoC
  implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
  implementation("androidx.graphics:graphics-path:1.1.0")
  "llmImplementation"(libs.mlkit.genai.prompt)
  "llmImplementation"(libs.mlkit.genai.speech)
  "hybridImplementation"(libs.mlkit.genai.prompt)
  "adaptiveImplementation"(libs.mlkit.genai.prompt)
  "adaptiveImplementation"(libs.mlkit.genai.speech)
}
