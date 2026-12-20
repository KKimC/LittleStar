plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// google-services.json이 준비된 경우에만 Firebase 설정 플러그인을 적용한다.
// (파일이 없으면 빌드는 되지만 Firebase는 초기화되지 않아 동기화가 비활성 상태로 동작)
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.example.littlestar"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.littlestar"
        minSdk = 24
        targetSdk = 37
        versionCode = 2
        versionName = "1.0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        // 개인 배포 주소는 APK 빌드 시에만 전달한다. 공개 버전 파일에는 URL을 넣지 않는다.
        debug {
            val folder = providers.gradleProperty("littleStarApkFolder").orNull.orEmpty()
            require(folder.isEmpty() || folder.matches(Regex("https://[A-Za-z0-9.-]+/[A-Za-z0-9_/-]+")))
            buildConfigField("String", "APK_FOLDER", "\"$folder\"")
        }
        release {
            buildConfigField("String", "APK_FOLDER", "\"\"")
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        // minSdk 24에서 java.time(날짜/주간 계산) 사용을 위한 desugaring
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    coreLibraryDesugaring(libs.android.desugar.jdk.libs)
    implementation(libs.play.services.mlkit.document.scanner)
    implementation(libs.androidx.ink.authoring.compose)
    implementation(libs.androidx.ink.rendering)
    implementation(libs.androidx.ink.storage)

    // Firebase 동기화
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.storage)
    implementation(libs.play.services.auth)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.coroutines.play.services)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
