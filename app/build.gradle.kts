import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
}

// Release signing. The keystore and its passwords live outside the repo: they're read only from the
// user-level gradle.properties (~/.gradle/gradle.properties, or GRADLE_USER_HOME's), never from this project.
// Debug builds don't need them. A release build without all four fails with a message saying what's missing.
val signingKeys = listOf("PANERU_STORE_FILE", "PANERU_STORE_PASSWORD", "PANERU_KEY_ALIAS", "PANERU_KEY_PASSWORD")
val userGradleProperties = gradle.gradleUserHomeDir.resolve("gradle.properties")
val releaseSigning: Map<String, String> = Properties().run {
    if (userGradleProperties.isFile) userGradleProperties.inputStream().use { load(it) }
    signingKeys.mapNotNull { key -> getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }?.let { key to it } }.toMap()
}
val releaseSigningProblem: String? = run {
    val inProject = signingKeys.filter { rootProject.file("gradle.properties").takeIf { it.isFile }?.readText()?.contains(it) == true }
    val missing = signingKeys - releaseSigning.keys
    val storeFile = releaseSigning["PANERU_STORE_FILE"]?.let { file(it) }
    when {
        inProject.isNotEmpty() ->
            "Release signing settings (${inProject.joinToString()}) are in the project's gradle.properties, which is committed. " +
                "Move them to $userGradleProperties."
        missing.isNotEmpty() ->
            "Can't sign a release: ${missing.joinToString()} ${if (missing.size == 1) "is" else "are"} missing from " +
                "$userGradleProperties. See Releasing in CLAUDE.md."
        storeFile?.isFile != true -> "Can't sign a release: the keystore $storeFile (PANERU_STORE_FILE) doesn't exist."
        else -> null
    }
}

android {
    namespace = "com.klakcodes.paneru"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.klakcodes.paneru"
        minSdk = 26
        targetSdk = 37
        versionCode = 5
        versionName = "0.5.0-alpha"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigningProblem == null) {
            create("release") {
                storeFile = file(releaseSigning.getValue("PANERU_STORE_FILE"))
                storePassword = releaseSigning.getValue("PANERU_STORE_PASSWORD")
                keyAlias = releaseSigning.getValue("PANERU_KEY_ALIAS")
                keyPassword = releaseSigning.getValue("PANERU_KEY_PASSWORD")
            }
        }
    }

    // On-device tests normally run against the debug build. With -Ppaneru.testBuildType=release they run against a
    // release-signed build instead, so they can be installed over a phone's release install (keeping its data).
    testBuildType = (findProperty("paneru.testBuildType") as String?) ?: "debug"

    buildTypes {
        release {
            isMinifyEnabled = false
            // Releases are signed with Paneru's own release key (since 0.2.0-alpha), never the debug key:
            // Android only installs an update signed with the same key as the installed app, so every release
            // from now on must use this key. Debug builds keep the debug key, so a debug build and a release
            // can't be installed over each other.
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    sourceSets {
        // The sample comics double as test files for the on-device tests.
        getByName("androidTest").assets.directories.add("$rootDir/samples")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.junrar)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.androidx.work.runtime.ktx)
    ksp(libs.androidx.room.compiler)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.room.testing)
}

// Refuse to build a release that can't be signed with the release key (an unsigned or debug-signed APK).
releaseSigningProblem?.let { problem ->
    tasks.matching { it.name == "preReleaseBuild" }.configureEach {
        doFirst { throw GradleException(problem) }
    }
}

room {
    // Exported schemas are checked in, so later versions can be given tested migrations (like RecipeBox).
    schemaDirectory("$projectDir/schemas")
}

// Panel detection on the reader's own test pages: ./gradlew detectionReport (see CLAUDE.md, "Detection test set").
// The test set is pages from their comics and is never committed. Its folder comes from paneru.testset in the
// user-level ~/.gradle/gradle.properties (or -Ppaneru.testset=...), else a gitignored detection-testset/ here.
// -Ppaneru.saveBaseline keeps this run's results as the baseline later reports compare against.
tasks.register<Test>("detectionReport") {
    description = "Runs the panel detector over the detection test set and writes an HTML report next to it."
    group = "verification"
    val unitTests = tasks.getByName<Test>("testDebugUnitTest")
    testClassesDirs = unitTests.testClassesDirs
    classpath = unitTests.classpath
    useJUnit()
    filter.includeTestsMatching("com.klakcodes.paneru.detection.DetectionReport")
    val testSet = (findProperty("paneru.testset") as String?)
        ?: rootProject.file("detection-testset").takeIf { it.isDirectory }?.path
        ?: ""
    systemProperty("paneru.testset", testSet)
    systemProperty("paneru.saveBaseline", (findProperty("paneru.saveBaseline") != null).toString())
    maxHeapSize = "2g"
    testLogging.showStandardStreams = true
    outputs.upToDateWhen { false }
    doFirst {
        if (testSet.isBlank()) throw GradleException("No detection test set: set paneru.testset in ~/.gradle/gradle.properties (see CLAUDE.md).")
    }
}
