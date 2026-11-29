plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "dev.mugla.poseidon.core"
  compileSdk = 36

  defaultConfig {
    minSdk = 26
    consumerProguardFiles("consumer-rules.pro")
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  api(libs.kotlinx.coroutines.android)
  api(libs.kotlinx.serialization.json)
  api(libs.okhttp)
  implementation(libs.androidx.core.ktx)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
}
