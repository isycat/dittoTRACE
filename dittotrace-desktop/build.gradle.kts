// dittoTRACE as a program of its own, for the JVM and as a native one.
plugins {
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
        binaries.executable {
            entryPoint = "dittotrace.desktop.main"
            baseName = "dittoTRACE"
        }
    }
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { binaries.executable() }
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
