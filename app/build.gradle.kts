plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.baselineprofile)
    alias(libs.plugins.aboutlibraries.android)
}

android {
    namespace = "de.optibooth"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "de.optibooth"
        minSdk = 26
        targetSdk = 37
        // Release builds get both from the tag (vX.Y.Z → X.Y.Z / X*10000+Y*100+Z), see .github/workflows/release.yml.
        versionCode = providers.gradleProperty("optibooth.versionCode").orNull?.toInt() ?: 2
        versionName = providers.gradleProperty("optibooth.versionName").orNull ?: "1.0.0"

        // Play requires a privacy-policy link in the app; release.yml passes it from the
        // PRIVACY_POLICY_URL repository variable. Empty → Settings shows the offline summary only.
        resValue("string", "privacy_policy_url", providers.gradleProperty("optibooth.privacyPolicyUrl").orElse("").get())

        ndk {
            // 64-bit only on purpose: arm64 tablets, x86_64 for emulators and ChromeOS. 32-bit
            // (armeabi-v7a, x86) is left out: those are low-RAM Android Go devices that cannot
            // hold 33 MP collages anyway. Play splits the bundle per ABI, so this is about
            // reach, not download size.
            abiFilters += listOf("arm64-v8a", "x86_64")
            // Device-targeted deploys (scripts/pad-deploy.sh): -Poptibooth.deviceAbi=arm64-v8a
            // packages one ABI only (~10 MB less to install).
            providers.gradleProperty("optibooth.deviceAbi").orNull?.let { abi ->
                abiFilters.clear()
                abiFilters += abi
            }
        }
    }

    // Release signing only when CI provides the keystore (GitHub secrets); otherwise unsigned.
    val releaseKeystore = providers.environmentVariable("SIGNING_KEYSTORE_PATH").orNull
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = providers.environmentVariable("SIGNING_STORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("SIGNING_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("SIGNING_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        resValues = true
        // Version shown under Settings → System → About.
        buildConfig = true
    }
    bundle {
        // The web remote answers in the language of the guest's phone; Google Play would install only that of the tablet.
        language { enableSplit = false }
    }
    lint {
        abortOnError = true
        checkDependencies = false
        // Skip lintAnalyzeDebugUnitTest/-AndroidTest (~13 s per run on the arm64 dev tablet); test code ships nowhere.
        ignoreTestSources = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric screenshot tests (Roborazzi) need merged resources.
        unitTests.isIncludeAndroidResources = true
    }
}

// Robolectric's native graphics (Roborazzi) ship for x86_64 Linux, macOS and Windows only; on
// arm64 Linux hosts (e.g. a proot dev tablet) the screenshot tests are left to CI.
val nativeGraphicsHost = !(System.getProperty("os.name").startsWith("Linux") &&
    System.getProperty("os.arch") in setOf("aarch64", "arm64"))

// Robolectric runs Android 16+ sandboxes only on Java 21; the build itself may stay on 17.
tasks.withType<Test>().configureEach {
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    if (!nativeGraphicsHost) exclude("**/screenshots/**")
}

roborazzi {
    // Baselines live next to the tests and are reviewed in PRs.
    outputDir.set(file("src/test/screenshots"))
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.aboutlibraries.core)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.graphics.core)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.ktor.server.partial.content)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.zxing.core)
    implementation(libs.androidsvg.aar)
    implementation(libs.mlkit.face.detection)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    // Real org.json for JVM tests (android.jar only has stubs); used by the AboutLibraries parser.
    testImplementation(libs.org.json)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

aboutLibraries {
    collect {
        // Deterministic, offline builds: licenses come from the POMs only.
        fetchRemoteLicense = false
        fetchRemoteFunding = false
    }
    export {
        excludeFields.addAll("description", "developers", "funding", "organization", "scm")
    }
    license {
        // License gate for everything that ships: a new dependency under any other license
        // (GPL/AGPL, unknown) fails the build. Review it, then extend the allow list on purpose.
        strictMode = com.mikepenz.aboutlibraries.plugin.StrictMode.FAIL
        allowedLicenses.addAll("Apache-2.0", "MIT", "BSD-2-Clause", "BSD-3-Clause")
        // Proprietary Google terms, accepted for ML Kit face detection (smart crop) only.
        allowedLicensesMap = mapOf(
            "ASDKL" to listOf("com.google.android.gms", "com.google.android.odml"),
            "ML Kit Terms of Service" to listOf("com.google.mlkit", "com.google.android.gms"),
        )
    }
    library {
        duplicationMode = com.mikepenz.aboutlibraries.plugin.DuplicateMode.MERGE
        duplicationRule = com.mikepenz.aboutlibraries.plugin.DuplicateRule.SIMPLE
    }
}

composeCompiler {
    // Models outside ui/ carry no Compose annotations (PackageDependencyTest); this marks them stable.
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}
