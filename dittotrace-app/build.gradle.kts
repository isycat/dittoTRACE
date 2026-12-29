// The app: its documents, and the views and panels they are shown in. It runs in the window of dittotrace-desktop, and in dittoCAD's.
plugins {
    alias(libs.plugins.kotlin.compose)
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
            implementation("dittoTRACE-kernel:dittotrace-export")
            implementation("dittoTRACE-kernel:dittotrace-footprint-checks")
            implementation("dittoTRACE-kernel:dittotrace-footprint-libraries")
            implementation("dittoTRACE-kernel:dittotrace-footprints")
            implementation("dittoTRACE-kernel:dittotrace-library-search")
            implementation("dittoTRACE-kernel:dittotrace-netlist")
            implementation("dittoTRACE-kernel:dittotrace-routing")
            implementation("dittoTRACE-kernel:dittotrace-schematic-checks")
            implementation("dittoTRACE-kernel:dittotrace-schematic-connectivity")
            implementation("dittoTRACE-kernel:dittotrace-schematic-editing")
            implementation("dittoTRACE-kernel:dittotrace-schematic-files")
            implementation(project(":dittotrace-painting"))
            implementation(libs.renderer)
        }
        commonTest.dependencies {
            implementation(libs.coroutines.test)
        }
        jvmTest.dependencies {
            runtimeOnly(libs.skiko.linux)
        }
    }
}
