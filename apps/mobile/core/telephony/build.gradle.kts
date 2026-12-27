plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.opensms.core.telephony"
    compileSdk =
        libs.versions.compileSdk
            .get()
            .toInt()

    defaultConfig {
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests {
            // The tests need the provider of the manifest, which gives Android access to the files of the MMS.
            isIncludeAndroidResources = true
            all {
                // Android never runs the `assert` of Java. The code of AOSP has many, so its tests do not run them.
                it.jvmArgs("-da:app.opensms.core.telephony.mms...")
            }
        }
    }

    buildTypes {
        debug {
            // A deliberate action, because it can cost money: docs/adr/0014-testing-strategy-and-ci.md
            val realTransport =
                providers
                    .gradleProperty(
                        "opensms.realTransport",
                    ).map(String::toBoolean)
                    .getOrElse(false)
            if (realTransport) logger.warn("This debug build sends REAL messages.")
            buildConfigField("boolean", "REAL_TRANSPORT", realTransport.toString())
        }
    }
}

dependencies {
    api(project(":core:model"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.hilt.android)
    implementation(libs.kotlinx.coroutines.core)
    ksp(libs.hilt.compiler)

    testImplementation(libs.androidx.test.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
