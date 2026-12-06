/*
 * honest-annie - A recursive harness for cognizers acting through Kotlin scripts
 * Copyright (C) 2026  Kazimierz Pogoda / Xemantic
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.xemantic.annie.executor

import com.xemantic.annie.Agency
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.ConstitutionAlterer
import com.xemantic.annie.InMemoryContents
import com.xemantic.annie.Metacognition
import com.xemantic.annie.ExecutedIntent
import com.xemantic.annie.Execution
import com.xemantic.annie.Invocation
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.Python
import com.xemantic.annie.ScriptExecutor
import com.xemantic.annie.data
import com.xemantic.annie.of
import com.xemantic.annie.text
import com.xemantic.annie.invocation
import com.xemantic.annie.readNumbered
import com.xemantic.kotlin.introspection.KotlinIntrospector
import com.xemantic.kotlin.script.ScriptResult
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import com.xemantic.kotlin.script.ScriptSession
import com.xemantic.kotlin.script.python.Python as Interpreter
import org.intellij.lang.annotations.Language
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.io.path.createTempFile
import kotlin.io.path.writeText
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * The [ScriptExecutor] executing the intents of a single cogitation in a [ScriptSession],
 * created on the first intent, and released when closed,
 * together with the [python] of the intents, started after [preparePython] prepared its environment,
 * e.g. installing Jep.
 *
 * What an intent does on the computer of the executor, it does through the agency of the executor,
 * while it perceives its cogitation through the metacognition of the host: it executes processes, resolves the declarations of the [introspector],
 * the classpath of the scripts being the one of the executor, and requests by the [http] client,
 * so that the host and the executor can be processes of their own, even on other machines.
 *
 * What a skill provides to the scripts, e.g. `http`, is declared to the session once a cogitation of the intents used the skill,
 * see [SKILL_DECLARATIONS], reaching it through the [SessionSkills] of the agency of the session,
 * which refuses it to the scripts of a cogitation which did not use it, e.g. one sharing the session with its invoker.
 */
