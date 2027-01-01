plugins {
    alias(libs.plugins.unilingo.android.library)
}

android {
    namespace = "app.unilingo.core.translation.mlkit"
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

// The only module that imports ML Kit. Implements the engine ports of :core:translation
// with on-device models; there is no cloud translation API here or anywhere else.
dependencies {
    api(projects.core.translation)
    implementation(libs.mlkit.translate)
    implementation(libs.mlkit.language.id)
    implementation(libs.kotlinx.coroutines.android)
    // Calls liblog to keep ML Kit's native logging of message text out of logcat (NativeLogFloor).
    // JNA as an Android library.
    implementation(libs.jna) { artifact { type = "aar" } }
    constraints {
        // ML Kit Translate declares OkHttp 3.0.0 (2015). Every 3.x release is affected by
        // GHSA-3cqm-mf7h-prrj (CVE-2021-0341, certificate hostname check), fixed in 4.9.2, and 3.x
        // pulls an Okio with GHSA-w33c-445m-f8w7. OkHttp 5 still has the 21 OkHttp
        // methods ML Kit calls (checked with javap against translate-17.0.3).
        implementation(libs.okhttp3) { because("ML Kit Translate asks for OkHttp 3.0.0; 3.x has unfixed advisories") }
    }

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
