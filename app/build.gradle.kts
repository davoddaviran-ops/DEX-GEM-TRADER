import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
}

val keystorePropsFile = rootProject.file("release.properties")
val keystoreProps = Properties()
if (keystorePropsFile.exists()) {
    FileInputStream(keystorePropsFile).use { keystoreProps.load(it) }
}

val envSigning = mapOf(
    "storeFile" to System.getenv("ANDROID_KEYSTORE_FILE"),
    "storePassword" to System.getenv("ANDROID_STORE_PASSWORD"),
    "keyAlias" to System.getenv("ANDROID_KEY_ALIAS"),
    "keyPassword" to System.getenv("ANDROID_KEY_PASSWORD")
)
val hasEnvSigning = envSigning.values.all { !it.isNullOrBlank() }
val hasFileSigning = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
    .all { !keystoreProps.getProperty(it).isNullOrBlank() }
val hasValidSigningProps = hasEnvSigning || hasFileSigning
val reownProjectId = providers.gradleProperty("REOWN_PROJECT_ID")
    .orElse(providers.environmentVariable("REOWN_PROJECT_ID"))
    .getOrElse("")

android {
    namespace = "com.memecoinhunter.app"
    compileSdk = 36

    lint {
        checkReleaseBuilds = false
    }

    signingConfigs {
        if (hasValidSigningProps) {
            create("release") {
                storeType = System.getenv("ANDROID_KEYSTORE_TYPE") ?: "PKCS12"
                storeFile = if (hasEnvSigning) {
                    file(envSigning["storeFile"]!!)
                } else {
                    rootProject.file(keystoreProps.getProperty("storeFile"))
                }
                storePassword = if (hasEnvSigning) envSigning["storePassword"]!!
                    else keystoreProps.getProperty("storePassword")
                keyAlias = if (hasEnvSigning) envSigning["keyAlias"]!!
                    else keystoreProps.getProperty("keyAlias")
                // PKCS12 stores the private-key entry with the keystore password.
                // Keep the separate key password only for JKS stores.
                keyPassword = if ((System.getenv("ANDROID_KEYSTORE_TYPE") ?: "PKCS12").equals("PKCS12", ignoreCase = true)) {
                    if (hasEnvSigning) envSigning["storePassword"]!!
                    else keystoreProps.getProperty("storePassword")
                } else {
                    if (hasEnvSigning) envSigning["keyPassword"]!!
                    else keystoreProps.getProperty("keyPassword")
                }
            }
        }
    }

    defaultConfig {
        applicationId = "com.memecoinhunter.app"
        minSdk = 23
        targetSdk = 36
        versionCode = 52
        versionName = "2.43"
        buildConfigField("String", "REOWN_PROJECT_ID", "\"$reownProjectId\"")

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            if (hasValidSigningProps) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    packaging {
        resources {
            resources.excludes.add("/META-INF/{AL2.0,LGPL2.1}")
            resources.excludes.add("META-INF/kotlinx_coroutines_core.version")
            resources.pickFirsts.add("nonJvmMain/default/linkdata/package_androidx/0_androidx.knm")
            resources.pickFirsts.add("nonJvmMain/default/linkdata/root_package/0_.knm")
            resources.pickFirsts.add("nonJvmMain/default/linkdata/module")
            resources.pickFirsts.add("nativeMain/default/linkdata/root_package/0_.knm")
            resources.pickFirsts.add("nativeMain/default/linkdata/module")
            resources.pickFirsts.add("commonMain/default/linkdata/root_package/0_.knm")
            resources.pickFirsts.add("commonMain/default/linkdata/module")
            resources.pickFirsts.add("commonMain/default/linkdata/package_androidx/0_androidx.knm")
            resources.merges.add("commonMain/default/manifest")
            resources.merges.add("nonJvmMain/default/manifest")
            resources.merges.add("nativeMain/default/manifest")
        }
    }

    configurations.all {
        resolutionStrategy {
            force("org.jetbrains.kotlin:kotlin-stdlib:2.3.21")
            force("org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.3.21")
            force("org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.3.21")
            force("androidx.collection:collection:1.5.0")
            force("androidx.annotation:annotation:1.8.1")
            force("androidx.core:core-ktx:1.8.0")
            force("androidx.collection:collection-ktx:1.5.0")
        }
    }
}

tasks.withType<JavaCompile> {
    options.compilerArgs.add("-Xlint:deprecation")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget("17"))
    }
}

dependencies {
    implementation(platform("com.reown:android-bom:1.6.13"))
    implementation("com.reown:android-core")
    implementation("com.reown:sign")
    // Compatibility probe: AppKit is resolved from the same Reown BOM; wallet UI wiring remains separate.
    implementation("com.reown:appkit")
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.android.material)
    implementation(libs.androidx.startup.runtime)
    implementation(libs.androidx.interpolator)
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
}
