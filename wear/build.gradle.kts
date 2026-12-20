import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

/**
 * The key protocol is the phone app's own code, compiled a second time for the watch: these files
 * are copied out of :app at build time, so there is one source of truth and a fix to the protocol
 * reaches both apps. What they expect around them (LogBus, KeyWidget) the watch supplies itself,
 * in src/main/java/com/z150x/app.
 */
val sharedWithPhone = listOf("PkeBattery.kt", "PkeCommand.kt", "WatchKeyWire.kt")

abstract class CopySharedSources : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val sources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val dir = outputDir.get().asFile.resolve("com/z150x/app")
        dir.deleteRecursively()
        dir.mkdirs()
        sources.forEach { it.copyTo(dir.resolve(it.name), overwrite = true) }
    }
}

val copySharedSources = tasks.register<CopySharedSources>("copySharedSources") {
    sources.from(sharedWithPhone.map { rootProject.file("app/src/main/java/com/z150x/app/$it") })
}

android {
    namespace = "com.z150x.wear"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        // The phone app's own ID: Wear OS only passes data between a phone app and a watch app that
        // share one, and Google Play lists the watch app under the phone app's page.
        applicationId = "com.z150x.app"
        minSdk = 30 // Wear OS 3, what the Galaxy Watch 4 shipped with
        targetSdk = 36
        // Same -PappVersion as :app. Play wants every upload of one application ID to carry its own
        // versionCode, so the watch build is the phone's number plus 1 000 000 (1.9.3 -> 1010903).
        val appVersion = (project.findProperty("appVersion") as String?)?.trim().orEmpty().ifEmpty { "1" }
        val versionParts = appVersion.split(".").map { it.toIntOrNull() ?: 0 }
        require(versionParts.size <= 3 && versionParts.all { it in 0..99 } && versionParts[0] >= 1) {
            "appVersion must look like 1, 1.7 or 1.7.2 (each part 0-99): '$appVersion'"
        }
        versionCode = 1_000_000 + ((project.findProperty("versionCode") as String?)?.toIntOrNull()
            ?: (versionParts[0] * 10_000 + versionParts.getOrElse(1) { 0 } * 100 + versionParts.getOrElse(2) { 0 }))
        versionName = appVersion + ((project.findProperty("versionSuffix") as String?) ?: "-dev")
    }

    // The same Z150X release key as the phone app (keystore.properties at the repo root): the two
    // must be signed alike or the watch never receives the key.
    val releaseKey = Properties().apply {
        rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }

    signingConfigs {
        if (!releaseKey.isEmpty) {
            create("z150xRelease") {
                storeFile = rootProject.file(releaseKey.getProperty("storeFile"))
                storePassword = releaseKey.getProperty("storePassword")
                keyAlias = releaseKey.getProperty("keyAlias")
                keyPassword = releaseKey.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (!releaseKey.isEmpty) signingConfigs.getByName("z150xRelease") else null
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        buildConfig = true
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.kotlin?.addGeneratedSourceDirectory(copySharedSources, CopySharedSources::outputDir)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.play.services.wearable)
    testImplementation(libs.junit)
}
