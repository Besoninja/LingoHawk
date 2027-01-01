// Patched versions of build-tool dependencies that have published advisories (found by OSV-Scanner
// on 2026-12-04). None of these ship in the APK: they run inside Gradle plugins, Android lint and
// ktlint on the build machine. Applied from settings.gradle.kts and build-logic/settings.gradle.kts
// to every project's buildscript (plugin) classpath and to every configuration. Remove an entry once
// the tool that pulls it in ships the fix itself.

// Key is "group:name", or a group for modules that must stay on one version together.
val patchedBuildTools = mapOf(
    // GHSA-9pwp-9qqc-pr26, GHSA-qp49-qgx5-5m26, GHSA-wg6q-6289-32hp
    "org.bouncycastle" to "1.85",
    // GHSA-3677-xxcr-wjqv
    "org.bitbucket.b_c:jose4j" to "0.9.6",
    // GHSA-2363-cqg2-863c
    "org.jdom:jdom2" to "2.0.6.1",
    // GHSA-j288-q9x7-2f5v
    "org.apache.commons:commons-lang3" to "3.18.0",
    // GHSA-7r82-7xv7-xcpj
    "org.apache.httpcomponents:httpclient" to "4.5.14",
    // GHSA-xxph-c9ww-hj94. The -jre/-android flavour of the request is kept.
    "com.google.guava:guava" to "33.7.2",
    // GHSA-25qh-j22f-pwp8, GHSA-pr98-23f8-jwxv, GHSA-6v67-2wr5-gvf4, GHSA-jhq6-gfmj-v8fx and others
    "ch.qos.logback" to "1.5.34"
)

fun numericParts(version: String): List<Int> = version.split('.', '-').map { it.toIntOrNull() ?: 0 }

fun isOlder(current: String, target: String): Boolean {
    val a = numericParts(current)
    val b = numericParts(target)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x < y
    }
    return false
}

fun patchedVersionFor(group: String, name: String, requested: String): String? {
    val target = patchedBuildTools["$group:$name"]
        ?: patchedBuildTools[group]?.takeIf { group != "org.bouncycastle" || name.endsWith("-jdk18on") }
        ?: return null
    val flavour = if (group == "com.google.guava" && name == "guava") {
        if (requested.endsWith("-android")) "-android" else "-jre"
    } else {
        ""
    }
    val candidate = target + flavour
    return candidate.takeIf { isOlder(requested.removeSuffix(flavour), target) }
}

fun ResolutionStrategy.usePatchedBuildTools() = eachDependency {
    val version = requested.version ?: return@eachDependency
    val patched = patchedVersionFor(requested.group, requested.name, version) ?: return@eachDependency
    useVersion(patched)
    because("Patched build-tool dependency")
}

gradle.allprojects {
    buildscript.configurations.configureEach { resolutionStrategy.usePatchedBuildTools() }
    configurations.configureEach { resolutionStrategy.usePatchedBuildTools() }
}
