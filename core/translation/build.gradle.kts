plugins {
    alias(libs.plugins.unilingo.jvm.library)
}

// On-device translation core: engine ports, text segmentation and the language packs. Pure Kotlin; the ML Kit
// engine lives in :core:translation-mlkit so that it can be replaced. Never logs what is translated.
dependencies {
    api(projects.core.domain)
}
