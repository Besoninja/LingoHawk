import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project

internal fun Project.configureAndroidCommon(extension: CommonExtension) {
    extension.apply {
        compileSdk = libs.int("compileSdk")
        compileSdkMinor = libs.int("compileSdkMinor")
        defaultConfig.minSdk = libs.int("minSdk")
        compileOptions.sourceCompatibility = JavaVersion.VERSION_17
        compileOptions.targetCompatibility = JavaVersion.VERSION_17
        testOptions.unitTests.isIncludeAndroidResources = true
        testOptions.unitTests.isReturnDefaultValues = false
        lint.apply {
            abortOnError = true
            warningsAsErrors = true
            checkDependencies = false
            // Version-bump advisories are handled by Dependabot, not by failing builds.
            disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
        }
    }
}
