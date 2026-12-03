import com.xemantic.annie.buildlogic.annieJvmArgs
import com.xemantic.annie.buildlogic.usePythonVenvOfTests

// The harness: the host unfolding cogitations, inferring by the cognizers of the providers' APIs,
// and storing and recording the cogitations, the intents being executed by the executor.
plugins {
    alias(libs.plugins.kotlin.jvm)
    // the input of the tool of intents, whose JSON schema is generated, see IntentTool
    alias(libs.plugins.kotlin.serialization)
    id("annie.convention")
    application
}

dependencies {
    api(project(":honest-annie-computer"))
    // the computers of the host, each one an executor process started of the classpath of the harness, see LocalComputerProvider,
    // communicating with the harness through its standard input and output
    implementation(project(":honest-annie-computer-local"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.anthropic.java)
    implementation(libs.openai.java)
    implementation(libs.xemantic.ai.file.magic)
    implementation(libs.xemantic.ai.money)
    implementation(libs.xemantic.ai.tool.schema)
    implementation(libs.kotlin.logging)

    runtimeOnly(libs.logback.classic)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.xemantic.kotlin.test)
}

// the application, and its distributions, are named after the whole project, not this module
val appName = rootProject.name

application {
    applicationName = appName
    mainClass = "com.xemantic.annie.harness.host.MainKt"
    applicationDefaultJvmArgs = annieJvmArgs
}

distributions.named("main") {
    distributionBaseName = appName
}

tasks.test {
    usePythonVenvOfTests()
}

// Run from the build, the harness uses the virtual environment of the tests,
// rather than preparing one of its own in the user cache, see PythonVenv.
tasks.named<JavaExec>("run") {
    args = (findProperty("input") as String?)?.let { listOf(it) } ?: emptyList()
    dependsOn(":installPythonPackages")
    // the cogitations are recorded in the directory Gradle was run from, by default the root of the project
    workingDir = rootProject.layout.projectDirectory.asFile
    // set at execution: setting it at configuration snapshots the whole environment into the configuration cache,
    // and a reused cache entry would then run the harness without the variables exported since, e.g. ANTHROPIC_MODEL
    val virtualEnv = rootProject.layout.projectDirectory.dir(".venv").asFile.absolutePath
    doFirst { (this as JavaExec).environment("VIRTUAL_ENV", virtualEnv) }
}

