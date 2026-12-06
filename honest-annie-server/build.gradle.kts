@file:Suppress("UnstableApiUsage")

import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

// The server of the recorded cogitations, see Recordings.kt, read back from the directory the recorder of the harness left them in,
// serving them as JSON to the web application rendering them, see honest-annie-web:
// alone, next to the development server of the web application, or with the web application packaged into it, as a standalone tool.
// It reads recordings only, so it depends on the model of the cogitations, never on the harness unfolding them,
// and it is multiplatform, of Ktor CIO and kotlinx-io, so that it can be compiled natively.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    id("annie.convention")
}

// the distribution of the web application, packaged into the resources of the server, which serves it
val web = configurations.dependencyScope("web")
val webDistribution = configurations.resolvable("webDistribution") {
    extendsFrom(web.get())
}

dependencies {
    web(project(path = ":honest-annie-web", configuration = "webDistribution"))
}

kotlin {

    jvm {
        @OptIn(ExperimentalKotlinGradlePluginApi::class)
        binaries {
            executable {
                mainClass = "com.xemantic.annie.server.MainKt"
            }
        }
    }
    // native, a standalone tool needing no JVM, switched off for now, like the native targets of the API
    //macosArm64()
    //linuxX64()
    //linuxArm64()

    sourceSets {

        commonMain {
            dependencies {
                api(project(":honest-annie-api"))
                implementation(libs.ktor.server.core)
                implementation(libs.ktor.server.cio)
                implementation(libs.ktor.server.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
                // the files of the recordings
                implementation(libs.kotlinx.io.core)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.xemantic.kotlin.test)
                implementation(libs.ktor.server.test.host)
                implementation(libs.ktor.client.content.negotiation)
            }
        }

        jvmMain {
            dependencies {
                runtimeOnly(libs.logback.classic)
            }
        }

    }

}

tasks.named<ProcessResources>("jvmProcessResources") {
    from(webDistribution) {
        into("web")
    }
}

tasks.named<JavaExec>("runJvm") {
    // the recordings are read from the directory Gradle was run from, by default the root of the project, where the harness records them
    workingDir = rootProject.layout.projectDirectory.asFile
    val cogitations = providers.gradleProperty("cogitations")
    val port = providers.gradleProperty("port")
    doFirst {
        args = listOfNotNull(cogitations.orNull, port.orNull?.let { "--port=$it" })
    }
}
