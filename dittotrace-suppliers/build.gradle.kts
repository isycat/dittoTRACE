// What suppliers of parts have, asked for on the computer of whoever uses the program: LCSC's parts, and EasyEDA's drawings of them.
kotlin {
    sourceSets {
        commonMain.dependencies {
            api("dittoTRACE-kernel:dittotrace-board")
            api("dittoTRACE-kernel:dittotrace-parts-catalogue")
            api("dittoTRACE-kernel:dittotrace-schematic")
            api("dittoTRACE-kernel:dittotrace-step")
            implementation("dittoTRACE-kernel:dittotrace-drawing-files")
            implementation("dittoTRACE-kernel:dittotrace-files")
            implementation("dittoTRACE-kernel:dittotrace-footprints")
            implementation("dittoTRACE-kernel:dittotrace-maths")
            implementation("dittoTRACE-kernel:dittotrace-packing")
            implementation("dittoTRACE-kernel:dittotrace-syntax")
        }
        commonTest.dependencies {
            implementation("dittoTRACE-kernel:dittotrace-board-files")
            implementation("dittoTRACE-kernel:dittotrace-schematic-files")
        }
    }
}
