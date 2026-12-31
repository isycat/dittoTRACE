// dittoTRACE as a program of its own, for the JVM, as a native one and as a page.
import org.gradle.kotlin.dsl.support.serviceOf

plugins {
    alias(libs.plugins.kotlin.compose)
}

apply(from = "third-party.gradle.kts")

/** The version in gradle.properties, which a release's tag must name. */
val programVersion: Provider<String> = providers.gradleProperty("dittotrace.version")

/** Writes the version into the program, and with `-Prelease=true` that it is a released one, which looks for newer releases. */
abstract class VersionSource : DefaultTask() {
    @get:Input
    abstract val version: Property<String>

    @get:Input
    abstract val released: Property<Boolean>

    @get:OutputDirectory
    abstract val sources: DirectoryProperty

    @TaskAction
    fun write() {
        sources.file("Version.kt").get().asFile.writeText(
            """
            |package dittotrace.desktop
            |
            |internal const val VERSION = "${version.get()}"
            |
            |/** The number of a released program, and empty in any other build, which never updates itself. */
            |internal const val RELEASED_VERSION = "${if (released.get()) version.get() else ""}"
            |
            """.trimMargin(),
        )
    }
}

val versionSource by tasks.registering(VersionSource::class) {
    version = programVersion
    released = providers.gradleProperty("release").map { it.toBoolean() }.orElse(false)
    sources = layout.buildDirectory.dir("generated/version")
}

kotlin {
    // Draws the splash as the program is built, and is no part of it.
    jvm().compilations.create("splash") {
        associateWith(this@create.target.compilations.getByName("main"))
        defaultSourceSet.dependencies {
            // Without the web browser in it.
            implementation(libs.compose.lib.get().toString()) { exclude("io.github.kevinnzou") }
        }
    }
    targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
        binaries.executable {
            entryPoint = "dittotrace.desktop.main"
            baseName = "dittoTRACE"
            // On Windows no console window opens beside it, as with the other ditto programs.
            if (konanTarget.family == org.jetbrains.kotlin.konan.target.Family.MINGW) linkerOpts("-Wl,--subsystem,windows")
        }
        // In a single file for Windows the program is a library, which the file's launcher runs in its own process.
        if (konanTarget.family == org.jetbrains.kotlin.konan.target.Family.MINGW) binaries.sharedLib { baseName = "dittoTRACE" }
    }
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("dittotrace")
        binaries.executable()
    }
    sourceSets {
        commonMain { kotlin.srcDirs(tasks.named("thirdPartyLicences"), versionSource) }
        commonMain.dependencies {
            implementation(project(":dittotrace-app"))
        }
        jvmMain.dependencies {
            for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos)) runtimeOnly(skiko)
        }
    }
}

tasks.register<JavaExec>("runJvm") {
    description = "Runs dittoTRACE on the JVM."
    val main = kotlin.jvm().compilations.getByName("main")
    classpath(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass.set("dittotrace.desktop.MainKt")
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt())) })
}

/** What the page needs beside its own code: Skia, the design's fonts, and js-joda, which kotlinx-datetime calls. */
val pageLibraries by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    pageLibraries(libs.skiko.page) { artifact { classifier = "skiko-runtime" } }
    pageLibraries(libs.editor.page) { artifact { classifier = "page" } }
    pageLibraries(libs.js.joda)
}

/** Skia for Windows, which a native program there loads from beside itself: in the version that the program is linked for. */
val windowsLibraries by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
    shouldResolveConsistentlyWith(configurations["mingwX64CompileKlibraries"])
}

dependencies {
    windowsLibraries(libs.skiko.windows.native) {
        artifact {
            classifier = "runtime"
            type = "zip"
        }
    }
}

/** The page as a directory that any web server can serve, put together without Node or webpack. */
fun registerPage(name: String, variant: String, binaries: String) = tasks.register<Sync>(name) {
    group = "build"
    description = "Puts together the page of dittoTRACE, from the $variant build."
    dependsOn("wasmJs${variant.replaceFirstChar(Char::uppercase)}ExecutableCompileSync")
    val output = "compileSync/wasmJs/main/${variant}Executable"
    from(layout.buildDirectory.dir("$output/kotlin")) {
        include("*.mjs", "custom-formatters.js")
        // A worker has no import map, so the code names the file itself.
        filesMatching("*.mjs") { filter { it.replace("'@js-joda/core'", "'./js-joda/js-joda.esm.js'") } }
    }
    from(layout.buildDirectory.dir("$output/$binaries")) { include("*.wasm") }
    val archives = serviceOf<ArchiveOperations>()
    from(pageLibraries.elements.map { files -> files.map { archives.zipTree(it.asFile) } }) {
        include("skiko.mjs", "skiko.wasm", "js-reexport-symbols.mjs", "fonts/**", "ditto-fonts/**")
        include("**/dist/js-joda.esm.js", "**/js-joda__core/*/LICENSE")
        eachFile { if ("webjars" in relativePath.segments) path = "js-joda/${this.name}" }
        includeEmptyDirs = false
    }
    from("page")
    from("icons/dittotrace.ico") { rename { "favicon.ico" } }
    into(layout.buildDirectory.dir(name))
}

