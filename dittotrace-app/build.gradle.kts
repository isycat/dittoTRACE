import org.gradle.kotlin.dsl.support.serviceOf

// The app: its documents, and the views and panels they are shown in. It runs in the window of dittotrace-desktop, and in dittoCAD's.
plugins {
    alias(libs.plugins.kotlin.compose)
}

/** Puts the designs in samples/, each a project directory, into the app as texts, which every target can read alike. */
abstract class SampleSources : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val samples: DirectoryProperty

    @get:OutputDirectory
    abstract val sources: DirectoryProperty

    @TaskAction
    fun write() {
        val designs = samples.get().asFile.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }
        val text = designs.joinToString(
            "\n",
            "@file:Suppress(\"ktlint\")\n\npackage dittotrace.app\n\ninternal object SampleFiles {\n",
            "}\n",
        ) { design ->
            val files = design.walkTopDown().filter { it.isFile }.sortedBy { it.path }.toList()
            val name = design.name.replace('-', '_').uppercase()
            files.joinToString("", "    val $name: Map<String, String> get() = mapOf(\n", "    )\n") { file ->
                // No constant of the JVM is longer than 64 KB.
                val parts = file.readText().chunked(PART).joinToString(", ") { "\"${escaped(it)}\"" }
                "        \"${file.relativeTo(design).invariantSeparatorsPath}\" to listOf($parts).joinToString(\"\"),\n"
            }
        }
        sources.file("SampleFiles.kt").get().asFile.writeText(text)
    }

    private fun escaped(text: String) =
        text.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$").replace("\r", "").replace("\n", "\\n")

    private companion object {
        const val PART = 16_000
    }
}

val sampleSources by tasks.registering(SampleSources::class) {
    samples = layout.projectDirectory.dir("samples")
    sources = layout.buildDirectory.dir("generated/samples")
}

kotlin {
    // The JVM and the native programs draw alike, and a page in its own way.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("desktop") {
                withJvm()
                group("native")
            }
        }
    }
    sourceSets {
        commonMain { kotlin.srcDir(sampleSources) }
        commonMain.dependencies {
            api(libs.editor.frame)
            api("dittoTRACE-kernel:dittotrace-project")
            implementation("dittoTRACE-kernel:dittotrace-autorouting")
            implementation("dittoTRACE-kernel:dittotrace-board-channels")
            implementation("dittoTRACE-kernel:dittotrace-board-checks")
            implementation("dittoTRACE-kernel:dittotrace-board-connectivity")
            implementation("dittoTRACE-kernel:dittotrace-board-editing")
            implementation("dittoTRACE-kernel:dittotrace-board-files")
            implementation("dittoTRACE-kernel:dittotrace-board-fixes")
            implementation("dittoTRACE-kernel:dittotrace-board-generators")
            implementation("dittoTRACE-kernel:dittotrace-board-handles")
            implementation("dittoTRACE-kernel:dittotrace-board-lengths")
            implementation("dittoTRACE-kernel:dittotrace-board-project")
            implementation("dittoTRACE-kernel:dittotrace-board-snapping")
            implementation("dittoTRACE-kernel:dittotrace-board-sync")
            implementation("dittoTRACE-kernel:dittotrace-board-tables")
            implementation("dittoTRACE-kernel:dittotrace-board-zones")
            implementation("dittoTRACE-kernel:dittotrace-drawing-files")
            implementation("dittoTRACE-kernel:dittotrace-export")
            implementation("dittoTRACE-kernel:dittotrace-footprint-checks")
            implementation("dittoTRACE-kernel:dittotrace-footprint-libraries")
            implementation("dittoTRACE-kernel:dittotrace-footprints")
            implementation("dittoTRACE-kernel:dittotrace-library-search")
            implementation("dittoTRACE-kernel:dittotrace-netlist")
            implementation("dittoTRACE-kernel:dittotrace-pdf")
            implementation("dittoTRACE-kernel:dittotrace-routing")
            implementation("dittoTRACE-kernel:dittotrace-schematic-checks")
            implementation("dittoTRACE-kernel:dittotrace-schematic-connectivity")
            implementation("dittoTRACE-kernel:dittotrace-schematic-editing")
            implementation("dittoTRACE-kernel:dittotrace-schematic-files")
            implementation("dittoTRACE-kernel:dittotrace-solver")
            implementation("dittoTRACE-kernel:dittotrace-yaml")
            implementation(project(":dittotrace-painting"))
            implementation(libs.renderer)
            implementation("com.isycat:ditto-components-github")
        }
        commonTest.dependencies {
            implementation(libs.coroutines.test)
        }
        jvmTest.dependencies {
            runtimeOnly(libs.skiko.linux)
        }
    }
}

/** Skia for Windows, which the tests there load from beside themselves: in the version that they are linked for. */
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

kotlin.mingwX64().binaries.configureEach {
    val program = this
    val archives = serviceOf<ArchiveOperations>()
    val beside = tasks.register<Copy>("filesFor${linkTaskName.removePrefix("link")}") {
        description = "Lays Skia's library beside the program."
        from(windowsLibraries.elements.map { files -> files.map { archives.zipTree(it.asFile) } })
        into(program.outputDirectoryProperty)
        dependsOn(program.linkTaskProvider)
    }
    linkTaskProvider.configure { finalizedBy(beside) }
}
tasks.matching { it.name == "mingwX64Test" }.configureEach { dependsOn("filesForDebugTestMingwX64") }
