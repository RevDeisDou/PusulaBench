plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val rustDir = rootProject.file("native")
val nativeLibs = layout.buildDirectory.dir("generated/rustJni")
val rustTargets = mapOf(
    "arm64-v8a" to "aarch64-linux-android", "armeabi-v7a" to "armv7-linux-androideabi",
    "x86_64" to "x86_64-linux-android", "x86" to "i686-linux-android"
)
val rustBuilds = rustTargets.map { (abi, triple) ->
    tasks.register<Exec>("rust_" + abi) {
        workingDir(rustDir)
        inputs.files(fileTree(rustDir) { include("src/**", "Cargo.*") })
        val binary = rustDir.resolve("target/$triple/release/libpusula_cpu.so")
        outputs.file(binary)
        commandLine("cargo", "rustc", "--release", "--locked", "--target", triple, "--",
            "-C", "linker=rust-lld", "-C", "linker-flavor=ld.lld",
            "-C", "link-arg=-z", "-C", "link-arg=max-page-size=16384",
            "-C", "link-arg=--no-undefined", "-C", "link-arg=-soname=libpusula_cpu.so")
    }
}
val packageRust by tasks.registering(Sync::class) {
    dependsOn(rustBuilds)
    into(nativeLibs)
    rustTargets.forEach { (abi, triple) ->
        from(rustDir.resolve("target/$triple/release/libpusula_cpu.so")) { into(abi) }
    }
}
tasks.named("preBuild") { dependsOn(packageRust) }

val hostLib = rustDir.resolve("target/release/" + System.mapLibraryName("pusula_cpu"))
val rustHost by tasks.registering(Exec::class) {
    workingDir(rustDir)
    inputs.files(fileTree(rustDir) { include("src/**", "Cargo.*") })
    outputs.file(hostLib)
    commandLine("cargo", "build", "--release", "--locked")
}
tasks.withType<Test>().configureEach {
    dependsOn(rustHost)
    systemProperty("java.library.path", hostLib.parentFile.absolutePath)
    inputs.file(hostLib)
}

android {
    sourceSets["main"].jniLibs.srcDir(nativeLibs.get().asFile)
    namespace = "dev.pusula.bench"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "dev.pusula.bench"
        minSdk = 23
        targetSdk = 37
        versionCode = 6
        versionName = "0.5.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        aidl = true
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation(libs.json)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
