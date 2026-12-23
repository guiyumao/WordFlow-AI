import java.util.Properties
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.myapp.myapplication"
    compileSdk {
        version = release(37)
    }

    val localSettings = Properties()
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { localSettings.load(it) }
    val emulatorPort = localSettings.getProperty("wordflow.port", "8002").toInt()
    require(emulatorPort in 1..65535)

    defaultConfig {
        buildConfigField("int", "EMULATOR_PORT", emulatorPort.toString())
        applicationId = "com.myapp.myapplication"
        // Opt-in QA installs beside the normal app, with a separate sandbox and database.
        if (providers.gradleProperty("wordflowLexQA").orNull == "true") {
            applicationIdSuffix = ".lexqa"
        }
        if (providers.gradleProperty("wordflowP9QA").orNull == "true") {
            applicationIdSuffix = ".p9qa"
        }
        // P10 isolated QA install: shares the emulator with the normal app without sharing its
        // data directory, database or account session. Built into WordFlow-AI-P10-isolated.apk.
        if (providers.gradleProperty("wordflowP10QA").orNull == "true") {
            applicationIdSuffix = ".p10qa"
        }
        minSdk = 26
        targetSdk = 37
        versionCode = 23
        versionName = "1.7.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        javaCompileOptions {
            annotationProcessorOptions {
                arguments["room.schemaLocation"] = "$projectDir/schemas"
            }
        }
    }

    // Release signing is supplied only through the process environment. Secrets, keystore paths
    // and passwords must never be written into repository files or logged by this build script.
    val wfReleaseStoreFile = System.getenv("WF_RELEASE_STORE_FILE")?.trim().orEmpty()
    val wfReleaseStorePassword = System.getenv("WF_RELEASE_STORE_PASSWORD").orEmpty()
    val wfReleaseKeyAlias = System.getenv("WF_RELEASE_KEY_ALIAS")?.trim().orEmpty()
    val wfReleaseKeyPassword = System.getenv("WF_RELEASE_KEY_PASSWORD").orEmpty()
    val wfReleaseEnvNames = listOf(
        "WF_RELEASE_STORE_FILE" to wfReleaseStoreFile,
        "WF_RELEASE_STORE_PASSWORD" to wfReleaseStorePassword,
        "WF_RELEASE_KEY_ALIAS" to wfReleaseKeyAlias,
        "WF_RELEASE_KEY_PASSWORD" to wfReleaseKeyPassword,
    )
    val wfMissingReleaseEnv = wfReleaseEnvNames.filter { it.second.isEmpty() }.map { it.first }
    // Unset everywhere => unsigned release (debug and existing tests are unaffected).
    // A partially configured environment is a misconfiguration and fails fast with variable names only.
    if (wfMissingReleaseEnv.size in 1..3) {
        throw GradleException(
            "Release signing is partially configured; missing environment variable(s): " +
                wfMissingReleaseEnv.joinToString(", ") +
                ". Set all four WF_RELEASE_* variables, or none of them for an unsigned release build.",
        )
    }
    val wfReleaseSigning = wfMissingReleaseEnv.isEmpty()

    signingConfigs {
        if (wfReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(wfReleaseStoreFile)
                storePassword = wfReleaseStorePassword
                keyAlias = wfReleaseKeyAlias
                keyPassword = wfReleaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (wfReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            // AGP 9 built-in shrinking/obfuscation (packageScope kotlin.**/androidx.**) produced a
            // launch-crash release APK: IllegalAccessError "Class kotlin.text.g extended by class p20
            // is inaccessible" (Room/WorkManagerInitializer). Disabled until keep rules are verified
            // on-device; release currently ships unshrunk (larger) but launchable.
            optimization {
                enable = false
            }
        }
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
    }

    sourceSets {
        getByName("androidTest") {
            assets.srcDir("$projectDir/schemas")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Room writes the latest schema during javac, before it becomes a test APK asset.
tasks.matching { it.name == "mergeDebugAndroidTestAssets" }.configureEach {
    dependsOn("compileDebugJavaWithJavac")
}

dependencies {
    implementation(libs.activity)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)

    implementation(libs.navigation.fragment)
    implementation(libs.navigation.ui)

    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.livedata)

    implementation(libs.room.runtime)
    annotationProcessor(libs.room.compiler)

    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.gson)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.work.runtime)

    testImplementation(libs.junit)
    testImplementation(libs.room.testing)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.work.testing)
    androidTestImplementation(libs.test.rules)
}
