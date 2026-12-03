pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
plugins {
    // downloads the JDK of the toolchain below when it is missing
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
rootProject.name = "tri-photos-mobile"
include(":shared")
