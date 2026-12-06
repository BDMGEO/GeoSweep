plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.aboutlibraries) apply false
}

// Enforce ADR-003 (no SQLCipher) and ADR-004 (no deprecated security-crypto) across all modules
subprojects {
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            val coords = "${requested.group}:${requested.name}"
            if (coords == "androidx.security:security-crypto") {
                throw GradleException("ADR-004 / S-02 Violation: androidx.security:security-crypto is banned. Use DataStore + Google Tink.")
            }
            if (requested.group == "net.zetetic" && requested.name.contains("sqlcipher", ignoreCase = true)) {
                throw GradleException("ADR-003 / S-18 Violation: SQLCipher is banned. Use standard Room.")
            }
        }
    }
}
