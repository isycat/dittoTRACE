rootProject.name = "dittoTRACE"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        // Asked first and alone for what is there, so that Maven Central isn't asked for snapshots it never has.
        exclusiveContent {
            forRepository { maven("https://repo.isycat.com") }
            filter { includeGroupAndSubgroups("com.isycat") }
        }
        mavenCentral()
        // Compose's AndroidX libraries are published only to Google's repository.
        google { content { includeGroupByRegex("""androidx\..*""") } }
    }
}

// The design kernel, at the commit that this repository names. What is changed in it is built along.
includeBuild("kernel")

include(":dittotrace-app")
include(":dittotrace-desktop")
include(":dittotrace-painting")
include(":dittotrace-suppliers")
