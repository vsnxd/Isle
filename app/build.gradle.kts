import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.isle"
    compileSdk {
        // Compose 1.13 needs the 37.1+ API surface. The target stays on the stable major release.
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.isle"
        minSdk = 30
        targetSdk = 37
        versionCode = 11
        versionName = "1.8.0-experimental"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Lets `installRelease` work locally, because motion can only be judged on an optimised
            // build. Swap in your own signing config before distributing.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
    }
}

/**
 * Passes the merged manifest on only if it asks for nothing but [allowed].
 *
 * Isle promises that it cannot go online. A library could break that promise with a single line in
 * its own manifest, and nobody would notice. With this check the build fails instead.
 */
@CacheableTask
abstract class CheckPermissionsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:Input
    abstract val allowed: SetProperty<String>

    @get:OutputFile
    abstract val checkedManifest: RegularFileProperty

    @TaskAction
    fun check() {
        val manifest = mergedManifest.get().asFile
        val asked = Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(manifest.readText()).map { it.groupValues[1] }
        val unexpected = asked.toSet() - allowed.get()
        if (unexpected.isNotEmpty()) throw GradleException("Isle must not ask for ${unexpected.joinToString()}")
        manifest.copyTo(checkedManifest.get().asFile, overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        val check = tasks.register<CheckPermissionsTask>("check${variant.name.replaceFirstChar(Char::uppercase)}Permissions") {
            allowed.add("android.permission.VIBRATE")
            // Only takes effect when somebody grants it through ADB. See Popups.
            allowed.add("android.permission.WRITE_SECURE_SETTINGS")
            // Added by androidx.core for receivers that only Isle itself may call.
            allowed.add(variant.applicationId.map { "$it.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" })
        }
        variant.artifacts.use(check)
            .wiredWithFiles(CheckPermissionsTask::mergedManifest, CheckPermissionsTask::checkedManifest)
            .toTransform(SingleArtifact.MERGED_MANIFEST)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.savedstate)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.palette)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}
