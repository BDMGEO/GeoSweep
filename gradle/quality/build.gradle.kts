plugins {
    id("com.diffplug.spotless") version "8.12.0"
    id("io.gitlab.arturbosch.detekt") version "1.23.8"
}

repositories { mavenCentral() }

spotless {
    kotlin {
        target("app/src/**/*.kt", "core/src/**/*.kt", "benchmark/src/**/*.kt")
        trimTrailingWhitespace()
        leadingTabsToSpaces(4)
        endWithNewline()
    }
}

detekt {
    source.setFrom(files("app/src/main", "core/src/main"))
    baseline = file("baseline.xml")
    buildUponDefaultConfig = true
    parallel = true
}
