import org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpackConfig.DevServer

// The web application rendering recorded cogitations, received from the server, see honest-annie-server,
// as the classes the harness records them with, see Metacognition.kt of the API:
// a view model holding the state, with no DOM, see CogitationViewModel.kt, and a view building the DOM from it,
// by the DSL of xemantic-kotlin-js, see CogitationView.kt, the Markdown rendered by markanywhere, see Markdown.kt.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    id("annie.convention")
}

kotlin {

    js {
        browser {
            commonWebpackConfig {
                // the development server, reloading the application when it changes, passes the requests of the API to the server
                devServer = (devServer ?: DevServer()).copy(
                    port = 8080,
                    proxy = mutableListOf(
                        DevServer.Proxy(context = mutableListOf("/api"), target = "http://localhost:8090")
                    )
                )
            }
        }
        binaries.executable()
    }

    sourceSets {

        jsMain {
            dependencies {
                implementation(project(":honest-annie-api"))
                implementation(libs.ktor.client.js)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
                implementation(libs.xemantic.kotlin.js)
                implementation(libs.markanywhere.parse)
                implementation(libs.markanywhere.js)
            }
        }

        // run in a headless Chrome, as the rendering of Markdown needs a DOM
        jsTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.xemantic.kotlin.test)
            }
        }

    }

}

// the distribution of the application, which the server packages into its resources
val webDistribution = configurations.consumable("webDistribution")

artifacts {
    add(webDistribution.name, tasks.named("jsBrowserDistribution"))
}
