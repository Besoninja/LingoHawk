plugins {
    alias(libs.plugins.unilingo.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.unilingo.core.data"
}

// Settings on the phone (DataStore). Holds nothing the user typed.
dependencies {
    api(projects.core.domain)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.kotlinx.coroutines.test)
}
