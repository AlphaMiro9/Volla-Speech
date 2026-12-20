import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.File
import javax.inject.Inject

/**
 * Builds the Rust core (`rust/volla-core`) for Android with the NDK's clang as linker and writes
 * `<abi>/libvolla_core.so` into [outputDir], which the app adds as a generated jniLibs source.
 *
 * No cargo-ndk needed: the NDK's clang is called directly with `--target=<triple><minSdk>`.
 * Libraries are linked with 16 KB page alignment (required on Android 15+ devices with 16 KB pages).
 * Folders of the building computer stay out of the library, so that the same source gives the same file everywhere.
 */
@CacheableTask
abstract class CargoNdkBuild : DefaultTask() {

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val crateDir: DirectoryProperty

    @get:Internal
    abstract val ndkDir: DirectoryProperty

    @get:Input
    abstract val ndkVersion: Property<String>

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Input
    abstract val release: Property<Boolean>

    @get:Internal
    abstract val cargoTargetDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    private fun triple(abi: String) = when (abi) {
        "arm64-v8a" -> "aarch64-linux-android"
        "armeabi-v7a" -> "armv7-linux-androideabi"
        "x86_64" -> "x86_64-linux-android"
        "x86" -> "i686-linux-android"
        else -> throw GradleException("Unsupported ABI '$abi'")
    }

    private fun clangTarget(abi: String) = if (abi == "armeabi-v7a") "armv7a-linux-androideabi" else triple(abi)

    private fun ndkHostTag(): String {
        val os = System.getProperty("os.name").lowercase()
        return when {
            os.contains("windows") -> "windows-x86_64"
            os.contains("mac") -> "darwin-x86_64"
            else -> "linux-x86_64"
        }
    }

    @TaskAction
    fun build() {
        val ndk = ndkDir.get().asFile
        val isWindows = System.getProperty("os.name").lowercase().contains("windows")
        val clang = File(ndk, "toolchains/llvm/prebuilt/${ndkHostTag()}/bin/clang" + if (isWindows) ".exe" else "")
        if (!clang.exists()) throw GradleException("NDK clang not found at $clang (ndkVersion ${ndkVersion.get()})")
        val manifest = crateDir.file("Cargo.toml").get().asFile
        val profile = if (release.get()) "release" else "debug"
        val cargoHome = System.getenv("CARGO_HOME") ?: File(System.getProperty("user.home"), ".cargo").absolutePath
        val out = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }

        for (abi in abis.get()) {
            val triple = triple(abi)
            val envKey = triple.uppercase().replace('-', '_')
            val rustflags = listOf(
                "-C", "link-arg=--target=${clangTarget(abi)}${minSdk.get()}",
                "-C", "link-arg=-Wl,-z,max-page-size=16384",
                "--remap-path-prefix=$cargoHome=/cargo",
                "--remap-path-prefix=${manifest.parentFile.absolutePath}=/core",
            ).joinToString("\u001f")
            val args = buildList {
                addAll(listOf("cargo", "build", "--lib", "--locked", "--manifest-path", manifest.absolutePath, "--target", triple))
                if (release.get()) add("--release")
            }
            val result = exec.exec {
                commandLine(args)
                environment("CARGO_TARGET_DIR", cargoTargetDir.get().asFile.absolutePath)
                environment("CARGO_TARGET_${envKey}_LINKER", clang.absolutePath)
                environment("CARGO_ENCODED_RUSTFLAGS", rustflags)
                isIgnoreExitValue = true
            }
            if (result.exitValue != 0) {
                throw GradleException(
                    "cargo build failed for $abi. Is the Rust target installed? Run: rustup target add $triple"
                )
            }
            val so = File(cargoTargetDir.get().asFile, "$triple/$profile/libvolla_core.so")
            so.copyTo(File(out, "$abi/libvolla_core.so"), overwrite = true)
        }
    }
}
