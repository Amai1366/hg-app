import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Only explicitly requested demo/personal preview APKs can include local rendered derivative art.
val privatePetSource = providers.gradleProperty("privatePetAssetsDir").orNull?.let {
    rootProject.file(it).canonicalFile.also { directory ->
        val ignored = rootProject.file(".artifacts").canonicalFile
        require(directory.toPath().startsWith(ignored.toPath()) && directory.isDirectory) {
            "privatePetAssetsDir must be an existing, ignored .artifacts subdirectory"
        }
        val expected = setOf("ART-LICENSE.txt") + listOf("tororo", "hijiki").flatMap { cat ->
            listOf("still", "idle", "idle2", "tap", "greet", "groom", "happy").map { clip -> "$cat-$clip.webp" }
        }
        val art = directory.resolve("hue-private-pet")
        require(directory.listFiles()?.map { it.name }?.toSet() == setOf("hue-private-pet") &&
            art.listFiles()?.map { it.name }?.toSet() == expected &&
            art.listFiles()?.all { it.isFile && it.canonicalFile.parentFile == art.canonicalFile &&
                it.length() in 1L..8_000_000L } == true) {
            "Private demo pack must contain only the expected rendered WebP derivative frames and art notice"
        }
    }
}

// Personal device test only: distinct package, no production update feed or shared OAuth scheme.
val personalPreviewEnabled = providers.gradleProperty("personalPreview").orNull == "true"
if (personalPreviewEnabled) require(privatePetSource != null) {
    "personalPreview requires the local derivative-only privatePetAssetsDir"
}

