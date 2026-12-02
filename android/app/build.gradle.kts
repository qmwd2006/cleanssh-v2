import java.io.File
import java.util.Properties
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

plugins {
    id("com.android.application")
}

/** Repository root: the Cargo workspace and the fetched Zig inputs are here. */
val repoRoot: Directory = rootProject.layout.projectDirectory.dir("..")

/** Both Zig builds use the local toolchain override before the environment and PATH. */
val zigExecutable = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties"))
    .asText.orElse("")
    .map { text ->
        Properties().apply { load(text.reader()) }
            .getProperty("zig.path")?.trim()?.takeIf { it.isNotEmpty() }
    }
    .orElse(providers.environmentVariable("ZIG"))
    .orElse("zig")

/** Shared signing key supplied by CI through GitHub secrets; local builds fall back to debug. */
val signingStorePath = providers.environmentVariable("ANDROID_KEYSTORE_PATH")
val signingStorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD")
val signingKeyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS")
val signingKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD")
val hasSharedSigningKey = signingStorePath.isPresent &&
    signingStorePassword.isPresent && signingKeyAlias.isPresent && signingKeyPassword.isPresent

android {
    namespace = "com.cleanssh.app.ssh.v2"

    compileSdk = 37
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "com.cleanssh.app.ssh.v2"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "2.0"
        val gitCommit = System.getenv("GITHUB_SHA") ?: "local"
        val buildTime = System.currentTimeMillis().toString()
        buildConfigField("String", "GIT_COMMIT", "\"$gitCommit\"")
        buildConfigField("String", "BUILD_TIME", "\"$buildTime\"")
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (hasSharedSigningKey) {
            create("shared") {
                storeFile = file(signingStorePath.get())
                storePassword = signingStorePassword.get()
                keyAlias = signingKeyAlias.get()
                keyPassword = signingKeyPassword.get()
            }
        }
    }

    buildTypes {
        getByName("debug") {
            // Debug and release are signed with the same CI key when the secrets are present.
            if (hasSharedSigningKey) signingConfig = signingConfigs.getByName("shared")
        }
        getByName("release") {
            // Local builds without secrets still use the debug key, as before.
            signingConfig = if (hasSharedSigningKey) {
                signingConfigs.getByName("shared")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += "org/bouncycastle/pqc/**"
        jniLibs.useLegacyPackaging = false
    }

    lint {
        // sshj references optional GSS classes Android does not ship; the app uses password/key
        // auth only. BouncyCastle's trust-all class is a false positive for this app. Everything
        // else stays an error.
        warningsAsErrors = true
        disable += "InvalidPackage"
        disable += "MissingClass"
        disable += "UnusedResources"
        disable += "TrustAllX509TrustManager"
        informational += listOf(
            "GradleDependency",
            "AndroidGradlePluginVersion",
            "OldTargetApi",
            "ExpiringTargetSdkVersion",
            "OutdatedLibrary",
            "NewerVersionAvailable",
        )
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.recyclerview)
    implementation(libs.material)
    implementation(libs.sshj)
    implementation(libs.bouncycastle.prov)
    implementation(libs.bouncycastle.pkix)
    implementation(libs.slf4j.nop)
}

androidComponents {
    onVariants { variant ->
        val suffix = variant.name.replaceFirstChar(Char::uppercase)
        val buildRust = tasks.register<CargoNdkTask>("buildRust$suffix") {
            workspace.set(repoRoot)
            zig.set(zigExecutable)
            ndkDirectory.set(androidComponents.sdkComponents.ndkDirectory.map { it.asFile.path })
            outputDir.set(layout.buildDirectory.dir("generated/rust/${variant.name}/jniLibs"))
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(buildRust, CargoNdkTask::outputDir)
    }
}

/**
 * Builds the terminal-only native library with cargo-ndk. It compiles `hosts/android/src/vt.c`
 * and libghostty-vt behind the `VtNative` JNI names; no Appine kernel or guest runtime is linked.
 */
abstract class CargoNdkTask : DefaultTask() {
    @get:Internal
    abstract val workspace: DirectoryProperty

    @get:Input
    abstract val zig: Property<String>

    @get:Input
    abstract val ndkDirectory: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    init {
        // cargo does its own incremental builds
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun build() {
        val root = workspace.get().asFile
        exec.exec {
            workingDir = root
            executable = cargo()
            args(
                "ndk", "-t", "arm64-v8a", "--platform", "30",
                "-o", outputDir.get().asFile.path,
                "build", "-p", "cleanssh-v2-native", "--profile", "release",
            )
            environment("ANDROID_NDK_HOME", ndkDirectory.get())
            environment("ANDROID_NDK_ROOT", ndkDirectory.get())
            environment("ZIG", zig.get())
            environment("CARGO_TARGET_DIR", File(root, "target/android").path)
        }
    }

    private fun cargo(): String = File(System.getProperty("user.home"), ".cargo/bin/cargo")
        .takeIf { it.canExecute() }?.path ?: "cargo"
}