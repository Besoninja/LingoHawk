plugins {
    alias(libs.plugins.unilingo.android.library)
    alias(libs.plugins.unilingo.android.compose)
}

android {
    namespace = "app.unilingo.core.designsystem"
}

dependencies {
    api(projects.core.model)
    api(libs.compose.material.icons.extended)
    implementation(libs.androidx.core.ktx)
}
