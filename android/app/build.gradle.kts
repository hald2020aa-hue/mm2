plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

base { archivesName.set("sss-rocket") }

android {
    namespace = "com.nn7.grabit"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nn7.grabit"
        minSdk = 29          // Android 10+: حفظ الملفات عبر MediaStore بلا أذونات تخزين
        targetSdk = 34
        versionCode = 6
        versionName = "0.6.0"
        // رقم الإيداع: يستخدمه التطبيق لمعرفة إن كان هناك إصدار أحدث في Releases
        buildConfigField("String", "GIT_SHA", "\"${System.getenv("GITHUB_SHA")?.take(7) ?: "dev"}\"")
    }

    buildFeatures { buildConfig = true }

    // لا تُحفظ أي مفاتيح توقيع في المستودع (انظر .gitignore):
    //  - Debug: إن وُجد app/debug.keystore (يضعه CI من السر DEBUG_KEYSTORE_B64) يُستخدم ليُثبَّت كل بناء فوق السابق؛
    //    وإلا يستخدم Android Gradle Plugin مفتاح debug الافتراضي المولَّد تلقائيًا.
    //  - Release: لا يُوقَّع إلا إذا وُفّرت متغيرات البيئة ROCKET_RELEASE_* ؛ وإلا يبقى غير موقّع ولا يُعدّ جاهزًا للنشر.
    val debugKeystore = file("debug.keystore")
    val releaseKeystorePath = System.getenv("ROCKET_RELEASE_KEYSTORE")
    signingConfigs {
        if (debugKeystore.exists()) {
            getByName("debug") {
                storeFile = debugKeystore
                storePassword = System.getenv("DEBUG_KEYSTORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("DEBUG_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("DEBUG_KEY_PASSWORD") ?: "android"
            }
        }
        if (!releaseKeystorePath.isNullOrBlank() && file(releaseKeystorePath).exists()) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("ROCKET_RELEASE_STORE_PASSWORD")
                keyAlias = System.getenv("ROCKET_RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("ROCKET_RELEASE_KEY_PASSWORD")
            }
        }
    }

    // APK لكل معمارية (أصغر حجمًا) + APK شامل
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false            // بلا R8: مكتبة yt-dlp تعتمد على الانعكاس
            // يُوقَّع فقط بمفتاح Release الحقيقي إن وُفّر؛ لا نستخدم مفتاح debug لتوقيع Release
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // مكتبة youtubedl-android تحزم Python/ffmpeg كملفات .so تحتاج استخراجًا
    packaging { jniLibs { useLegacyPackaging = true } }

    // نفس واجهة الويب (static/) تُحزم داخل التطبيق بلا نسخ مكرر
    sourceSets {
        getByName("main") { assets.srcDir("../../static") }
    }
}

val ytdl = "0.18.1"

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("androidx.work:work-runtime:2.9.1")   // فحص المصادر المراقَبة دوريًا
    implementation("io.github.junkfood02.youtubedl-android:library:$ytdl")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:$ytdl")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")   // org.json الحقيقي لاختبارات JVM (النسخة المدمجة في android.jar مجرد stubs)
}
