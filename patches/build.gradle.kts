import com.android.tools.r8.CompilationMode
import com.android.tools.r8.D8
import com.android.tools.r8.D8Command
import com.android.tools.r8.OutputMode
import com.android.tools.r8.utils.ArchiveResourceProvider
import ru.vyarus.gradle.plugin.animalsniffer.AnimalSniffer

plugins {
    // Fails the build if the patches file uses JDK APIs that do not exist on Android.
    alias(libs.plugins.animalsniffer)
}

group = "app.castlebusters"

patches {
    about {
        name = "Castle Busters Patches"
        description = "Morphe patches for the Android game Castle Busters"
        source = "git@github.com:HASANALI117/castle-busters-patches.git"
        author = "HASANALI117"
        contact = "https://github.com/HASANALI117/castle-busters-patches/issues"
        website = "https://github.com/HASANALI117/castle-busters-patches"
        license = "GPLv3"
    }
}

// Separate configuration so gson is available at runtime for the
// generatePatchesList task but never bundled into the APK.
val patchListGeneratorClasspath = configurations.create("patchListGeneratorClasspath")

// Tools that make the old designs' data for a game version. They run on the build machine
// and are not part of the patches file.
val generator: SourceSet = sourceSets.create("generator") {
    compileClasspath += sourceSets["main"].output
    runtimeClasspath += sourceSets["main"].output
}

dependencies {
    compileOnly(libs.gson)
    patchListGeneratorClasspath(libs.gson)
    "generatorImplementation"(libs.xz)

    // Android API level 26 is the minimum API the patches are compiled for (see buildAndroid).
    signature(libs.android.api.signature) { artifact { type = "signature" } }
}

animalsniffer {
    // Checking only the compiled sources would miss bundled dependencies,
    // so the whole patches file is checked by checkAndroidApi below.
    sourceSets = emptyList()
}

