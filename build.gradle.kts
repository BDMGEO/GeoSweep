plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.jvm") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    jacoco
}

tasks.register<org.gradle.testing.jacoco.tasks.JacocoReport>("jacocoMergedReport") {
    group = "verification"
    description = "Generates a merged JaCoCo XML and HTML report across :core and :app unit tests."

    mustRunAfter(
        ":core:test",
        ":app:testPlayDebugUnitTest",
        ":app:testSideloadDebugUnitTest",
    )

    executionData.from(
        fileTree(layout.projectDirectory) {
            include(
                "core/build/jacoco/test.exec",
                "app/build/outputs/unit_test_code_coverage/playDebugUnitTest/testPlayDebugUnitTest.exec",
                "app/build/outputs/unit_test_code_coverage/sideloadDebugUnitTest/testSideloadDebugUnitTest.exec",
            )
        },
    )

    sourceDirectories.from(
        files(
            "core/src/main/java",
            "app/src/main/java",
        ),
    )

    val classExcludes = listOf(
        "**/R.class",
        "**/R$*.class",
        "**/BuildConfig.*",
        "**/Manifest*.*",
        "**/*Test*.*",
    )
    classDirectories.from(
        fileTree("core/build/classes/kotlin/main") { exclude(classExcludes) },
        fileTree("app/build/intermediates/built_in_kotlinc/playDebug/compilePlayDebugKotlin/classes") { exclude(classExcludes) },
        fileTree("app/build/intermediates/javac/playDebug/compilePlayDebugJavaWithJavac/classes") { exclude(classExcludes) },
    )

    reports {
        xml.required.set(true)
        xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/jacocoMergedReport/jacocoMergedReport.xml"))
        html.required.set(true)
        html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco/jacocoMergedReport/html"))
        csv.required.set(false)
    }
}
