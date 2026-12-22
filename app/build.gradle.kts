import org.gradle.api.GradleException
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "tech.tushardevx01.ari"
    compileSdk = 37

    defaultConfig {
        applicationId = "tech.tushardevx01.ari"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Non-secret backend URL only. Never embed provider API keys or access codes in the APK.
        val configuredBackendUrl = (project.findProperty("ari.backendUrl") as String?)
            ?.trim()
            ?.removeSuffix("/")
            .orEmpty()
        buildConfigField("String", "ARI_BACKEND_URL", "\"$configuredBackendUrl\"")
    }

    val keystoreProps = Properties().apply {
        val propsFile = rootProject.file("keystore.properties")
        if (propsFile.isFile) {
            propsFile.inputStream().use { load(it) }
        }
    }

    fun signingSetting(name: String): String? =
        System.getenv(name)?.trim()?.takeIf { it.isNotEmpty() }
            ?: keystoreProps.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }

    val releaseStoreFilePath = signingSetting("ARI_RELEASE_STORE_FILE")
    val releaseStorePassword = signingSetting("ARI_RELEASE_STORE_PASSWORD")
    val releaseKeyAlias = signingSetting("ARI_RELEASE_KEY_ALIAS")
    val releaseKeyPassword = signingSetting("ARI_RELEASE_KEY_PASSWORD")

    val releaseSigningValues = listOf(
        releaseStoreFilePath,
        releaseStorePassword,
        releaseKeyAlias,
        releaseKeyPassword,
    )
    val hasAnyReleaseSigning = releaseSigningValues.any { it != null }
    val validatedReleaseStoreFile = releaseStoreFilePath
        ?.let { file(it) }
        ?.takeIf { it.isFile && !it.name.equals("debug.keystore", ignoreCase = true) }
    val hasValidReleaseSigning =
        releaseSigningValues.all { it != null } &&
            validatedReleaseStoreFile != null &&
            !releaseKeyAlias.equals("androiddebugkey", ignoreCase = true)

    if (hasAnyReleaseSigning && !hasValidReleaseSigning) {
        throw GradleException(
            "Incomplete or invalid release signing configuration. Set ARI_RELEASE_STORE_FILE (existing non-debug keystore), ARI_RELEASE_STORE_PASSWORD, ARI_RELEASE_KEY_ALIAS, and ARI_RELEASE_KEY_PASSWORD.",
        )
    }

    signingConfigs {
        if (hasValidReleaseSigning) {
            create("release") {
                storeFile = validatedReleaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            if (hasValidReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    val appProjectPath = project.path
    gradle.taskGraph.whenReady {
        val protectedReleaseTasks = setOf(
            "assembleRelease",
            "packageRelease",
            "bundleRelease",
            "signReleaseBundle",
            "validateSigningRelease",
        )
        val requiresReleaseSigning = allTasks.any { task ->
            task.project.path == appProjectPath && task.name in protectedReleaseTasks
        }
        if (requiresReleaseSigning && !hasValidReleaseSigning) {
            throw GradleException(
                "Release build aborted: release signing credentials are missing. Provide ARI_RELEASE_STORE_FILE, ARI_RELEASE_STORE_PASSWORD, ARI_RELEASE_KEY_ALIAS, and ARI_RELEASE_KEY_PASSWORD via environment variables or Git-ignored keystore.properties.",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