registerPage("page", "production", "optimized")
registerPage("developmentPage", "development", "kotlin")

// A native program reads the fonts of its interface from beside itself. Without them the letters are those of the system.
// On Windows it doesn't start without Skia's library there.
kotlin.targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
    val forWindows = konanTarget.family == org.jetbrains.kotlin.konan.target.Family.MINGW
    binaries.configureEach {
        val program = this
        val archives = serviceOf<ArchiveOperations>()
        val beside = tasks.register<Copy>("filesFor${linkTaskName.removePrefix("link")}") {
            description = "Lays the fonts of the interface beside the program, and on Windows Skia's library."
            from(pageLibraries.elements.map { files -> files.map { archives.zipTree(it.asFile) } }) {
                include("fonts/**", "ditto-fonts/**")
                includeEmptyDirs = false
            }
            if (forWindows) from(windowsLibraries.elements.map { files -> files.map { archives.zipTree(it.asFile) } })
            into(program.outputDirectoryProperty)
            dependsOn(program.linkTaskProvider)
        }
        linkTaskProvider.configure { finalizedBy(beside) }
    }
}

/** The shared packer of the ditto programs, which writes a program and the files beside it as one file. */
val packer by configurations.creating { isCanBeConsumed = false }

dependencies {
    packer(libs.toolkit.packer)
}

/** What a single file shows from the moment it is started until the window has drawn. */
val splash by tasks.registering(JavaExec::class) {
    description = "Draws the splash."
    val drawing = kotlin.jvm().compilations.getByName("splash")
    classpath(drawing.output.allOutputs, drawing.runtimeDependencyFiles)
    mainClass.set("dittotrace.desktop.SplashKt")
    jvmArgs("--enable-native-access=ALL-UNNAMED", "-Djava.awt.headless=true")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt())) })
    val directory = layout.buildDirectory.dir("splash")
    outputs.dir(directory)
    args(directory.get().asFile.path)
}

/**
 * dittoTRACE as the one file that ships, [file], for the packer's [system]: what [link] made, with all that it reads. As it first runs it
 * unpacks that into `apps` in the app's own directory in the person's home, since Windows loads no library from within a file.
 * [launcher] is the program's file in there.
 */
fun registerSingleFile(name: String, system: String, link: String, output: String, launcher: String, file: String) {
    val directory = tasks.register<Sync>("${name}Files") {
        description = "Gathers what the single file for $system holds."
        dependsOn("filesFor${link.removePrefix("link")}")
        from(layout.buildDirectory.dir("bin/$output")) {
            exclude("*.h", "*.def", "*.a", "*.lib")
            rename { if (it.substringBeforeLast('.') == "dittoTRACE") launcher else it }
        }
        into(layout.buildDirectory.dir("single/$system-${output.substringAfter('/')}"))
    }
    tasks.register<JavaExec>(name) {
        group = "distribution"
        description = "Writes dittoTRACE as one file for $system."
        classpath = packer
        mainClass.set("toolkit.packaging.Cli")
        javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt())) })
        jvmArgs("--enable-native-access=ALL-UNNAMED")
        val single = layout.buildDirectory.file("distributions/${output.substringAfter('/')}/$file")
        val icon = layout.projectDirectory.file("icons/dittotrace.ico")
        inputs.files(directory)
        inputs.file(icon)
        outputs.file(single)
        args("single-file", layout.buildDirectory.dir("single/$system-${output.substringAfter('/')}").get().asFile.path)
        args(single.get().asFile.path, "--launcher", launcher, "--product", "dittotrace", "--system", system, "--icon", icon.asFile.path)
        val drawn = layout.buildDirectory.dir("splash")
        inputs.files(splash)
        args("--home", ".dittotrace", "--splash", drawn.get().asFile.path)
    }
}

for (kind in listOf("Debug", "Release")) {
    val made = kind.lowercase()
    registerSingleFile(
        "singleFile${kind}Windows",
        "windows-x86_64",
        "link${kind}SharedMingwX64",
        "mingwX64/${made}Shared",
        "dittoTRACE.dll",
        "dittoTRACE.exe",
    )
    registerSingleFile(
        "singleFile${kind}Linux",
        "linux-x86_64",
        "link${kind}ExecutableLinuxX64",
        "linuxX64/${made}Executable",
        "dittoTRACE",
        "dittoTRACE",
    )
}

