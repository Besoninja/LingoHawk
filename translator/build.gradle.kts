plugins {
    alias(libs.plugins.unilingo.android.application)
    alias(libs.plugins.unilingo.android.compose)
    alias(libs.plugins.unilingo.hilt)
    alias(libs.plugins.kotlin.serialization)
}

// The app. It has no account and no server.
android {
    namespace = "app.unilingo.translator"

    defaultConfig {
        // The code keeps the project's name; people see this one. It can never change after the first release.
        applicationId = "app.lingohawk.translator"
        versionCode = 5
        versionName = "1.0.0"
        // ML Kit logs the text it translates, and Android only lets us stop that from version 11 on
        // (NativeLogFloor). Translation refuses to run below it, so older phones are not offered the app.
        minSdk = 30
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        // Android 13 and later: lets users pick the app's language in the phone's settings.
        generateLocaleConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Voice input needs a 64-bit ARM phone, and only sherpa-onnx's JNI library.
        jniLibs.excludes += listOf("armeabi-v7a", "x86", "x86_64").flatMap { listOf("lib/$it/libsherpa-onnx*.so", "lib/$it/libonnxruntime.so") }
        // JNA also brings libraries for processors Android no longer supports.
        jniLibs.excludes += listOf("lib/armeabi/*.so", "lib/mips/*.so", "lib/mips64/*.so")
        jniLibs.excludes += listOf("lib/*/libsherpa-onnx-c-api.so", "lib/*/libsherpa-onnx-cxx-api.so")
    }
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.domain)
    implementation(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(projects.core.translation)
    implementation(projects.core.translationMlkit)
    implementation(projects.core.speechSherpa)
    implementation(projects.feature.translate)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)

    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
