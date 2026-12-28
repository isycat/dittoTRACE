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
        mavenCentral()
    }
}

// The design kernel, at the commit that this repository names. What is changed in it is built along.
includeBuild("kernel")

include(":dittotrace-suppliers")