// Fills the constitution and skill templates with the sources of the API, of the agency and the text building,
// and of the skills, Python, the metacognition, JSON and the harness, as resources,
// the API without its implementation, being of expect declarations, whose actual ones the constitutions omit:
// constitution.md, the default one, of common.md, constitutions/<family>.md, the ones of model families, see Constitution.kt,
// of <vendor>/<family>.md, e.g. anthropic/claude-sonnet.md, the vendor only organizing them, each including common.md by {{> common.md}},
// and adding what is specific to its family, all of src/constitutions of the API,
// and skills/<name>.md, the documents of the core skills, listed by skills/index, see Skills.kt,
// the templates kept next to the sources they paste, in src/skills of the API, or in src/main/skills of the harness for the harness skill.
val generateConstitution = tasks.register("generateConstitution") {
    group = "annie"
    description = "Generates the constitution and skill resources from their templates and the API, skill and harness sources"
    val constitutions = rootProject.layout.projectDirectory.dir("honest-annie-api/src/constitutions")
    val apiSourceDir = rootProject.layout.projectDirectory.dir("honest-annie-api/src/commonMain/kotlin")
    val skills = listOf(
        rootProject.layout.projectDirectory.dir("honest-annie-api/src/skills"),
        layout.projectDirectory.dir("src/main/skills")
    )
    // the sources of each placeholder, the ones after the first appended without their package
    val sources = mapOf(
        "api" to listOf(apiSourceDir.file("Agency.kt"), apiSourceDir.file("Text.kt")),
        "python" to listOf(apiSourceDir.file("Python.kt")),
        "metacognition" to listOf(apiSourceDir.file("Metacognition.kt")),
        "json" to listOf(apiSourceDir.file("Json.kt")),
        "harness" to listOf(layout.projectDirectory.file("src/main/kotlin/Harness.kt"))
    )
    val outputDir = layout.buildDirectory.dir("generated/constitution/resources")
    inputs.dir(constitutions)
    skills.forEach { inputs.dir(it) }
    inputs.files(sources.values.flatten())
    outputs.dir(outputDir)
    doLast {
        val licenseHeader = Regex("""\A\s*/\*.*?\*/\s*""", RegexOption.DOT_MATCHES_ALL)
        // the serialization is the protocol between the harness and the executor, not what a cognizer acts through
        val serialization = Regex(
            """^[ \t]*(@Serializable\n|import kotlinx\.serialization\.Serializable\n)""",
            RegexOption.MULTILINE
        )
        // the API is shown by its declarations, implemented by the actual ones of the implMain of the api
        val expect = Regex("""^expect """, RegexOption.MULTILINE)
        val packageDeclaration = Regex("""\A\s*package [\w.]+\s*""")
        val include = Regex("""\{\{> ([\w./-]+)}}""")
        val output = outputDir.get().asFile
        output.deleteRecursively()
        val skillFiles = skills.flatMap { dir -> dir.asFile.listFiles { file -> file.extension == "md" }!!.toList() }.sortedBy { it.name }
        check(skillFiles.map { it.name }.distinct().size == skillFiles.size) { "Skills of the same name: $skillFiles" }
        val constitutionsDir = constitutions.asFile
        val families = constitutionsDir.listFiles { file -> file.isDirectory }!!
            .flatMap { vendor -> vendor.listFiles { file -> file.extension == "md" }!!.toList() }
        check(families.map { it.name }.distinct().size == families.size) { "Constitutions of the same family: $families" }
        val templates = mapOf("constitution.md" to constitutionsDir.resolve("common.md")) +
                families.associateBy { "constitutions/${it.name}" } +
                skillFiles.associateBy { "skills/${it.name}" }
        // the parts a constitution includes, themselves including others, resolved against src/constitutions
        fun included(text: String, depth: Int = 0): String {
            check(depth < 8) { "Parts including each other: $text" }
            return text.replace(include) { match ->
                val part = constitutionsDir.resolve(match.groupValues[1])
                check(part.isFile) { "No part ${match.groupValues[1]} in $constitutionsDir" }
                included(part.readText().trimEnd(), depth + 1)
            }
        }
        val texts = templates.mapValues { (_, template) -> included(template.readText()) }
        // each source pasted somewhere, so that a misspelled placeholder fails the build
        sources.keys.forEach { name ->
            check(texts.values.any { "{{$name}}" in it }) { "No template has {{$name}}" }
        }
        output.resolve("skills").mkdirs()
        output.resolve("skills/index").writeText(skillFiles.joinToString("") { "${it.nameWithoutExtension}\n" })
        texts.forEach { (path, template) ->
            val constitution = sources.entries.fold(template) { text, (name, files) ->
                val placeholder = "{{$name}}"
                if (placeholder !in text) return@fold text
                text.replace(placeholder, files.mapIndexed { index, file ->
                    val source = file.asFile.readText().replaceFirst(licenseHeader, "")
                    (if (index == 0) source else source.replaceFirst(packageDeclaration, ""))
                        .replace(serialization, "").replace(expect, "").trimEnd()
                }.joinToString("\n\n"))
            }
            output.resolve(path).apply { parentFile.mkdirs() }.writeText(constitution)
        }
    }
}

