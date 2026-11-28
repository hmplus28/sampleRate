plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.sampleratelab"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.sampleratelab"
        minSdk = 23
        targetSdk = 28
        versionCode = 2
        versionName = "2.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // برای استفاده آزمایشگاهی، نسخه Release با کلید debug امضا می‌شود تا مستقیم قابل نصب باشد
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        abortOnError = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // بدون هیچ وابستگی زمان اجرا؛ فقط کتابخانه‌های تست JVM
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
