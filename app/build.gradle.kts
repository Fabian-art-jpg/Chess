android {
    namespace = "com.example.coachoverlay"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
        targetSdk = 35
    }

    androidResources {
        noCompress += listOf("wasm")
    }
}

dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core-ktx:1.15.0")
}
