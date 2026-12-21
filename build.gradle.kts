plugins {
    id("com.android.application") version "9.5.3" apply false
    id("com.android.library") version "9.5.3" apply false
    id("org.jetbrains.kotlin.jvm") version "2.5.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}

tasks.register("gate") {
    group = "verification"
    description = "Run tests and lint across all modules and assemble the debug APK"
    dependsOn(
        ":contract:test",
        ":app:testDebugUnitTest",
        ":systemui:testDebugUnitTest",
        ":app:lintDebug",
        ":app:lintRelease",
        ":app:assembleDebug",
        ":systemui:lintDebug",
        ":systemui:lintRelease",
    )
}

