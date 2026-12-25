plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.chaquopy)
}

// One place for the version: it goes in the APK's name
// (PhotoManager-3.1.0-debug.apk) and in defaultConfig below. DevStore releases
// a new APK when versionCode goes up.
val appVersionName = "3.10.0"
val appVersionCode = 400
base.archivesName.set("PhotoManager-$appVersionName")

android {
    namespace = "com.photomanager.client"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.photomanager.client"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        // Every phone this can run on that still gets updates. A Python build
        // is about 15 MB for each kind of processor.
        ndk {
            abiFilters += "arm64-v8a"
            // The emulator on a PC: ./gradlew installDebug -Pemulator
            if (project.hasProperty("emulator")) abiFilters += "x86_64"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"),
                          "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // ScreensTest drives the screens against a REAL server (PicturesTest
            // draws them all to build/screens), and pulls a
            // ~150 MB Android image for Robolectric the first time. They run only
            // when a server is named:  PM_TEST_SERVER=http://host:port
            val server = System.getenv("PM_TEST_SERVER") ?: ""
            it.systemProperty("pm.server", server)
            if (server.isBlank()) it.exclude("**/ScreensTest*", "**/PicturesTest*")
            it.maxHeapSize = "2g"
        }
    }
}

// ---------------------------------------------------------------- the server
//
// "This phone" is the same Photo Manager server the NAS runs, started inside
// the app. Its source is the repo's own `app` and `core`, copied in here at
// build time, so the phone and the NAS can never have different rules about
// what a tool does. See src/main/python/pm_phone.py.

val stageServer by tasks.registering(Sync::class) {
    from(rootProject.file("..")) {
        include("app/**", "core/**")
        exclude("**/__pycache__/**")
    }
    into(layout.buildDirectory.dir("server-python"))
}

/**
 * Python 3.13 on the machine doing the build. Chaquopy needs the same version
 * as the one in the app (for Pillow), and on GitHub's runners it is installed
 * but not on the PATH.
 */
fun python313(): String {
    System.getenv("PM_PYTHON")?.takeIf { it.isNotBlank() }?.let { return it }
    val onPath = (System.getenv("PATH") ?: "").split(File.pathSeparator)
        .flatMap { listOf(File(it, "python3.13"), File(it, "python3.13.exe")) }
    val runner = File(System.getenv("RUNNER_TOOL_CACHE") ?: "/opt/hostedtoolcache", "Python")
        .listFiles { f -> f.name.startsWith("3.13.") }.orEmpty().sortedDescending()
        .map { File(it, "x64/bin/python3.13") }
    return (onPath + runner).firstOrNull { it.canExecute() }?.path ?: "python3.13"
}

chaquopy {
    defaultConfig {
        version = "3.13"
        buildPython(python313())
        pip { install("pillow==11.0.0") }
        // Read as files at run time: the page's pieces, and the tools' own
        // source (the Wording screen).
        extractPackages("app", "core")
    }
    sourceSets.getByName("main") {
        srcDir(layout.buildDirectory.dir("server-python"))
    }
}
tasks.configureEach {
    if (name.endsWith("PythonSources")) dependsOn(stageServer)
}

dependencies {
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    // Screens composed and driven on the JVM (see ScreensTest) - not a phone,
    // but real Compose layout, semantics and pointer input.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.work.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.test.manifest)
}