// The default constitution as a document of the repository, CONSTITUTION.md, describing the agent without its implementation:
// the generated constitution.md, its API filled in, with what the host fills in for each cogitation, see HarnessHost,
// the core skills listed like Skills.kt lists them, and the computer type of the local computer.
// It follows every generateConstitution, so that the committed document never lags behind the constitution, nor the API.
val generateConstitutionDocument = tasks.register("generateConstitutionDocument") {
    group = "annie"
    description = "Composes CONSTITUTION.md of the repository from the default constitution, the API and the skills"
    val generated = generateConstitution.map { it.outputs.files.singleFile }
    val document = rootProject.layout.projectDirectory.file("CONSTITUTION.md")
    inputs.dir(generated)
    outputs.file(document)
    doLast {
        val resources = generated.get()
        val description = Regex("""^description: (.*)$""", RegexOption.MULTILINE)
        val skills = resources.resolve("skills/index").readLines().filter { it.isNotBlank() }.joinToString("\n") { name ->
            val skill = resources.resolve("skills/$name.md").readText()
            "- `$name`: " + checkNotNull(description.find(skill)) { "No description of the skill $name" }.groupValues[1]
        }
        val constitution = resources.resolve("constitution.md").readText().trim()
            .replace("{{skills}}", skills)
            .replace("{{computers}}", "`default`")
        check("{{" !in constitution) { "A placeholder of the constitution is not filled in:\n" + constitution.lines().first { "{{" in it } }
        document.asFile.writeText(
            "> [!NOTE]\n" +
                "> This file is generated by `./gradlew generateConstitutionDocument`, from [common.md](honest-annie-api/src/constitutions/common.md)\n" +
                "> and the sources of the [API](honest-annie-api/src/commonMain/kotlin): do not edit it.\n" +
                "> The variants adjusting it for families of models are in [honest-annie-api/src/constitutions](honest-annie-api/src/constitutions).\n\n" +
                constitution + "\n"
        )
    }
}

generateConstitution {
    finalizedBy(generateConstitutionDocument)
}

sourceSets.main {
    resources.srcDir(generateConstitution)
}

// The Java runtime of the JDK running the build, linked with the modules the scripts of cognizers can use:
// all of Java SE, not only the ones the harness depends on, plus the JDK modules the Kotlin compiler relies on.
val runtimeImage = tasks.register<Exec>("runtimeImage") {
    group = "annie"
    description = "Links the Java runtime bundled with the runtime distribution"
    val javaHome = System.getProperty("java.home")
    val modules = listOf(
        "java.se",
        "jdk.compiler",
        "jdk.unsupported",
        "jdk.zipfs",
        "jdk.charsets",
        "jdk.localedata",
        "jdk.crypto.cryptoki",
        "jdk.httpserver",
        "jdk.management",
        "jdk.naming.dns",
        "jdk.net",
        "jdk.security.auth"
    )
    val outputDir = layout.buildDirectory.dir("runtime-image")
    inputs.property("javaHome", javaHome)
    inputs.property("modules", modules)
    outputs.dir(outputDir)
    executable = "$javaHome/bin/jlink"
    args(
        "--add-modules", modules.joinToString(","),
        "--strip-debug",
        "--no-man-pages",
        "--no-header-files",
        "--compress", "zip-6",
        "--output", outputDir.get().asFile.path
    )
    // jlink refuses to write into an existing directory
    doFirst { outputDir.get().asFile.deleteRecursively() }
}

// The distribution carrying its own Java runtime, which its start script uses instead of JAVA_HOME.
distributions.register("runtime") {
    distributionBaseName = "$appName-runtime"
    contents {
        from(tasks.installDist)
        exclude("bin/*.bat")
        filesMatching("bin/$appName") {
            filter { line ->
                if (line.startsWith("if [ -n \"\$JAVA_HOME\" ] ; then")) "JAVA_HOME=\$APP_HOME/runtime\n$line" else line
            }
        }
        into("runtime") {
            from(runtimeImage)
            // jlink makes the legal notices read-only, which would fail installing the distribution again
            filesMatching("**/legal/**") { permissions { user { write = true } } }
        }
    }
}

// The runtime is native, so its archive is named after the platform of the build, e.g. linux-x64 or macos-arm64.
tasks.named<Tar>("runtimeDistTar") {
    val os = System.getProperty("os.name").lowercase().let { if ("mac" in it) "macos" else it.substringBefore(' ') }
    val arch = System.getProperty("os.arch").let { if (it == "aarch64") "arm64" else if (it == "amd64" || it == "x86_64") "x64" else it }
    archiveClassifier = "$os-$arch"
    archiveExtension = "tar.gz"
    compression = Compression.GZIP
    // archives have fixed permissions by default, which would make the launcher and the runtime non-executable
    useFileSystemPermissions()
}

tasks.named("runtimeDistZip") {
    enabled = false
}

tasks.register<JavaExec>("listModels") {
    group = "annie"
    description = "Lists models exposed by the OpenAI-compatible endpoint at OPENAI_BASE_URL"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "com.xemantic.annie.harness.cognizer.openai.ListModelsKt"
    args = (findProperty("prompt") as String?)?.let { listOf(it) } ?: emptyList()
}
