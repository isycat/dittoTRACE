// What a board looks like: its layers as coloured triangles for ditto3D-renderer, and where the eye stands. It draws nothing itself.
kotlin {
    sourceSets {
        commonMain.dependencies {
            api("dittoTRACE-kernel:dittotrace-board-view")
            api("dittoTRACE-kernel:dittotrace-schematic-view")
            implementation("dittoTRACE-kernel:dittotrace-work")
        }
        commonTest.dependencies {
            implementation("dittoTRACE-kernel:dittotrace-board-files")
            implementation("dittoTRACE-kernel:dittotrace-schematic-files")
        }
    }
}
