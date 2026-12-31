plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.jvm") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    jacoco
}

// JaCoCo cannot combine different bytecode with the same class name.
// Merge source lines from the independently instrumented variants instead.
tasks.register<Exec>("jacocoMergedReport") {
    group = "verification"
    dependsOn(":core:jacocoTestReport", ":app:createPlayDebugUnitTestCoverageReport",
        ":app:createSideloadDebugUnitTestCoverageReport")
    val python = if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
    commandLine(python, "gradle/merge_coverage.py")
}
