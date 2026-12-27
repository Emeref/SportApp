// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

val appVersionName: String = (findProperty("APP_VERSION_NAME") as? String)
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?: "0.1.0"
val releasesDir = layout.projectDirectory.dir("releases")

fun copyInstaller(source: File, target: File) {
    require(source.exists()) { "Expected APK not found: ${source.absolutePath}" }
    target.parentFile.mkdirs()
    source.copyTo(target, overwrite = true)
    logger.lifecycle("Exported installer: ${target.name} (${target.length()} bytes)")
}

tasks.register("exportDebugInstallers") {
    group = "distribution"
    description = "Builds and exports Debug APKs for Mobile and Wear into /releases."
    dependsOn(":mobile:assembleDebug", ":wear:assembleDebug")
    doLast {
        copyInstaller(
            layout.projectDirectory.file("mobile/build/outputs/apk/debug/mobile-debug.apk").asFile,
            releasesDir.file("SportApp_Debug_${appVersionName}_Mobile.apk").asFile
        )
        copyInstaller(
            layout.projectDirectory.file("wear/build/outputs/apk/debug/wear-debug.apk").asFile,
            releasesDir.file("SportApp_Debug_${appVersionName}_Wear.apk").asFile
        )
    }
}

tasks.register("exportReleaseInstallers") {
    group = "distribution"
    description = "Builds and exports signed Release APKs for Mobile and Wear into /releases."
    dependsOn(":mobile:assembleRelease", ":wear:assembleRelease")
    doLast {
        val allowUnsigned = (findProperty("ALLOW_UNSIGNED_RELEASE") as? String)?.toBooleanStrictOrNull() ?: false
        fun resolveReleaseApk(module: String): File {
            val signed = layout.projectDirectory.file("$module/build/outputs/apk/release/$module-release.apk").asFile
            if (signed.exists()) return signed
            val unsigned = layout.projectDirectory.file("$module/build/outputs/apk/release/$module-release-unsigned.apk").asFile
            if (allowUnsigned && unsigned.exists()) {
                logger.warn("Exporting UNSIGNED release APK for :$module (ALLOW_UNSIGNED_RELEASE=true)")
                return unsigned
            }
            error(
                "Signed release APK missing for :$module (${signed.absolutePath}). " +
                    "Configure RELEASE_STORE_FILE/PASSWORD/KEY_ALIAS/KEY_PASSWORD in local.properties or pass -PALLOW_UNSIGNED_RELEASE=true."
            )
        }
        copyInstaller(
            resolveReleaseApk("mobile"),
            releasesDir.file("SportApp_Release_${appVersionName}_Mobile.apk").asFile
        )
        copyInstaller(
            resolveReleaseApk("wear"),
            releasesDir.file("SportApp_Release_${appVersionName}_Wear.apk").asFile
        )
    }
}

tasks.register("exportAllInstallers") {
    group = "distribution"
    description = "Builds and exports Debug and Release APKs for Mobile and Wear into /releases."
    dependsOn("exportDebugInstallers", "exportReleaseInstallers")
    doLast {
        logger.lifecycle("All installers for SportApp $appVersionName exported to ${releasesDir.asFile.absolutePath}")
    }
}
