plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    // the mocks of the tests
    alias(libs.plugins.mokkery)
    id("annie.convention")
}

kotlin {

    jvm()
    // the browser, for the web application, tested on Node.js, which needs no browser
    js {
        nodejs()
    }

    sourceSets {

        commonMain {
            dependencies {
                api(project(":honest-annie-api"))
                // the client of HttpCogitationService, an application adding the engine of its platform
                api(libs.ktor.client.core)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.xemantic.kotlin.test)
                implementation(libs.ktor.client.mock)
            }
        }

    }

}
