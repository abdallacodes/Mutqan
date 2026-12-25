plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.example.mutqan"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.mutqan.quran"
        minSdk = 24
        targetSdk = 36
        versionCode = 70600
        versionName = "7.6.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing: the key is used only when KEYSTORE_PASSWORD, KEY_ALIAS and KEY_PASSWORD
    // are set in the environment and a keystore is found, first of: $KEYSTORE_FILE,
    // app/keystore/release.keystore, ~/code/secrets/mutqan/mutqan-release.keystore. Nothing secret lives in
    // the repository. Otherwise the release build is signed with the debug key, so
    // `assembleRelease` still yields an installable APK locally.
    fun env(name: String) = System.getenv(name)?.takeIf { it.isNotBlank() }
    val releaseKeystore = listOfNotNull(
        env("KEYSTORE_FILE")?.let { file(it) },
        file("keystore/release.keystore"),
        file(System.getProperty("user.home") + "/code/secrets/mutqan/mutqan-release.keystore"),
    ).firstOrNull { it.exists() }.takeIf {
        env("KEYSTORE_PASSWORD") != null && env("KEY_ALIAS") != null && env("KEY_PASSWORD") != null
    }

    if (releaseKeystore != null) {
        signingConfigs {
            create("release") {
                storeFile = releaseKeystore
                storePassword = env("KEYSTORE_PASSWORD")
                keyAlias = env("KEY_ALIAS")
                keyPassword = env("KEY_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        // A test build that sits beside the real app on a phone, with its own data (and, see the bottom of this file,
        // without Firebase, so it cannot reach anyone's cloud copy): ./gradlew :app:installDirectDebug -PsideBySide
        // -PsideBySide=recite makes one more copy (com.mutqan.quran.test.recite), so two pieces of work can be tried at once.
        debug {
            providers.gradleProperty("sideBySide").orNull?.let { copy ->
                applicationIdSuffix = if (copy.isBlank()) ".test" else ".test.$copy"
                versionNameSuffix = "-test"
            }
        }
        release {
            signingConfig = if (releaseKeystore != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            // R8 makes the code smaller and faster, which a slow device feels. Names are kept (see proguard-rules.pro), and
            // resources are left as they are.
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    // Two builds of one app. "play" is the Google Play bundle: no code that downloads or installs an APK, no permission to
    // install packages (Play does not let an app update itself any other way than through Play). "direct" is the APK on
    // GitHub, with the in-app updater (src/direct).
    flavorDimensions += "store"
    productFlavors {
        create("direct") { dimension = "store" }
        create("play") { dimension = "store" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    packaging {
        // The recitation listener's native code is large, so 32-bit phones get the app without it (ReciteEngine.isSupported).
        jniLibs.excludes += listOf("armeabi-v7a", "x86").flatMap { listOf("lib/$it/libonnxruntime*.so", "lib/$it/libtilawa.so") }
    }
    bundle {
        // The app switches its own language (Arabic first, English on request). With language splits Google Play
        // installs the split of a newly chosen language, which restarts the app, and the first launch got stuck
        // restarting. Both languages are tiny, so they stay in the base module.
        language { enableSplit = false }
    }
}

androidComponents {
    // The APK on GitHub is one file for every phone, and the listener's native code is 36 MB for each kind of processor. So
    // it is packed (Android unpacks it when installing), and a release has it for real phones only, not for x86 ones.
    // Google Play sends each phone its own part of the bundle.
    onVariants(selector().withFlavor("store" to "direct")) { variant ->
        variant.packaging.jniLibs.useLegacyPackaging.set(true)
        if (variant.buildType == "release") {
            variant.packaging.jniLibs.excludes.addAll("lib/x86_64/libonnxruntime*.so", "lib/x86_64/libtilawa.so")
        }
    }
}

dependencies {
    implementation(project(":quran"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)
    // Listens to a recitation on the device (domain/recite). Another version may want other files: see ReciteFiles.
    implementation(libs.tilawa.android)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)
    implementation(libs.kotlinx.coroutines.play.services)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

// Accounts and cloud sync need a Firebase project. Its google-services.json is not in the repository
// (it is git-ignored); without it the app still builds and runs, and the account section stays hidden.
// A side-by-side test build has another package name, which the file does not list, and it must not sign in anyway.
if (file("google-services.json").exists() && !providers.gradleProperty("sideBySide").isPresent) {
    apply(plugin = "com.google.gms.google-services")
}
