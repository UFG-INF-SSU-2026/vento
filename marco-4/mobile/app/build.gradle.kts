plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Address of the backend as the phone sees it. With "adb reverse tcp:8080 tcp:8080" the emulator and a
// USB phone reach the backend running on the computer as https://localhost:8080 (the API certificate and
// the backend's Host check are both for "localhost"). Override with -PapiBaseUrl=https://...
val apiBaseUrl = (findProperty("apiBaseUrl") as String?) ?: "https://localhost:8080"

android {
    namespace = "com.vento.despensa"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.vento.despensa"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.1"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// The app trusts only the project's own CA (res/xml/network_security_config.xml), so it validates the identity
// of the backend and refuses any other certificate. The CA is generated per machine by marco-4/generate-certs.sh (or by docker compose up)
// and is never committed: this task copies its public part (ca.crt, no private key) into the build.
val copyCa by tasks.registering(Copy::class) {
    val source = (findProperty("ventoCa") as String?)?.let { file(it) } ?: file("../../certs/ca.crt")
    doFirst {
        if (!source.exists()) {
            throw GradleException(
                "CA certificate not found at $source. Generate the certificates in marco-4 ('bash generate-certs.sh' or 'docker compose up'), or pass -PventoCa=<path to ca.crt>."
            )
        }
    }
    from(source)
    into("src/main/res/raw")
    rename { "vento_ca.crt" }
}
tasks.named("preBuild") { dependsOn(copyCa) }

dependencies {
    implementation("androidx.core:core-ktx:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.6.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.6.1")
    implementation("androidx.activity:activity-compose:1.8.0")
    implementation(platform("androidx.compose:compose-bom:2024.04.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-sse:4.12.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    // real org.json for JVM unit tests (the android.jar one is only a stub)
    testImplementation("org.json:json:20240303")
}
