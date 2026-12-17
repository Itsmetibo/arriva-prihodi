import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.isFile) {
        keystorePropsFile.reader(Charsets.UTF_8).use { load(it) }
    }
}

android {
    namespace = "app.odhod"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.odhod"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }

        buildConfigField(
            "String",
            "DATA_MANIFEST_URL",
            "\"https://github.com/Itsmetibo/odhod/releases/download/data-latest/manifest.json\"",
        )
        buildConfigField(
            "String",
            "GITHUB_RELEASES_URL",
            "\"https://api.github.com/repos/Itsmetibo/odhod/releases\"",
        )
        buildConfigField("int", "SUPPORTED_SCHEMA_VERSION", "1")
    }

    signingConfigs {
        if (keystorePropsFile.isFile) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (keystorePropsFile.isFile) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        noCompress += listOf("bin")
        localeFilters += listOf("en", "sl")
    }

    packaging {
        jniLibs {
            // Keep universal 3-ABI APK comfortably under the 30 MB sideload budget.
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    lint {
        abortOnError = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

// Copy timetable seed into app/src/main/assets before bundling assets.
// Prefers the verified published data-latest seed (data-cache/published-seed/) over local
// pipeline/build/out/ so release builds bundle the exact published data-latest binary.
// Fails loudly with an actionable message if neither source nor bundled seed exists.
val copyBundledSeed = tasks.register("copyBundledSeed") {
    val publishedOut = rootProject.file("data-cache/published-seed")
    val pipelineOut = rootProject.file("pipeline/build/out")
    val assetsDir = layout.projectDirectory.dir("src/main/assets").asFile
    val dstSeed = File(assetsDir, "odhod_seed.bin")
    val dstManifest = File(assetsDir, "odhod_seed_manifest.json")

    doLast {
        assetsDir.mkdirs()
        File(assetsDir, "odhod.db.gz").delete()

        val pubDbGz = File(publishedOut, "odhod.db.gz")
        val pubManifest = File(publishedOut, "manifest.json")
        val pipeDbGz = File(pipelineOut, "odhod.db.gz")
        val pipeManifest = File(pipelineOut, "manifest.json")

        val (srcDbGz, srcManifest, sourceLabel) = when {
            pubDbGz.isFile && pubManifest.isFile -> Triple(pubDbGz, pubManifest, "published data-latest")
            pipeDbGz.isFile && pipeManifest.isFile -> Triple(pipeDbGz, pipeManifest, "local pipeline output")
            else -> Triple(null, null, "")
        }

        if (srcDbGz != null && srcManifest != null) {
            // Verify SHA-256 against manifest.json before bundling
            val manifestText = srcManifest.readText()
            val expectedSha = Regex("\"sha256\"\\s*:\\s*\"([0-9a-fA-F]{64})\"")
                .find(manifestText)?.groupValues?.get(1)?.lowercase()
            if (expectedSha != null) {
                val digest = MessageDigest.getInstance("SHA-256")
                srcDbGz.inputStream().use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        digest.update(buf, 0, n)
                    }
                }
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (actualSha != expectedSha) {
                    throw GradleException(
                        "Bundled seed SHA-256 mismatch for ${srcDbGz.path}: expected $expectedSha, got $actualSha"
                    )
                }
            }
            srcDbGz.copyTo(dstSeed, overwrite = true)
            srcManifest.copyTo(dstManifest, overwrite = true)
            logger.lifecycle(
                "Bundled timetable seed updated from $sourceLabel (${srcDbGz.path}) -> ${dstSeed.name} (${dstSeed.length()} bytes)"
            )
        } else if (!dstSeed.isFile || !dstManifest.isFile) {
            throw GradleException(
                "Bundled timetable seed is missing (${dstSeed.path}). " +
                    "Run `.\\scripts\\fetch-published-seed.ps1` (recommended for release) or " +
                    "`.\\gradlew.bat :pipeline:run --args=\"--output-dir pipeline/build/out --cache-dir data-cache\"` first."
            )
        }
    }
}

tasks.named("preBuild") {
    dependsOn(copyBundledSeed)
}

// Copies the signed release APK to Odhod-v<versionName>.apk once keystore.properties exists.
tasks.register("packageReleaseApk") {
    dependsOn("assembleRelease")
    doLast {
        val releaseDir = layout.buildDirectory.dir("outputs/apk/release").get().asFile
        val signedApk = File(releaseDir, "app-release.apk")
        val targetApk = File(releaseDir, "Odhod-v${android.defaultConfig.versionName}.apk")
        if (!signedApk.isFile) {
            throw GradleException(
                "Signed release APK not found at ${signedApk.path}. " +
                    "Run .\\scripts\\create-release-keystore.ps1 first to create keystore.properties."
            )
        }
        signedApk.copyTo(targetApk, overwrite = true)
        logger.lifecycle("Packaged signed release APK -> ${targetApk.path} (${targetApk.length()} bytes)")
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:routing"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.haze)
    implementation(libs.haze.materials)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.maplibre.android)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.room.testing)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.espresso.core)
}
