plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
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
        versionCode = 1
        versionName = "0.1.0-alpha"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Alpha releases are signed with the debug key, like BearInMind's GitHub pre-releases. Android only
            // installs an update signed with the same key, so this lets a release install over a debug build
            // (and the other way round) without uninstalling, which would wipe the library and reading data.
            // A real release key comes later; switching to it will need one uninstall.
            signingConfig = signingConfigs.getByName("debug")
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
    ksp(libs.androidx.room.compiler)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.room.testing)
}

room {
    // Exported schemas are checked in, so later versions can be given tested migrations (like RecipeBox).
    schemaDirectory("$projectDir/schemas")
}