class SessionScriptExecutor(
    private val preparePython: () -> Unit = {},
    private val introspector: KotlinIntrospector = annieIntrospector,
    private val http: HttpClient = annieHttpClient
) : ScriptExecutor {

    // started on first use, as starting the first one initializes the Python environment of the JVM
    private val interpreter = lazy {
        try {
            preparePython()
            capturingOutput(Interpreter()).apply { exec(SPLIT_CELL) }
        } catch (e: Exception) {
            throw IllegalStateException(
                "python is unavailable, as the Python environment of the harness cannot be prepared:\n" +
                    "${e.message}\n" +
                    "Meanwhile run Python as a process, e.g. agency.execute(listOf(\"python3\", file)), " +
                    "which keeps nothing between intents, and whose result is only what it prints.",
                e
            )
        }
    }

    /** The Python of the intents, see [Python], forwarding to the [interpreter]. */
    val python: Python = object : Python {
        override suspend fun invoke(code: String): Any? = interpreter.value(code)
        override suspend fun set(name: String, value: Any?) {
            interpreter.value[name] = value
        }
    }

    private val agency = SwitchedAgency(python, http)

    private val session = lazy {
        ScriptSession { provide<Agency>("agency", agency) }
    }

    // whether the API of annie is imported into the session, see DEFAULT_IMPORTS
    private var imported = false

    // the skills whose provisions are declared to the session, see SKILL_DECLARATIONS
    private val declared = HashSet<String>()

    override suspend fun executeScript(
        intent: Phenomenon.Intent,
        metacognition: Metacognition,
        usedSkills: Set<String>,
        skills: List<String>,
        constitution: Constitution?,
        repl: String?,
        alterer: ConstitutionAlterer?
    ): ExecutedIntent {
        // what the intent creates, sent along its result, see ExecutedIntent.contents
        val contents = InMemoryContents()
        val executed = when (intent.language) {
            Phenomenon.Intent.Language.KOTLIN -> kotlin(intent.script, intent.timeout, metacognition, usedSkills, skills, constitution, repl, alterer, contents)
            Phenomenon.Intent.Language.PYTHON -> ExecutedIntent(python(intent.script, intent.timeout, contents))
            Phenomenon.Intent.Language.BASH -> ExecutedIntent(bash(intent.script, intent.timeout ?: 1.minutes, contents))
        }
        return executed.copy(contents = contents.of(executed.result + executed.output))
    }

    private suspend fun kotlin(
        script: String,
        timeout: Duration?,
        metacognition: Metacognition,
        usedSkills: Set<String>,
        skills: List<String>,
        constitution: Constitution?,
        repl: String?,
        alterer: ConstitutionAlterer?,
        contents: InMemoryContents
    ): ExecutedIntent {
        val collecting = ExecutorAgency(this, introspector, contents, metacognition, skills, usedSkills, constitution, repl, alterer)
        agency.current = collecting
        agency.currentMetacognition = metacognition
        agency.used = usedSkills
        val result: ScriptResult? = try {
            if (!imported) {
                val imports = session.value.execute(DEFAULT_IMPORTS)
                check(imports !is ScriptResult.Error) { "Cannot import the API of annie: ${(imports as ScriptResult.Error).message}" }
                imported = true
            }
            SKILL_DECLARATIONS.filterKeys { it in usedSkills && it !in declared }.forEach { (skill, declaration) ->
                val declared = session.value.execute(declaration)
                check(declared !is ScriptResult.Error) { "Cannot declare the skill $skill: ${(declared as ScriptResult.Error).message}" }
                this.declared += skill
            }
            if (timeout == null) session.value.execute(script) else withTimeoutOrNull(timeout) { session.value.execute(script) }
        } finally {
            collecting.seal()
        }
        val printed = if (interpreter.isInitialized()) interpreter.value.printed() else null
        // the value of the script is perceived by its cogitation, as the last of its output
        val value: Phenomenon? = (result as? ScriptResult.Value)?.let {
            when (val value = it.value) {
                null, Unit -> null
                // e.g. a lambda the script ends with, declaring it
                is Function<*> -> null
                // e.g. an image to see
                is ByteArray -> contents.data(value, "application/octet-stream")
                // e.g. `prompts.map { agency.invoke(it, it) }`
                is Iterable<*> if value.any() && value.all { it == Unit } -> null
                // as by `agency.perceive(value.toString())`, but for a runaway one
                else -> contents.text(value.toString().digest(VALUE_OMISSION))
            }
        }
        // an intent rests its cogitation only by enunciating, see Agency.enunciate, unless it fails, or impedes, which its cogitation perceives:
        // what it enunciated, and retained, is then the output of its cogitation, and what it perceived, its value included, perceived by no one, is dropped,
        // while of an intent going on nothing it enunciated is kept, as it reached no one
        val rests = result is ScriptResult.Value && collecting.enunciates && collecting.output.none { it is Impediment }
        val output = if (rests) collecting.answer.toList() else collecting.output + listOfNotNull(value)
        val phenomena = buildList {
            printed?.let { add(contents.text("Printed by Python:\n${it.digest("")}", "text/plain")) }
            addAll(
                when (result) {
                    null -> listOf(Phenomenon.Impediment(timedOut(timeout!!)))
                    is ScriptResult.Error -> listOf(Phenomenon.Impediment(result.message.digest().hinted()))
                    is ScriptResult.Value -> listOfNotNull(
                        result.resolvedVersions.takeIf { it.isNotEmpty() }?.let { versions ->
                            contents.text(
                                versions.entries.joinToString(prefix = "Resolved dependency versions: ") { (dependency, version) ->
                                    "$dependency:$version"
                                },
                                "text/plain"
                            )
                        }
                    )
                })
        }
        // an intent of which nothing would be perceived, e.g. only what it printed, is told so
        val unheard = result is ScriptResult.Value && phenomena.isEmpty() && output.isEmpty()
                && collecting.invoked.isEmpty() && collecting.using.isEmpty()
        return ExecutedIntent(
            result = phenomena,
            output = if (unheard) listOf(contents.text(NOTHING_PERCEIVED)) else output,
            invoked = collecting.invoked.toList(),
            skills = collecting.using.toList(),
            rests = rests
        )
    }

    /**
     * The result of the Python [script] of an intent, executed by the Python of the intents, like a cell of a notebook:
     * what it printed, followed by the `repr` of the value of its last statement, unless `None`, or not an expression,
     * or the impediment of its failure.
     * Once the [timeout] elapses, it is no longer awaited, as the Python of the intents cannot be interrupted,
     * so that the script runs on to its end, and the next intents using Python wait for it.
     */
    private suspend fun python(script: String, timeout: Duration?, contents: InMemoryContents): List<Phenomenon> {
        val python = try {
            interpreter.value
        } catch (e: IllegalStateException) {
            return listOf(Phenomenon.Impediment(e.message ?: e.toString()))
        }
        val cell: suspend () -> Result<String?> = {
            try {
                runInterruptible { Result.success(python.cell(script)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        val value = if (timeout == null) cell() else withTimeoutOrNull(timeout) { cell() }
        // what it printed is taken only once it ended, as the Python of the intents runs one call at a time
        if (value == null) return listOf(Phenomenon.Impediment(timedOut(timeout!!)))
        return listOfNotNull(
            python.printed()?.let { contents.text(it.digest(""), "text/plain") },
            value.fold(
                onSuccess = { repr -> repr?.let { contents.text(it.digest(""), "text/plain") } },
                onFailure = { e -> Phenomenon.Impediment((e.message ?: e.toString()).digest()) }
            )
        )
    }

    /**
     * The result of the bash [script] of an intent, executed as a process, destroyed once the [timeout] elapses:
     * what it wrote to its standard output, and to its standard error, followed by its exit code.
     */
    private suspend fun bash(script: String, timeout: Duration, contents: InMemoryContents): List<Phenomenon> {
        val execution = runInterruptible {
            executeProcess(listOf("bash", "-c", script), timeout = timeout, maxOutputSize = MAX_PROCESS_OUTPUT_SIZE)
        }
        val text = listOfNotNull(
            execution.stdout.trimEnd().ifEmpty { null },
            execution.stderr.trimEnd().ifEmpty { null }?.let { "standard error:\n$it" },
            execution.exitCode?.let { "exit code: $it" } ?: "destroyed as its timeout of $timeout elapsed"
        ).joinToString("\n")
        return listOf(contents.text(text.digest(""), "text/plain"))
    }

    private val closed = AtomicBoolean(false)

    /** Releases the session and the Python of the intents, calling it again having no effect. */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        if (session.isInitialized()) session.value.close()
        if (interpreter.isInitialized()) interpreter.value.use {
            it.exec("__import__('sys').annie_output.pop(__import__('threading').get_ident(), None)")
        }
    }

}

/**
 * Starts capturing what the [python] prints, to be perceived in the result of the intent, see [printed],
 * as otherwise it would be printed to the standard output of the host.
 *
 * Every Python of the JVM shares the `sys` module, so its streams are replaced once,
 * by ones keeping what each Python prints by the thread it runs on, see [CAPTURE_OUTPUT].
 */
private fun capturingOutput(python: Interpreter): Interpreter = try {
    synchronized(CAPTURE_OUTPUT) {
        python.exec(CAPTURE_OUTPUT)
    }
    python
} catch (e: Exception) {
    python.close()
    throw e
}

/**
 * Replaces `sys.stdout` and `sys.stderr`, once in the JVM, with streams keeping what each thread registered
 * in `sys.annie_output` writes, while passing on what any other thread writes,
 * and registers the thread of the Python executing it, without leaving any global variable.
 */
@Language("python")
private const val CAPTURE_OUTPUT = """
def _annie_capture_output():
    import io, sys, threading

    class CapturedOutput(io.TextIOBase):
        def __init__(self, stream, buffers):
            self.stream = stream
            self.buffers = buffers
        encoding = 'utf-8'
        errors = 'strict'
        def writable(self):
            return True
        def write(self, text):
            buffer = self.buffers.get(threading.get_ident())
            if buffer is None:
                return self.stream.write(text)
            buffer.append(text)
            return len(text)
        def flush(self):
            if threading.get_ident() not in self.buffers:
                self.stream.flush()

    if not hasattr(sys, 'annie_output'):
        sys.annie_output = {}
        sys.stdout = CapturedOutput(sys.stdout, sys.annie_output)
        sys.stderr = CapturedOutput(sys.stderr, sys.annie_output)
    sys.annie_output[threading.get_ident()] = []

_annie_capture_output()
del _annie_capture_output
"""

/** Takes what this Python printed since the last call, or `null` if nothing. */
private fun Interpreter.printed(): String? = eval<String>(
    "(lambda buffer: (''.join(buffer), buffer.clear())[0])" +
        "(__import__('sys').annie_output[__import__('threading').get_ident()])"
).trimEnd().ifEmpty { null }

/**
 * Executes the Python [code] like a cell of a notebook, its dependencies installed, see [Python],
 * returning the `repr` of the value of its last statement, or `null` when it is `None`, or not an expression,
 * so that the value is perceived as Python renders it, rather than converted to Kotlin.
 */
private fun Interpreter.cell(code: String): String? {
    this["_annie_cell"] = code
    val (statements, expression) = eval<List<*>>("_annie_split_cell(_annie_cell)").map { it as String }
    if (statements.isNotBlank()) exec(statements)
    if (expression.isEmpty()) return null
    return this("(lambda value: None if value is None else repr(value))(\n$expression\n)") as String?
}

/**
 * Declares `_annie_split_cell`, splitting Python code into its statements and its last expression, empty when there is none,
 * so that the expression is evaluated on its own, see [cell].
 * Code failing to parse is all statements, so that executing it raises its `SyntaxError`.
 */
@Language("python")
private const val SPLIT_CELL = """
def _annie_split_cell(code):
    import ast
    try:
        body = ast.parse(code).body
    except SyntaxError:
        return [code, '']
    if not body or not isinstance(body[-1], ast.Expr):
        return [code, '']
    last = body[-1]
    lines = code.splitlines(keepends=True)
    head = ''.join(lines[:last.lineno - 1]) + lines[last.lineno - 1].encode()[:last.col_offset].decode()
    return [head, code[len(head):]]
"""

/**
 * The first [MAX_RESULT_LENGTH] characters of this text of the result of an intent,
 * telling how many more are omitted and the file holding the whole text, followed by the [advice],
 * so that a runaway value does not swamp the cogitation, sent with every intent and recorded,
 * while the rest can still be read, e.g. by `sed -n`, without executing the script again.
 * How much of a result the model perceives is up to the cognizer, which cuts each text far shorter.
 */
private fun String.digest(advice: String): String {
    if (length <= MAX_RESULT_LENGTH) return this
    val whole = createTempFile("annie-result-", ".txt").apply { writeText(this@digest) }
    return take(MAX_RESULT_LENGTH) +
        "\n… ${length - MAX_RESULT_LENGTH} more characters omitted, the whole text being in $whole$advice"
}

/** How many characters of each text of the result of an intent the cogitation keeps, see [digest]. */
private const val MAX_RESULT_LENGTH = 1_000_000

/**
 * How many bytes of each output of a process, of [Agency.execute] or of a bash script, are kept,
 * only so that a runaway process does not exhaust the memory of the executor:
 * how much of it the model perceives is up to the cognizer.
 */
private const val MAX_PROCESS_OUTPUT_SIZE = 10_000_000

/** The impediment of an intent cancelled once its [timeout] elapsed. */
private fun timedOut(timeout: Duration): String =
    "The intent did not complete within its timeout of $timeout, so that it was cancelled: " +
        "code blocking its thread, rather than suspending, may still be running, and the next intents wait for it."

/**
 * What the session of the intents imports before the first one, so that a script uses the API of annie,
 * e.g. `Phenomenon`, without importing it: one forgetting to was the most frequent failure of an intent,
 * costing a whole step to fix, whatever the model. An import of a snippet stays visible to the later ones.
 * So are durations, e.g. `10.minutes` timing out `agency.bash`, and paths, e.g. `Path(file).writeText(…)`,
 * whose missing imports failed whole intents of edits, to be sent again,
 * and `File`, which models reach for rather than for paths, forgetting to import it.
 */
private const val DEFAULT_IMPORTS = """
import com.xemantic.annie.*
import kotlin.io.path.*
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
"""

private const val VALUE_OMISSION = "; keep the whole value in a `val`, " +
        "and let the script evaluate to a digest of what you need to know of it"

/**
 * The first errors of this message of a failed script, at most [MAX_ERRORS_LENGTH] characters of them,
 * telling how many more are omitted, so that, e.g. a script repeated over and over,
 * or code of another language outside a string, does not flood the cogitation with errors following from the first ones.
 */
private fun String.digest(): String {
    if (length <= MAX_ERRORS_LENGTH) return this
    val errors = split("\n\n")
    var length = 0
    val first = errors.takeWhile { error -> (length + error.length + 2 <= MAX_ERRORS_LENGTH).also { length += error.length + 2 } }
        .ifEmpty { listOf(errors.first().take(MAX_ERRORS_LENGTH)) }
    return first.joinToString("\n\n") + "\n\n${errors.size - first.size} more errors omitted"
}

private const val MAX_ERRORS_LENGTH = 4000

/**
 * This digest of the errors of a failed script with a hint at the cause of an error it is known to be misread by models,
 * so that the next intent fixes it rather than repeating it.
 */
private fun String.hinted(): String = when {
    "error: Unsupported escape sequence." in this -> "$this\n  $UNSUPPORTED_ESCAPE_HINT"
    "applyEdits" in this -> "$this\n  $EDITS_OF_SCRIPT_HINT"
    else -> this
}

/**
 * The hint at the edits of a script, as models seeing the harness apply the edits of the intent, in their constitution,
 * called `applyEdits`, internal to the executor, from their scripts, escaping the code they changed for a Kotlin string.
 */
internal const val EDITS_OF_SCRIPT_HINT: String =
    "Files are changed by the `edits` of your call, applied before its script, never from the script: " +
        "give them as the `edits` of the call, their texts the code as it is, never escaped for a Kotlin string."

/**
 * The hint at a backslash escaping for a shell or a regex, e.g. `\|` of `grep`, within a plain string,
 * which models kept writing in the commands of `agency.bash`, failing one intent after another.
 */
internal const val UNSUPPORTED_ESCAPE_HINT: String =
    "hint: a backslash of a shell command or a regex, like `\\|` of grep or `\\d`, is no escape of a Kotlin string - " +
        "write the command in a multi-dollar raw string, like `agency.bash(${'$'}${'$'}\"\"\"grep -n 'a\\|b' f\"\"\")`, " +
        "where a backslash is itself, and only `${'$'}${'$'}` interpolates."

/** Perceived of a Kotlin intent evaluating to nothing, which perceived, retained, enunciated, impeded, invoked and used nothing, so that its cognizer perceives it. */
internal const val NOTHING_PERCEIVED: String = "Nothing perceived"

/**
 * The agency of an intent, keeping what the intent invokes as its [invoked] cogitations,
 * what it perceives and retains as its [output], and what it enunciates as its [answer], within the cogitation of the intent, and acting on the computer of the [executor] itself:
 * its processes, and the declarations of its [introspector].
 * Sealed once the intent is executed, so that a thread or a coroutine the intent left running
 * acts no more on the computer, as the host no longer awaits it.
 */
private class ExecutorAgency(
    private val executor: SessionScriptExecutor,
    private val introspector: KotlinIntrospector,
    private val contents: InMemoryContents,
    private val metacognition: Metacognition,
    override val skills: List<String>,
    private val used: Set<String>,
    private val toldConstitution: Constitution?,
    private val toldRepl: String?,
    private val alterer: ConstitutionAlterer?
) : Agency {

    override val constitution: Constitution get() = checkNotNull(toldConstitution) { "No constitution of the cogitation is told to the executor" }

    override val repl: String get() = checkNotNull(toldRepl) { "No REPL of the cogitation is told to the executor" }

    @Volatile
    private var sealed = false

    fun seal() {
        sealed = true
    }

    private fun checkNotSealed() {
        check(!sealed) { "The intent is executed, its agency cannot be used anymore" }
    }

    val invoked = CopyOnWriteArrayList<Invocation>()

    /** What the intent perceives, retains, and impedes with, in their order: perceived by its cogitation, unless the intent rests it. */
    val output = CopyOnWriteArrayList<Phenomenon>()

    /** What the intent enunciates, and retains, in their order: the output of its cogitation, once the intent rests it. */
    val answer = CopyOnWriteArrayList<Phenomenon>()

    /** Whether the intent enunciates, resting its cogitation, see [enunciate]. */
    @Volatile
    var enunciates = false

    /** The skills the intent uses, in their order, see [use]. */
    val using = CopyOnWriteArrayList<String>()

    override val usedSkills: List<String> get() = (used + using).distinct()

    private fun checkCanUse(skills: Collection<String>) {
        val unknown = skills - this.skills.toSet()
        require(unknown.isEmpty()) {
            "No skill ${unknown.joinToString()} can be used by this cogitation, only: ${this.skills.joinToString().ifEmpty { "none" }}"
        }
    }

    // their documents responded by the harness
    override suspend fun use(vararg skills: String) {
        checkNotSealed()
        checkNotEnunciating("use a skill")
        checkCanUse(skills.toList())
        using += skills
    }

    // by the host, which keeps the constitutions, knows the one of the cogitation, and can refuse
    override suspend fun alterConstitution(text: String, reason: String, model: String): Constitution {
        checkNotSealed()
        return checkNotNull(alterer) { "No host alters constitutions for the executor" }.alter(text, reason, model)
    }

    override suspend fun invoke(
        name: String,
        prompt: String,
        constitution: Constitution,
        computer: String?,
        repl: String,
        independent: Boolean,
        skills: List<String>,
        use: List<String>
    ) {
        checkNotSealed()
        checkNotEnunciating("invoke")
        require(name.isNotBlank()) { "An invocation needs a name, telling its outcome" }
        require(invoked.none { it.name == name }) { "The invocation $name is already made by this intent: give each invocation a name of its own" }
        // the host refuses them too, as it knows the skills of the cogitation
        checkCanUse(skills + use)
        invoked += invocation(name, prompt, constitution, toldConstitution, computer, repl, toldRepl, independent, skills, use)
    }

    // refused once sealed, as the output of the intent is already returned to the harness
    override suspend fun perceive(text: String, contentType: String) {
        checkNotSealed()
        output += contents.text(text, contentType)
    }

    override suspend fun perceive(bytes: ByteArray, contentType: String) {
        checkNotSealed()
        output += contents.data(bytes, contentType)
    }

    override suspend fun retain(name: String, text: String, contentType: String) {
        checkNotSealed()
        checkCanRetain(name)
        retained(contents.text(text, contentType).copy(perceived = false, name = name))
    }

    override suspend fun retain(name: String, bytes: ByteArray, contentType: String) {
        checkNotSealed()
        checkCanRetain(name)
        retained(contents.data(bytes, contentType).copy(perceived = false, name = name))
    }

    /** Retained, the [phenomenon] is perceived as its markup by the cogitation of the intent, or by its invoker, once the intent rests it. */
    private fun retained(phenomenon: Phenomenon) {
        output += phenomenon
        answer += phenomenon
    }

    /** What is retained is read only by its name, which tells it among what the intent retains. */
    private fun checkCanRetain(name: String) {
        require(name.isNotBlank()) { "What is retained needs a name, by which scripts read it" }
        require(output.none { it.name == name }) { "The name $name is already retained by this intent: give each a name of its own" }
    }

    override suspend fun enunciate(text: String, contentType: String) {
        checkNotSealed()
        checkCanEnunciate()
        answer += contents.text(text, contentType)
        enunciates = true
    }

    override suspend fun enunciate(bytes: ByteArray, contentType: String) {
        checkNotSealed()
        checkCanEnunciate()
        answer += contents.data(bytes, contentType)
        enunciates = true
    }

    /** What is enunciated is lost unless the intent rests, which one invoking, or using a skill, never does: refused, rather than dropped. */
    private fun checkCanEnunciate() {
        check(invoked.isEmpty() && using.isEmpty()) { enunciatingRests(if (invoked.isNotEmpty()) "invoke" else "use a skill") }
    }

    private fun checkNotEnunciating(going: String) {
        check(!enunciates) { enunciatingRests(going) }
    }

    // perceived by the cogitation, which never rests by an intent impeding
    override suspend fun impede(reason: String) {
        checkNotSealed()
        output += Phenomenon.Impediment(reason)
    }

    override suspend fun resolveDeclaration(name: String, page: Int, pageSize: Int): String? =
        introspector.resolve(name, page, pageSize)

    override suspend fun searchDeclarations(query: String, page: Int, pageSize: Int): String? =
        introspector.search(query, page, pageSize)

    override suspend fun execute(
        command: List<String>,
        stdin: ByteArray?,
        directory: String?,
        environment: Map<String, String>,
        timeout: Duration
    ): Execution {
        checkNotSealed()
        // the thread of the session is not interrupted as the intent is cancelled, so that the process is destroyed by interrupting it here
        return runInterruptible { executeProcess(command, stdin, directory, environment, timeout, MAX_PROCESS_OUTPUT_SIZE) }
    }

    override suspend fun read(path: String, vararg lines: IntRange): String =
        runInterruptible { readNumbered(path, lines.toList()) }

    override suspend fun readText(path: String, vararg lines: IntRange): String =
        metacognition.readText(enunciated(path), *lines)

    override suspend fun readBytes(path: String): ByteArray =
        metacognition.readBytes(enunciated(path))

    /**
     * The text or data of the [path]: the last one of this name the cogitation itself retained,
     * or, of a path `invocation/name`, the one of the name in the last outcome of the invocation, enunciated in the cogitation once every cogitation an intent invoked rests,
     * the invocation being a path itself, e.g. `middle/leaf`, when its outcome was forwarded by the cogitation invoking it.
     * A path the cogitation has nothing of is read the same way from the cogitations invoking it, the nearest first,
     * so that an invoker hands data to the cogitations it invokes by retaining it, and naming it in their prompt.
     */
    private suspend fun enunciated(path: String): Phenomenon {
        val invocation = path.substringBeforeLast('/', "")
        check(invoked.none { it.name == invocation }) {
            "The cogitation $invocation invoked by this intent unfolds once this intent is executed: read its outcome in a later intent"
        }
        val own = metacognition.cogitation()
        own.enunciated(path)?.let { return it }
        // none of an independent cogitation, which perceives nothing of its invoker
        val invokers = metacognition.ancestorCogitations().asReversed()
        invokers.firstNotNullOfOrNull { it.enunciated(path) }?.let { return it }
        val name = path.substringAfterLast('/')
        val told = { names: List<String> -> names.distinct().joinToString().ifEmpty { "nothing named" } }
        if (invocation.isEmpty()) {
            val byInvokers = if (invokers.isEmpty()) "" else ", nor by its invokers, but: ${told(invokers.asReversed().flatMap { it.retainedNames })}"
            error(
                "Nothing named $path is retained by this cogitation, but: ${told(own.retainedNames)}$byInvokers: " +
                        "what an invoked cogitation retained is read by the name of its invocation too, e.g. `invocation/$path`"
            )
        }
        val outcomes = own.enunciations.filter { it.invocation != null }
        val outcome = checkNotNull(outcomes.lastOrNull { it.invocation == invocation }) {
            "No outcome of the invocation $invocation in this cogitation, but of: ${outcomes.mapNotNull { it.invocation }.distinct().joinToString().ifEmpty { "none" }}"
        }
        val impediments = outcome.phenomena.filterIsInstance<Phenomenon.Impediment>().joinToString("; ") { it.reason }
        error(
            "No $name in the outcome of the invocation $invocation, but: ${outcome.phenomena.mapNotNull { it.name }.joinToString().ifEmpty { "nothing named" }}" +
                    (if (impediments.isEmpty()) "" else ", impeded: $impediments")
        )
    }

}

/** The names of what this cogitation itself retained, or was given named, in their order. */
private val Cogitation.retainedNames: List<String>
    get() = enunciations.filter { it.invocation == null }.flatMap { it.phenomena }.mapNotNull { it.name }

/** The text or data of the [path] in this cogitation, see [ExecutorAgency.enunciated], `null` when it has none. */
private fun Cogitation.enunciated(path: String): Phenomenon? {
    val name = path.substringAfterLast('/')
    val within = if ('/' in path) {
        val invocation = path.substringBeforeLast('/')
        enunciations.lastOrNull { it.invocation == invocation }?.phenomena.orEmpty()
    } else enunciations.filter { it.invocation == null }.flatMap { it.phenomena }
    return within.lastOrNull { it.name == name }
}

/**
 * The refusal of an intent enunciating, which rests its cogitation, see [Agency.enunciate], yet [going] on, e.g. `invoke`:
 * it tells what the cognizer likely meant, a note to itself, which an enunciation resting the cogitation would turn into its answer.
 */
private fun enunciatingRests(going: String) =
    "An intent enunciating rests your cogitation, what it enunciated being your answer: it cannot also $going. " +
            "To tell yourself something while going on, use agency.perceive, and enunciate your answer in a later intent."

/** The name of this text or data, see [Agency.retain], `null` for any other phenomenon. */
private val Phenomenon.name: String? get() = when (this) {
    is Text -> name
    is Data -> name
    else -> null
}

/**
 * What the skills provide to the scripts, declared to their session once a cogitation of its intents used the skill, see [SKILL_DECLARATIONS],
 * each refusing the scripts of a cogitation which did not use it.
 */
interface SessionSkills {
    val metacognition: Metacognition
    val python: Python
    val http: HttpClient
}

/**
 * The [Agency] provided to a [ScriptSession], whose properties are fixed when it is created,
 * acting as the [current] agency, the one of the script being executed,
 * and providing what the skills [used] by its cogitation provide, see [SessionSkills].
 */
internal class SwitchedAgency(
    private val providedPython: Python,
    private val providedHttp: HttpClient
) : Agency, SessionSkills {

    @Volatile
    lateinit var current: Agency

    /** The metacognition of the cogitation of the script being executed. */
    @Volatile
    lateinit var currentMetacognition: Metacognition

    @Volatile
    var used: Set<String> = emptySet()

    private fun <T> provided(skill: String, value: T): T {
        check(skill in used) { notUsed(skill) }
        return value
    }

    override val constitution: Constitution get() = current.constitution

    override val repl: String get() = current.repl

    override val skills: List<String> get() = current.skills

    override val usedSkills: List<String> get() = current.usedSkills

    override val metacognition: Metacognition get() = provided("metacognition", currentMetacognition)

    override val python: Python get() = provided("python", providedPython)

    override val http: HttpClient get() = provided("http", providedHttp)

    override suspend fun use(vararg skills: String) = current.use(*skills)

    override suspend fun alterConstitution(text: String, reason: String, model: String) =
        current.alterConstitution(text, reason, model)

    override suspend fun invoke(
        name: String,
        prompt: String,
        constitution: Constitution,
        computer: String?,
        repl: String,
        independent: Boolean,
        skills: List<String>,
        use: List<String>
    ) = current.invoke(name, prompt, constitution, computer, repl, independent, skills, use)

    override suspend fun perceive(text: String, contentType: String) = current.perceive(text, contentType)

    override suspend fun perceive(bytes: ByteArray, contentType: String) = current.perceive(bytes, contentType)

    override suspend fun retain(name: String, text: String, contentType: String) = current.retain(name, text, contentType)

    override suspend fun retain(name: String, bytes: ByteArray, contentType: String) = current.retain(name, bytes, contentType)

    override suspend fun enunciate(text: String, contentType: String) = current.enunciate(text, contentType)

    override suspend fun enunciate(bytes: ByteArray, contentType: String) = current.enunciate(bytes, contentType)

    override suspend fun impede(reason: String) = current.impede(reason)

    override suspend fun resolveDeclaration(name: String, page: Int, pageSize: Int) =
        current.resolveDeclaration(name, page, pageSize)

    override suspend fun searchDeclarations(query: String, page: Int, pageSize: Int) =
        current.searchDeclarations(query, page, pageSize)

    override suspend fun execute(
        command: List<String>,
        stdin: ByteArray?,
        directory: String?,
        environment: Map<String, String>,
        timeout: Duration
    ) = current.execute(command, stdin, directory, environment, timeout)

    override suspend fun read(path: String, vararg lines: IntRange) = current.read(path, *lines)

    override suspend fun readText(path: String, vararg lines: IntRange) = current.readText(path, *lines)

    override suspend fun readBytes(path: String) = current.readBytes(path)

}

/** The impediment of a script using what the [skill] provides, the skill not used by its cogitation. */
internal fun notUsed(skill: String): String =
    "The skill $skill is not used by this cogitation: use it with `agency.use(\"$skill\")` in a Kotlin script, " +
        "if it is one of `agency.skills`, see the constitution."

/**
 * The declarations of what each skill provides to the scripts, by the name of the skill,
 * executed in the session before the first intent of a cogitation which used it, see [SessionSkills].
 */
private val SKILL_DECLARATIONS: Map<String, String> = mapOf(
    "metacognition" to "val metacognition: Metacognition get() = (agency as com.xemantic.annie.executor.SessionSkills).metacognition",
    "python" to "val python: Python get() = (agency as com.xemantic.annie.executor.SessionSkills).python",
    "http" to "val http: io.ktor.client.HttpClient get() = (agency as com.xemantic.annie.executor.SessionSkills).http"
)