android {
    namespace = "com.hebeu.jw"
    compileSdk = 36

    defaultConfig {
        buildConfigField("boolean", "PRIVATE_PET_ART", "false")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        applicationId = "com.hebeu.jw"
        minSdk = 26
        targetSdk = 36
        val releaseCode = providers.gradleProperty("releaseVersionCode").orNull ?: "13"
        val releaseName = providers.gradleProperty("releaseVersionName").orNull ?: "1.2.9-open-source"
        versionCode = releaseCode.toIntOrNull()?.takeIf { it in 1..2_100_000_000 }
            ?: error("releaseVersionCode must be a positive Android versionCode.")
        require(releaseName.length <= 64 && releaseName.matches(Regex("[0-9A-Za-z][0-9A-Za-z._+-]*"))) {
            "releaseVersionName must be a release-safe version string (1-64 characters)."
        }
        versionName = releaseName
        // 仅填写已获授权网关的公开配置，不得在 APK 中放置服务端密钥。
        val gatewayFile = rootProject.file("parcel-gateways.local.json")
        val gateways = providers.gradleProperty("parcelGateways").orNull
            ?: if (gatewayFile.isFile) gatewayFile.readText(Charsets.UTF_8) else "[]"
        buildConfigField("String", "PARCEL_GATEWAYS", groovy.json.JsonOutput.toJson(gateways))

        // 公共服务基础地址；不允许将服务端密钥放入 APK。未部署时留空。
        val serviceUrlFile = rootProject.file("service-base-url.local.txt")
        val serviceBaseUrl = (providers.gradleProperty("serviceBaseUrl").orNull
            ?: if (serviceUrlFile.isFile) serviceUrlFile.readText(Charsets.UTF_8) else "")
            .trim().trimEnd('/')
        if (serviceBaseUrl.isNotEmpty()) {
            val uri = URI(serviceBaseUrl)
            require(uri.scheme == "https" && !uri.host.isNullOrEmpty() && uri.rawUserInfo == null &&
                uri.rawQuery == null && uri.rawFragment == null && uri.rawPath.isNullOrEmpty()) {
                "serviceBaseUrl 必须是 HTTPS 服务根地址（不含路径、账号、参数或片段）。"
            }
        }
        buildConfigField("String", "SERVICE_BASE_URL", groovy.json.JsonOutput.toJson(serviceBaseUrl))

        // Explicit release sources override the old shared service, even when explicitly empty.
        // Never embed private-repository tokens or temporarily signed CDN URLs in a build.
        val configuredSources = providers.gradleProperty("updateManifestUrls").orNull
        val sources = configuredSources?.takeIf { it.isNotBlank() }?.split(',')?.map { it.trim() }.orEmpty()
        require(sources.size <= 3 && sources.distinct().size == sources.size) {
            "updateManifestUrls accepts at most three distinct public manifest URLs."
        }
        for (source in sources) {
            val uri = runCatching { URI(source) }.getOrNull()
            require(uri != null && source.length <= 2048 && uri.scheme == "https" &&
                uri.host?.lowercase() in setOf("github.com", "raw.githubusercontent.com", "gitee.com") &&
                uri.port in setOf(-1, 443) && uri.rawUserInfo == null && uri.rawQuery == null &&
                uri.rawFragment == null && !uri.rawPath.isNullOrBlank() && uri.rawPath != "/") {
                "updateManifestUrls requires anonymous HTTPS GitHub/Gitee file URLs without query or fragment."
            }
        }
        buildConfigField("String", "UPDATE_MANIFEST_URLS", groovy.json.JsonOutput.toJson(sources.joinToString(",")))
        buildConfigField("String", "LEGACY_UPDATE_BASE_URL",
            groovy.json.JsonOutput.toJson(if (configuredSources == null) serviceBaseUrl else ""))
    }

    buildTypes {
        create("demo") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
            buildConfigField("String", "SERVICE_BASE_URL", "\"\"")
            buildConfigField("String", "UPDATE_MANIFEST_URLS", "\"\"")
            buildConfigField("String", "LEGACY_UPDATE_BASE_URL", "\"\"")
            buildConfigField("boolean", "PRIVATE_PET_ART", (privatePetSource != null).toString())
            matchingFallbacks += "debug"
        }
        if (personalPreviewEnabled) {
            create("personalPreview") {
                initWith(getByName("debug"))
                applicationIdSuffix = ".preview"
                versionNameSuffix = "-personal"
                isDebuggable = false
                signingConfig = signingConfigs.getByName("debug")
                buildConfigField("boolean", "PRIVATE_PET_ART", "true")
                buildConfigField("String", "PARCEL_GATEWAYS", "\"[]\"")
                buildConfigField("String", "SERVICE_BASE_URL", "\"\"")
                buildConfigField("String", "UPDATE_MANIFEST_URLS", "\"\"")
                buildConfigField("String", "LEGACY_UPDATE_BASE_URL", "\"\"")
                matchingFallbacks += "release"
            }
        }
        release {
            isMinifyEnabled = false
        }
    }

    // 本机取件码识别只随联网版发布，演示版不注册通知监听或打包识别模型。
    listOf("debug", "release").forEach { variant ->
        sourceSets.getByName(variant) {
            java.srcDir("src/live/java")
            assets.srcDir("src/live/assets")
            manifest.srcFile("src/live/AndroidManifest.xml")
        }
    }

    privatePetSource?.let { sourceSets.getByName("demo").assets.srcDir(it) }

    if (personalPreviewEnabled) {
        sourceSets.getByName("personalPreview") {
            java.srcDirs("src/live/java", "src/release/java")
            assets.srcDirs("src/live/assets", requireNotNull(privatePetSource))
        }
        sourceSets.getByName("testPersonalPreview").java.srcDir("src/testDebug/java")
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
            merges += setOf("/META-INF/AL2.0", "/META-INF/LGPL2.1")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    (listOf("debug", "release") + if (personalPreviewEnabled) listOf("personalPreview") else emptyList()).forEach {
        add("${it}Implementation", "androidx.fragment:fragment:1.8.4")
        add("${it}Implementation", "cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    }
    implementation(platform("androidx.compose:compose-bom:2026.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("org.jetbrains.kotlinx:kotlinx-collections-immutable:0.5.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.zxing:core:3.5.3") // offline availability QR; Apache-2.0
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
