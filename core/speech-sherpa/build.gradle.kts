plugins {
    alias(libs.plugins.unilingo.android.library)
}

android {
    namespace = "app.unilingo.core.speech.sherpa"
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

// The only module that imports sherpa-onnx: offline voice input and its optional pack.
dependencies {
    api(projects.core.domain)
    implementation(libs.sherpa.onnx) { artifact { type = "aar" } }
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.kotlinx.coroutines.test)
}
