// The app: its documents, and the views and panels they are shown in. It runs in the window of dittotrace-desktop, and in dittoCAD's.
plugins {
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(libs.editor.frame)
            api("dittoTRACE-kernel:dittotrace-project")
            implementation("dittoTRACE-kernel:dittotrace-schematic-connectivity")
            implementation(project(":dittotrace-painting"))
            implementation(libs.renderer)
        }
        jvmTest.dependencies {
            runtimeOnly(libs.skiko.linux)
        }
    }
}