tasks {
    val patchesFile = jar.flatMap { it.archiveFile }

    register<JavaExec>("generatePatchesList") {
        description = "Build patch with patch list"

        dependsOn(build)

        classpath = sourceSets["main"].runtimeClasspath + patchListGeneratorClasspath
        mainClass.set("util.PatchListGeneratorKt")
        argumentProviders.add(CommandLineArgumentProvider {
            listOf(patchesFile.get().asFile.absolutePath)
        })
    }

    register<JavaExec>("generateBundleDelta") {
        description = "Builds a bundle delta. Usage: -Pprimary=<file> -Psecondary=<file> -Ptarget=<file> -Pout=<file> [-Prebuilt=<file>]"

        dependsOn(classes)

        classpath = sourceSets["main"].runtimeClasspath
        mainClass.set("util.BundleDeltaGeneratorKt")
        maxHeapSize = "6g"
        // Relative paths are taken from the repository root.
        workingDir = rootDir
        argumentProviders.add(CommandLineArgumentProvider {
            listOf("primary", "secondary", "target", "out").map { project.property(it).toString() } +
                listOfNotNull(project.findProperty("rebuilt")?.toString())
        })
    }

    register<JavaExec>("generateOldSkinsDelta") {
        description = "Ports the 1.16.2 character designs to a game version and builds its delta. " +
            "Usage: -Ptarget=<new version .apkm> -Plegacy=<1.16.2 .apkm> -Pdump=<new version il2cpp.cs> -Pout=<file> [-Pported=<file>]"

        dependsOn("generatorClasses")

        classpath = generator.runtimeClasspath
        mainClass.set("app.castlebusters.generator.GenerateOldSkinsKt")
        maxHeapSize = "6g"
        // Relative paths are taken from the repository root.
        workingDir = rootDir
        argumentProviders.add(CommandLineArgumentProvider {
            listOf("target", "legacy", "dump", "out").map { project.property(it).toString() } +
                listOfNotNull(project.findProperty("ported")?.toString())
        })
    }

    // The old designs' code hooks for a game version, built from src/native/oldskins with the
    // Android NDK. The result is committed, so building the patches does not need the NDK.
    register("buildOldSkinsHooks") {
        description = "Builds the old character designs' code hooks for a game version. " +
            "Usage: -PgameVersion=<version, e.g. 1.24.0> [-Pndk=<Android NDK directory>]"

        val version = providers.gradleProperty("gameVersion")
        val ndkProperty = providers.gradleProperty("ndk")
        val sources = file("src/native/oldskins")
        val resources = file("src/main/resources/app/castlebusters/patches/oldskins")
        val sdk = listOfNotNull(System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"))
            .map(::File) + File(System.getenv("LOCALAPPDATA") ?: "", "Android/Sdk")

        doLast {
            val header = sources.resolve("il2cpp-${version.get()}.h")
            require(header.isFile) { "No ${header.name}: the hooks are made for each game version" }
            val ndk = ndkProperty.orNull?.let(::File)
                ?: System.getenv("ANDROID_NDK_HOME")?.let(::File)
                ?: sdk.mapNotNull { File(it, "ndk").listFiles()?.maxByOrNull { d -> d.name } }.firstOrNull()
                ?: error("Android NDK not found: pass -Pndk=<directory>")
            val bin = File(ndk, "toolchains/llvm/prebuilt").listFiles()?.singleOrNull()?.resolve("bin")
                ?: error("No LLVM toolchain in $ndk")
            fun run(tool: String, vararg args: Any): String {
                val exe = bin.listFiles()!!.first { it.nameWithoutExtension == tool && it.extension in setOf("", "exe") }
                val process = ProcessBuilder(listOf(exe.path) + args.map { it.toString() }).redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().readText()
                require(process.waitFor() == 0) { "$tool failed:\n$output" }
                return output
            }

            val work = temporaryDir
            val flags = listOf(
                "--target=aarch64-linux-android26", "-O2", "-ffreestanding", "-fno-builtin", "-nostdlib",
                "-fno-pic", "-fno-pie", "-fno-stack-protector", "-fno-jump-tables", "-fno-unwind-tables",
                "-fno-asynchronous-unwind-tables", "-mno-outline-atomics",
                "-Wall", "-Wextra", "-Werror", "-Wno-unused-parameter", "-include", header.path,
            )
            val objects = listOf("hooks.c", "stubs.S", "symbols.S").map { name ->
                File(work, name.substringBefore('.') + ".o").also { run("clang", *flags.toTypedArray(), "-c", File(sources, name), "-o", it) }
            }
            // The library loads anywhere, so an address stored as data would be wrong: the code may
            // only refer to things relative to itself.
            val relocations = run("llvm-readelf", "-r", objects[0])
            require("R_AARCH64_ABS" !in relocations) { "hooks.c stores addresses:\n$relocations" }

            val script = File(work, "hooks.ld")
            run("clang", "-E", "-P", "-x", "c", "-include", header.path, File(sources, "hooks.ld"), "-o", script)
            val elf = File(work, "hooks.elf")
            run("ld.lld", "-static", "-nostdlib", "--no-pie", "-e", "0", "-T", script, *objects.toTypedArray(), "-o", elf)
            val sections = Regex("""\]\s+(\S+)""").findAll(run("llvm-readelf", "-S", "-W", elf)).map { it.groupValues[1] }
                .filter { it.startsWith(".") && it !in setOf(".symtab", ".strtab", ".shstrtab") }.toList()
            require(sections == listOf(".text")) { "The hooks have sections other than .text: $sections" }
            val out = File(resources, "libil2cpp-${version.get()}.hooks")
            run("llvm-objcopy", "-O", "binary", "-j", ".text", elf, out)
            println("wrote $out (${out.length()} bytes)")
        }
    }

    // Runs D8 on every class in the patches file (the patches and all bundled dependencies)
    // but outputs class files instead of dex, so the check sees the code as it runs on Android,
    // after D8 has replaced methods it backports such as List.of() and Optional.isEmpty().
    val desugarPatchesClasses = register("desugarPatchesClasses") {
        val classpath = sourceSets["main"].compileClasspath
        val output = layout.buildDirectory.file("animalsniffer/patches-desugared.jar")

        inputs.file(patchesFile)
        inputs.files(classpath)
        outputs.file(output)

        doLast {
            val patchesPath = patchesFile.get().asFile.toPath()
            val outputPath = output.get().asFile.toPath()

            D8.run(
                D8Command.builder()
                    .addProgramResourceProvider(ArchiveResourceProvider.fromArchive(patchesPath, true))
                    .addClasspathFiles(classpath.files.filter { it.exists() }.map { it.toPath() })
                    .setMode(CompilationMode.DEBUG)
                    .setMinApiLevel(26)
                    .setOutput(outputPath, OutputMode.ClassFile)
                    .build()
            )
        }
    }

    val extractPatchesClasses = register<Sync>("extractPatchesClasses") {
        from(desugarPatchesClasses.map { zipTree(it.outputs.files.singleFile) }) {
            include("**/*.class")
        }
        into(layout.buildDirectory.dir("animalsniffer/patches-classes"))
    }

    val checkAndroidApi = register<AnimalSniffer>("checkAndroidApi") {
        description = "Checks that the patches file only uses APIs available on Android."
        group = "verification"

        source(extractPatchesClasses)
        classpath = sourceSets["main"].compileClasspath
        animalsnifferSignatures = configurations["signature"]
        animalsnifferClasspath = configurations["animalsniffer"]
        // Only used to show source lines in the report.
        sourcesDirs = sourceSets["main"].allSource.sourceDirectories
        reports.text.outputLocation = layout.buildDirectory.file("reports/animalsniffer/patches.text")
        reports.csv.outputLocation = layout.buildDirectory.file("reports/animalsniffer/patches.csv")
    }

    check {
        dependsOn(checkAndroidApi)
    }

    // buildAndroid does not depend on check.
    named("buildAndroid") {
        dependsOn(checkAndroidApi)
    }

    // Used by gradle-semantic-release-plugin.
    publish {
        dependsOn("generatePatchesList")
    }
}
