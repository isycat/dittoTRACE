// dittoTRACE as a program of its own, for the JVM, as a native one and as a page.
import org.gradle.kotlin.dsl.support.serviceOf

plugins {
    alias(libs.plugins.kotlin.compose)
}

kotlin {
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
        args("--home", ".dittotrace")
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
