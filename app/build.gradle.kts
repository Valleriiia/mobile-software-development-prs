import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Дані підпису release-збірки: файл keystore.properties поза git або змінні середовища (для CI).
// Без них release збирається без підпису, і Gradle про це попереджає.
val keystoreProperties: Properties = Properties().also { props ->
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { props.load(it) }
}

fun signingValue(key: String, environmentVariable: String): String? =
    keystoreProperties.getProperty(key) ?: System.getenv(environmentVariable)

val mapsApiKey: String = Properties().also { props ->
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { props.load(it) }
}.getProperty("MAPS_API_KEY", "")

android {
    namespace = "app.energymonitor"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "app.energymonitor"
        minSdk = 24
        targetSdk = 37
        // Версію можна задати з командного рядка (-PappVersionCode=2 -PappVersionName=1.1)
        // без правки файлу; Google Play не приймає двох збірок із однаковим versionCode.
        versionCode = (findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (findProperty("appVersionName") as String?) ?: "1.0"

        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val storePath = signingValue("storeFile", "RELEASE_STORE_FILE")
            if (storePath != null) {
                storeFile = rootProject.file(storePath)
                storePassword = signingValue("storePassword", "RELEASE_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "RELEASE_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "RELEASE_KEY_PASSWORD")
            } else {
                logger.warn("keystore.properties не знайдено: release-збірка буде непідписаною (див. docs/RELEASE.md)")
            }
        }
    }

    buildTypes {
        debug {
            // Збирає дані покриття під час unit- та інструментальних тестів для звітів JaCoCo.
            enableUnitTestCoverage = true
            enableAndroidTestCoverage = true
        }
        release {
            // Мінімізація коду й ресурсів через R8; правила збереження у proguard-rules.pro
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests {
            // android.jar у unit-тестах лише заглушка; значення за замовчуванням замість винятків
            // дозволяють тестувати код, який побіжно торкається Log чи подібних класів.
            isReturnDefaultValues = true
        }
    }
    testCoverage {
        jacocoVersion = "0.8.13"
    }
}

// Однаковий вивід тестів локально й на CI: у консолі видно кожен проваленний тест із причиною,
// а HTML та XML звіти лежать у app/build/reports/tests і app/build/test-results.
tasks.withType<Test>().configureEach {
    testLogging {
        events(TestLogEvent.FAILED, TestLogEvent.SKIPPED)
        exceptionFormat = TestExceptionFormat.FULL
        showCauses = true
    }
    reports {
        html.required.set(true)
        junitXml.required.set(true)
    }
}

// Єдина команда перевірки якості: unit-тести, звіт покриття й статичний аналіз.
// Інструментальні UI-тести потребують емулятора чи пристрою, тому запускаються окремо
// (connectedDebugAndroidTest) і в цей набір не входять.
tasks.register("verifyAll") {
    group = "verification"
    description = "Unit-тести, звіт покриття JaCoCo і lint для debug-збірки"
    dependsOn("testDebugUnitTest", "createDebugUnitTestCoverageReport", "lintDebug")
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    annotationProcessor("androidx.room:room-compiler:2.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.0")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.room:room-ktx:2.8.5")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.09.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    implementation("com.github.PhilJay:MPAndroidChart:v3.1.0")
    testImplementation(kotlin("test"))
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-gson:3.0.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.google.maps.android:maps-compose:6.4.1")
    implementation("com.google.android.gms:play-services-maps:19.0.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
}