// Signs a release's files for the updates of the programs people have, and writes its `update.json`. `-Prelease.dir` has a directory for
// each system (windows-x64, linux-x64, macos-arm64) with its one file. The key is in RELEASE_KEY alone and goes to the tool on its input.
tasks.register<JavaExec>("signRelease") {
    group = "distribution"
    description = "Signs a release for the program's own updates."
    classpath = packer
    mainClass.set("toolkit.packaging.Cli")
    outputs.upToDateWhen { false }
    val directory = rootProject.layout.projectDirectory.dir(providers.gradleProperty("release.dir"))
    val version = programVersion
    argumentProviders.add(
        CommandLineArgumentProvider {
            val systems = directory.get().asFile.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }
            val files = systems.map { system ->
                val file = system.listFiles().orEmpty().singleOrNull() ?: throw GradleException("$system has more or less than one file")
                "${system.name}=${file.absolutePath}"
            }
            val manifest = directory.get().file("update.json").asFile.path
            listOf("sign-release", manifest, "--program", "dittotrace", "--version", version.get()) + files
        },
    )
    val key = providers.environmentVariable("RELEASE_KEY")
    doFirst {
        val secret = key.orNull?.takeIf { it.isNotBlank() } ?: throw GradleException("There is no RELEASE_KEY to sign the release with")
        (this as JavaExec).standardInput = secret.byteInputStream()
    }
}

/** Makes `dittoTRACE.app` in a zip, on a Mac. Its signature has no certificate behind it, but Apple silicon starts nothing without one. */
abstract class MacApp : DefaultTask() {
    @get:InputDirectory
    abstract val built: DirectoryProperty

    @get:InputFile
    abstract val icon: RegularFileProperty

    @get:Input
    abstract val version: Property<String>

    @get:Internal
    abstract val work: DirectoryProperty

    @get:OutputFile
    abstract val zip: RegularFileProperty

    @get:javax.inject.Inject
    abstract val processes: ExecOperations

    private fun run(vararg command: String) {
        processes.exec { commandLine(*command) }
    }

    @TaskAction
    fun pack() {
        val directory = work.get().asFile
        directory.deleteRecursively()
        val app = directory.resolve("dittoTRACE.app")
        val programs = app.resolve("Contents/MacOS").apply { mkdirs() }
        val resources = app.resolve("Contents/Resources").apply { mkdirs() }
        // Signing takes only programs in MacOS. dittoTRACE looks for the rest beside itself, so links stand there.
        for (source in built.get().asFile.listFiles().orEmpty().filterNot { it.name.endsWith(".dSYM") }) {
            if (source.isFile && source.canExecute()) {
                val program = programs.resolve(source.name.removeSuffix(".kexe"))
                source.copyTo(program)
                program.setExecutable(true, false)
                run("codesign", "--force", "--sign", "-", program.path)
            } else {
                source.copyRecursively(resources.resolve(source.name))
                run("ln", "-s", "../Resources/${source.name}", programs.resolve(source.name).path)
            }
        }
        val icons = directory.resolve("dittoTRACE.iconset").apply { mkdirs() }
        for (size in listOf(16, 32, 128, 256, 512)) {
            for ((name, pixels) in listOf("${size}x$size" to size, "${size}x$size@2x" to size * 2)) {
                run("sips", "-z", "$pixels", "$pixels", icon.get().asFile.path, "--out", icons.resolve("icon_$name.png").path)
            }
        }
        run("iconutil", "-c", "icns", icons.path, "-o", resources.resolve("dittoTRACE.icns").path)
        app.resolve("Contents/Info.plist").writeText(
            """
            |<?xml version="1.0" encoding="UTF-8"?>
            |<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            |<plist version="1.0"><dict>
            |  <key>CFBundleIdentifier</key><string>com.isycat.dittotrace</string>
            |  <key>CFBundleName</key><string>dittoTRACE</string>
            |  <key>CFBundleExecutable</key><string>dittoTRACE</string>
            |  <key>CFBundleIconFile</key><string>dittoTRACE</string>
            |  <key>CFBundlePackageType</key><string>APPL</string>
            |  <key>CFBundleShortVersionString</key><string>${version.get()}</string>
            |  <key>CFBundleVersion</key><string>${version.get()}</string>
            |  <key>LSMinimumSystemVersion</key><string>12.0</string>
            |  <key>NSHighResolutionCapable</key><true/>
            |</dict></plist>
            |
            """.trimMargin(),
        )
        run("codesign", "--force", "--sign", "-", app.path)
        // As the program checks its next version, which it takes only then.
        run("codesign", "--verify", "--deep", "--strict", app.path)
        val target = zip.get().asFile
        target.parentFile.mkdirs()
        target.delete()
        run("ditto", "-c", "-k", "--keepParent", app.path, target.path)
    }
}

tasks.register<MacApp>("appReleaseMacos") {
    group = "distribution"
    description = "Writes dittoTRACE.app for macOS, zipped. Only on a Mac."
    dependsOn("filesForReleaseExecutableMacosArm64")
    built = layout.buildDirectory.dir("bin/macosArm64/releaseExecutable")
    icon = layout.projectDirectory.file("icons/dittotrace.png")
    version = programVersion
    work = layout.buildDirectory.dir("macosApp")
    zip = layout.buildDirectory.file("distributions/releaseExecutable/dittoTRACE-macos-arm64.zip")
}
