plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("app.cash.paparazzi")
}
android {
    namespace = "app.parkingcoach"
    compileSdk = 34
    defaultConfig {
        applicationId = "app.parkingcoach"
        minSdk = 28            // Pleos 요구: API 28+
        targetSdk = 34
        versionCode = 13
        versionName = "1.6.0"
    }
    // release 서명: 키스토어는 저장소에 두지 않는다(환경변수). 없으면 debug 키로 서명해 '실행 가능한 release' 는 유지
    signingConfigs {
        create("release") {
            val ks = System.getenv("SSOK_KEYSTORE")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks); storePassword = System.getenv("SSOK_KEYSTORE_PASS"); keyAlias = System.getenv("SSOK_KEY_ALIAS") ?: "ssok"; keyPassword = System.getenv("SSOK_KEY_PASS") ?: System.getenv("SSOK_KEYSTORE_PASS")
            } else { initWith(getByName("debug")) }
        }
    }
    buildTypes {
        release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("release") }
        // 시험판: 새 화면(site/drive3d, 3D)을 웹뷰로 넣어 본다. 본 앱과 따로 설치된다(app.parkingcoach.web3d). gradle :app:assembleWeb3d
        create("web3d") { initWith(getByName("debug")); applicationIdSuffix = ".web3d"; versionNameSuffix = "-web3d"; matchingFallbacks += "debug" }
    }
    testOptions { unitTests { isIncludeAndroidResources = true } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    useLibrary("android.car")   // AAOS CarPropertyManager: 기어(GEAR_SELECTION) 폴백 — Pleos Gear 도메인은 deprecated
    sourceSets["main"].kotlin.srcDir("src/main/kotlin"); sourceSets["main"].java.srcDir("src/main/java")
    sourceSets["test"].kotlin.srcDir("src/test/kotlin")
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("siteAssets"))   // 사진 · 차 그림: 원본은 site/ 하나
    sourceSets["web3d"].kotlin.srcDir("src/web3d/kotlin")
    sourceSets["web3d"].assets.srcDir(layout.buildDirectory.dir("web3dAssets"))
}
// 앱이 쓰는 사진(타기 전 준비) · 차 그림(주차 화면) · 3D 장면(카메라와 미러) → assets/site/. 저장소에 두 벌 두지 않는다
val siteAssets by tasks.registering(Sync::class) {
    from(rootProject.file("site")) { include("drive3d/live.html", "drive3d/view.js", "preview/sim.js", "preview/view3d.js", "preview/vendor/**", "preview/3d/*-27b.glb", "preview/3d/*-27s.glb", "preview/3d/*.hdr", "preview/3d/*.webp", "preview/ctl/*.webp", "drive3d/cars/*", "preview/prep/*.webp") }
    into(layout.buildDirectory.dir("siteAssets/site"))
}
tasks.named("preBuild") { dependsOn(siteAssets) }
// 시험판에 넣을 화면 파일: site/preview(소리 · 목소리 · 3D 모델 · sim.js) + site/drive3d(새 배치) → assets/site/
val web3dAssets by tasks.registering(Copy::class) {
    from(rootProject.file("site")) { include("preview/**", "drive3d/**"); exclude("preview/music/**") }
    into(layout.buildDirectory.dir("web3dAssets/site"))
}
tasks.matching { it.name.contains("Web3d") && (it.name.startsWith("merge") || it.name.startsWith("generate") || it.name.startsWith("package") || it.name.startsWith("lint")) }.configureEach { dependsOn(web3dAssets) }
dependencies {
    implementation("ai.pleos.playground:Vehicle:2.3.2")   // Pleos Connect Vehicle SDK (읽기: 조향각·깜빡이·브레이크·기어)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")   // 에뮬레이터 없이 앱을 띄워 프레임 루프·터치·결과까지 돌려 보는 실행 테스트(RunThroughTest)
}
tasks.withType<Test>().configureEach {
    maxHeapSize = "4g"   // Robolectric 실행 테스트(수천 프레임)
    val shots = project.findProperty("shots") != null
    systemProperty("robolectric.graphicsMode", if (shots) "NATIVE" else "LEGACY")
    if (shots) systemProperty("ssok.shots", "1")
}
