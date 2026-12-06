// The checks of how recorded cogitations unfolded, applied to the recordings of the evals, see evals/:
// it reads recordings only, so it depends on the model of the cogitations, never on the harness unfolding them.
plugins {
    alias(libs.plugins.kotlin.jvm)
    id("annie.convention")
}

dependencies {
    api(project(":honest-annie-protocol"))
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.xemantic.kotlin.test)
}

// Not the `run` of the application plugin, which `./gradlew run`, running the harness, would start too.
tasks.register<JavaExec>("checkRecordings") {
    description = "Reports the checks of the recordings of a run of an eval, given as -Precordings=…, as JSON with -Pjson"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.xemantic.annie.evals.ReportKt"
    workingDir = rootProject.layout.projectDirectory.asFile
    val recordings = providers.gradleProperty("recordings")
    val json = providers.gradleProperty("json")
    doFirst {
        args = listOfNotNull(recordings.orNull, "--json".takeIf { json.isPresent })
    }
}
