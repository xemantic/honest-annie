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

package com.xemantic.annie.harness.host

import com.xemantic.annie.Actant
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.id
import com.xemantic.annie.Contents
import com.xemantic.annie.InMemoryContents
import com.xemantic.annie.Enunciation
import com.xemantic.annie.ExecutedIntent
import com.xemantic.annie.Invocation
import com.xemantic.annie.Agency
import com.xemantic.annie.Metacognition
import com.xemantic.annie.harness.Allowance
import com.xemantic.annie.harness.outputEnunciations
import com.xemantic.annie.harness.output
import com.xemantic.annie.harness.plus
import com.xemantic.annie.Inference
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.ScriptExecutor
import com.xemantic.annie.computer.ComputerProvider
import com.xemantic.annie.harness.cognizer.Cognizer
import com.xemantic.annie.randomId
import com.xemantic.annie.readBytes
import com.xemantic.annie.readText
import com.xemantic.annie.text
import com.xemantic.annie.harness.unfold
import com.xemantic.annie.harness.Skill
import com.xemantic.annie.harness.annieSkills
import com.xemantic.annie.harness.skillsListed
import com.xemantic.annie.harness.using
import com.xemantic.annie.skill
import io.github.oshai.kotlinlogging.KotlinLogging
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock

private val logger = KotlinLogging.logger {}

private val host = Actant(type = Actant.Type.COMPUTER, name = "harness host")

/** The actant of the prompt of an independent cogitation, which perceives no invoker, see [Agency.invoke]. */

/**
 * The reason of a new version of the constitution of the host meant for a model, telling another text than the former one,
 * as the host changed it, e.g. its API, or the computers and skills it offers, see [HarnessHost.cognize].
 */
const val CHANGED_BY_HOST: String = "Changed by the host, e.g. its API, or the computers and skills it offers"

/** The placeholder of a constitution the host replaces with the computer types it offers, see [HarnessHost]. */
const val COMPUTERS_PLACEHOLDER: String = "{{computers}}"

/**
 * Hosts the harness unfolding cogitations, see [Cogitation] and [unfold].
 *
 * Unfoldings ready for the next step are queued, and pulled from the queue to be unfolded by the harness.
 * After each step a cogitation is queued again, unless it awaits the cogitations it invoked, or rests:
 * its last enunciation rests it, see [Enunciation.rests].
 *
 * The cogitations an intent invokes are not unfolded by the intent: they are kept by its executor, see [ExecutedIntent.invoked],
 * recorded in the unfolding of the invoking cogitation, see [Unfolding.invoked], and only then dispatched by the host,
 * each one unfolding a cogitation of its own from its prompt, whose output is delivered back as a response to it once it rests.
 * Once all of them are answered, their responses are appended to the invoking cogitation, in the order of their invocations,
 * and it is queued again. The state of every unfolding is kept
 * in the [store] at each step.
 *
 * The intents of a cogitation execute on its computer, in its REPL, see [Cogitation.computer] and [Computers],
 * shared with the cogitations it invokes, unless they start a computer of one of the types of the [computers], in its `default` REPL, or name another REPL,
 * so that their declarations stay visible across the steps, and to the invoked cogitations,
 * each computer being started by the [computers] when an intent first executes on it,
 * and stopped once the cogitation it was started for rests, or the whole tree of cogitations for the one of the root,
 * its REPLs closed, the coroutines launched in them being cancelled.
 * What an intent does on a computer, e.g. executing a process, or its Python, see [Python],
 * is done by its executor, not by the host, which only acts within the cogitations, see [HostedAgency].
 *
 * Recording is done here and not by the harness: every inference of the cognizer provided to it is recorded,
 * and so is the cogitation each step of the harness unfolds, preceded by the inferences
 * the harness discarded, not enunciating them, e.g. to infer again, see [CogitationRecorder.record].
 * What the host does is logged, without the content of the phenomena, which is recorded instead.
 *
 * @param cognizer unfolding every cogitation, the root one and all the invoked ones.
 * @param recordingDir where cogitations are recorded by a [CogitationRecorder], `null` for no recording.
 * @param tokenBudget the tokens all the inferences of a tree of cogitations may spend, see [Inference.total],
 * `null` for no limit. Once spent, every cogitation of the tree is impeded at its next step instead of inferring again,
 * the inferences still in progress being the only ones exceeding it.
 * @param timeLimit how long a tree of cogitations may unfold, from when [cognize] is called, `null` for no limit.
 * Once passed, every cogitation of the tree is impeded at its next step, like once the [tokenBudget] is spent.
 * What is left of both is told to the harness at each step, see [Allowance].
 * @param parallelism how many steps of a tree of cogitations may execute at a time, `null` for no limit.
 * The steps beyond it wait in the queue.
 * @param computers providing the computers of the cogitations, see [ComputerProvider]: the one of the root cogitation,
 * and the ones a cogitation may start for the ones it invokes, see [Agency.invoke], of its types,
 * told to the cognizer in the constitution, by its `{{computers}}`.
 * @property contents keeping the content of the texts and data of every cogitation, see [Contents]:
 * the ones of a cogitation given to [cognize], and the ones the [cognizer] expresses, are kept by it too.
 * @param skills the skills a cogitation can use, see [Agency.use], of the ones of its [Cogitation.skills],
 * told to the cognizer in the constitution, by its `{{skills}}`.
 * @param constitutions keeping every constitution the cogitations unfold under, see [Metacognition.constitutions]:
 * the one of a cogitation given to [cognize], and every one the cogitations invoke another one under, see [constitutionOf].
 */
class HarnessHost(
    private val cognizer: Cognizer,
    private val store: CogitationStore = InMemoryCogitationStore(),
    private val recordingDir: Path? = null,
    private val tokenBudget: Long? = null,
    private val timeLimit: Duration? = null,
    private val parallelism: Int? = null,
    private val computers: ComputerProvider,
    val contents: Contents = InMemoryContents(),
    private val skills: List<Skill> = annieSkills,
    private val constitutions: ConstitutionStore = InMemoryConstitutionStore()
) {

    private val computerTypes: List<String> get() = computers.types

    private val runtimes = ConcurrentHashMap<String, Runtime>()

    private val dispatched: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * The in-memory counterpart of an [Unfolding]: cancelling its [job] cancels
     * the unfoldings of all its [invoked] runtimes, and theirs.
     *
     * @property rested the output of the root cogitation, once it rests.
     * @property queue of the ids of unfoldings ready for the next step, shared by the whole tree of cogitations.
     * @property spent the tokens inferred so far, shared by the whole tree of cogitations.
     * @property started when the whole tree of cogitations started unfolding.
     * @property computers the computers of the whole tree of cogitations, and their REPLs, executing the intents.
     * @property inferred by the current step of the harness, see [recordingCognizer].
     * @property intents the ids of the intents which made the invocations of its cogitation, by the id of the invocation.
     */
    private class Runtime(
        val recorder: CogitationRecorder?,
        val job: Job,
        val rested: CompletableDeferred<Enunciation>,
        val queue: SendChannel<String>,
        val spent: AtomicLong,
        val started: Instant,
        handler: CoroutineExceptionHandler,
        val computers: Computers
    ) {
        val mutex = Mutex()
        val scope = CoroutineScope(job + handler)
        val invoked = CopyOnWriteArrayList<Runtime>()
        val intents = ConcurrentHashMap<String, String>()
        @Volatile
        var inferred: MutableList<Enunciation> = CopyOnWriteArrayList()
    }

    /**
     * Unfolds the [cogitation] until it rests, together with all the cogitations it invokes,
     * under its constitution, the template whose placeholders the host fills in, see [CHANGED_BY_HOST].
     *
     * @return the output of the cogitation, enunciated by [Actant.SELF].
     */
    suspend fun cognize(
        cogitation: Cogitation
    ): Enunciation = coroutineScope {
        // the constitution given is the template the host fills in, a new version of the host when it tells another text,
        // altering the former version: the original one of the host, telling no reason, or one it changed
        val template = cogitation.constitution.text
        val model = cogitation.constitution.model
        val text = told(template, cogitation.skills)
        val former = constitutions.constitutions(model).lastOrNull {
            (it.alters == null && it.reason == null) || it.reason == CHANGED_BY_HOST
        }
        val told = cogitation.copy(constitution = hostConstitution(text, model, former, CHANGED_BY_HOST))
        val root = Unfolding(id = randomId(), cogitation = told, template = template)
        logger.info { "[${root.id}] Cognizing root cogitation of ${cogitation.enunciations.size} enunciation(s)" }
        val rested = CompletableDeferred<Enunciation>()
        val job = SupervisorJob(coroutineContext[Job])
        val queue = Channel<String>(Channel.UNLIMITED)
        val runtime = Runtime(
            recorder = recordingDir?.let { CogitationRecorder(it, contents) },
            job = job,
            rested = rested,
            queue = queue,
            spent = AtomicLong(),
            started = Clock.System.now(),
            handler = CoroutineExceptionHandler { _, e -> rested.completeExceptionally(e) },
            computers = Computers(computers, contents).apply { start(told.computer) }
        )
        runtimes[root.id] = runtime
        store.save(root)
        queue.send(root.id)
        val permits = parallelism?.let(::Semaphore)
        launch {
            for (id in queue) {
                permits?.acquire()
                runtimes.getValue(id).scope.launch { step(id) }.also { job ->
                    // released also when cancelled before it started
                    if (permits != null) job.invokeOnCompletion { permits.release() }
                }
            }
        }
        try {
            rested.await()
        } finally {
            queue.close()
            job.cancel()
            runtime.computers.close()
        }
    }

    /**
     * The [constitution] told to the cognizer, its placeholders filled: the computer types offered, and the [skills] of the cogitation,
     * never the documents of the ones it uses, perceived as phenomena, so that it stays the same, cached, whichever skills a cogitation uses.
     */
    private fun told(constitution: String, skills: List<String>): String = skillsListed(
        constitution.replace(COMPUTERS_PLACEHOLDER, computerTypes.joinToString { "`$it`" }),
        this.skills,
        skills
    )

    /** Unfolds the unfolding [id] by a single step of the harness, see [unfold]. */
    private suspend fun step(id: String) {
        val runtime = runtimes.getValue(id)
        runtime.mutex.withLock {
            var unfolding = checkNotNull(store.load(id)) { "No unfolding $id" }
            if (timeLimit != null && Clock.System.now() >= runtime.started + timeLimit) {
                impede(unfolding, runtime, "Time limit of $timeLimit passed")
                return
            }
            val spent = runtime.spent.get()
            if (tokenBudget != null && spent >= tokenBudget) {
                impede(unfolding, runtime, "Token budget of $tokenBudget spent: " +
                        "$spent token(s) inferred by this cogitation and the ones invoked in its tree")
                return
            }
            val cogitation = unfolding.cogitation
            logger.info { "[$id] Unfolding ${cogitation.enunciations.size} enunciation(s)" }
            val started = Clock.System.now()
            val metacognition = HostedMetacognition(
                unfolding = unfolding,
                parent = unfolding.parent?.takeUnless { unfolding.invocation?.independent == true }
            )
            val inferred = CopyOnWriteArrayList<Enunciation>()
            runtime.inferred = inferred
            val invoked = CopyOnWriteArrayList<Invocation>()
            // whether the intent of the step rests, see Agency.rest
            var rests = false
            // the computers of the tree, keeping what each intent invoked, to be dispatched once the step is settled
            val executor = object : ScriptExecutor by runtime.computers {
                override suspend fun execute(
                    intent: Phenomenon.Intent,
                    metacognition: Metacognition,
                    usedSkills: Set<String>,
                    skills: List<String>,
                    constitution: Constitution?,
                    repl: String?
                ): ExecutedIntent = runtime.computers.execute(intent, metacognition, usedSkills, skills, constitution, repl).also { executed ->
                        executed.invoked.forEach { runtime.intents[it.id] = intent.id }
                        invoked += executed.invoked
                        rests = executed.rests
                    }
            }
            val failure = try {
                val unfoldedCogitation = unfold(recordingCognizer(id, runtime), executor, metacognition, contents, skills) {
                    Allowance(tokens = tokenBudget, spentTokens = runtime.spent.get(), time = timeLimit, started = runtime.started)
                }
                // the response to an intent which invoked, and did not fail
                val response = unfoldedCogitation.enunciations.last()
                unfolding = unfolding.copy(
                    cogitation = unfoldedCogitation,
                    invoked = unfolding.invoked + invoked,
                    resting = rests && invoked.isNotEmpty() && response.respondsTo != null && response.phenomena.none { it is Impediment }
                )
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // e.g. an inference failing: the cogitation rests, telling why, rather than failing its whole tree
                "Harness failed to unfold the cogitation:\n${e.described()}"
            }
            logger.debug { "[$id] Unfolded in ${Clock.System.now() - started}" }
            val unfolded = unfolding.cogitation.enunciations.drop(cogitation.enunciations.size)
            val discarded = inferred.filter { inference ->
                unfolded.none { it.phenomena == inference.phenomena && it.inference == inference.inference }
            }
            if (discarded.isNotEmpty()) {
                logger.info { "[$id] Harness discarded ${discarded.size} inference(s)" }
            }
            if (failure != null) {
                impede(unfolding, runtime, failure, discarded)
            } else {
                settle(unfolding, runtime, discarded)
            }
        }
    }

    /**
     * Rests the cogitation of the [unfolding] on behalf of its failing step, enunciating the impediment,
     * its only output, as nothing the cogitation enunciated without resting is, recording the [discarded] inferences before it.
     */
    private suspend fun impede(
        unfolding: Unfolding,
        runtime: Runtime,
        reason: String,
        discarded: List<Enunciation> = emptyList()
    ) {
        logger.warn { "[${unfolding.id}] Resting cogitation with impediment: $reason" }
        val impediment = Enunciation(actant = host, phenomena = listOf(Phenomenon.Impediment(reason)), rests = true)
        val impeded = unfolding.copy(cogitation = unfolding.cogitation + impediment)
        store.save(impeded)
        runtime.recorder?.record(impeded.cogitation, discarded)
        rested(impeded, runtime, extra = impediment)
    }

    /**
     * Stores and records the [unfolding], preceded by the [discarded] inferences, then either dispatches
     * the invocations it awaits, responds to its invoker once it rests, or queues it for the next step.
     */
    private suspend fun settle(
        unfolding: Unfolding,
        runtime: Runtime,
        discarded: List<Enunciation>,
        forwarded: List<Enunciation>? = null
    ) {
        store.save(unfolding)
        runtime.recorder?.record(unfolding.cogitation, discarded)
        val cogitation = unfolding.cogitation
        when {
            unfolding.awaited.isNotEmpty() -> dispatch(unfolding, runtime)
            // its last enunciation rests it, or its intent did, once the cogitations it invoked rested, see Unfolding.resting
            forwarded != null || cogitation.enunciations.lastOrNull()?.rests == true -> rested(unfolding, runtime, extra = null, forwarded = forwarded.orEmpty())
            else -> {
                logger.info { "[${unfolding.id}] Unfolded to ${cogitation.enunciations.size} enunciation(s), queued for the next step" }
                runtime.queue.send(unfolding.id)
            }
        }
    }

    private fun dispatch(unfolding: Unfolding, runtime: Runtime) {
        val awaited = unfolding.awaited
        logger.info { "[${unfolding.id}] Awaiting ${awaited.size} invocation(s): ${awaited.joinToString { it.id }}" }
        awaited
            .filter { dispatched.add(it.id) }
            .forEach { invocation ->
                val invoked = Runtime(
                    recorder = runtime.recorder?.invoked(invocation.id, runtime.intents.getValue(invocation.id)),
                    job = SupervisorJob(runtime.job),
                    rested = runtime.rested,
                    queue = runtime.queue,
                    spent = runtime.spent,
                    started = runtime.started,
                    handler = CoroutineExceptionHandler { _, e -> runtime.rested.completeExceptionally(e) },
                    computers = runtime.computers
                )
                runtime.invoked += invoked
                fun notInvoked(reason: String) {
                    logger.warn { "[${unfolding.id}] Invocation ${invocation.id} not dispatched: $reason" }
                    invoked.scope.launch {
                        respond(unfolding.id, Enunciation(
                            actant = host,
                            respondsTo = invocation.id,
                            phenomena = listOf(Phenomenon.Impediment("$reason, so that the cogitation was not invoked.")),
                            invocation = invocation.name
                        ))
                    }
                }
                val computer = invocation.computer
                if (computer != null && computer.type !in computerTypes) {
                    notInvoked("No computer of the type ${computer.type} can be started, but of ${computerTypes.joinToString()}")
                    return@forEach
                }
                computer?.let(runtime.computers::start)
                // a cogitation gives the ones it invokes only skills it can use itself, the ones they use among them
                val skills = ((invocation.skills ?: unfolding.cogitation.skills) + invocation.use).distinct()
                // the skills it uses preceded by the ones they use, see Skill.uses, given to it along with them,
                // sorted by name, so that the invocations using the same skills perceive their documents the same, cached
                val use = this.skills.using(invocation.use.distinct().sorted())
                val ungranted = skills - unfolding.cogitation.skills.toSet()
                if (ungranted.isNotEmpty()) {
                    notInvoked("No skill ${ungranted.joinToString()} can be used by the invoking cogitation, " +
                            "only: ${unfolding.cogitation.skills.joinToString().ifEmpty { "none" }}")
                    return@forEach
                }
                logger.info { "[${unfolding.id}] Dispatching invocation ${invocation.id}" }
                invoked.scope.launch {
                    val child = store.load(invocation.id) ?: run {
                        val [constitution, template] = try {
                            constitutionOf(invocation, unfolding, (skills + use).distinct())
                        } catch (e: IllegalArgumentException) {
                            notInvoked(e.message!!)
                            return@launch
                        }
                        Unfolding(
                            id = invocation.id,
                            cogitation = Cogitation(
                                constitution = constitution,
                                // an independent cogitation perceives itself as a root, see Agency.invoke,
                                // the documents of the skills it uses leading its prompt, rather than told in its constitution,
                                // a prefix shared by the invocations using the same skills, see Perceived.Text.shared
                                enunciations = listOf(Enunciation(
                                    actant = Actant.SELF,
                                    id = invocation.id,
                                    phenomena = use.mapNotNull { name ->
                                        this@HarnessHost.skills.find { it.name == name }?.let { contents.skill(name, it.document) }
                                    } + contents.text(invocation.prompt)
                                )),
                                depth = if (invocation.independent) 0 else unfolding.cogitation.depth + 1,
                                computer = computer ?: unfolding.cogitation.computer,
                                // the first REPL of a new computer, unless another one is named
                                repl = invocation.repl ?: if (computer != null) "default" else unfolding.cogitation.repl,
                                skills = (skills + use).distinct(),
                                usedSkills = use
                            ),
                            template = template,
                            parent = unfolding.id,
                            invocation = invocation
                        ).also { store.save(it) }
                    }
                    runtimes[child.id] = invoked
                    invoked.queue.send(child.id)
                }
            }
    }

    /**
     * The constitution of the cogitation the [invocation] of the [unfolding] invokes, kept by the [constitutions], and its template, if any, see [Unfolding.template]:
     * when the invocation tells none, the one of the invoking cogitation, its template filled in with the [skills] of the invoked one,
     * a constitution of the host altering it when they are listed otherwise, see [hostConstitution],
     * or else the one kept of the same id, or a new one, both told as they are,
     * the model altering it being the one of the inference of the intent invoking it, see [Inference.constitution].
     *
     * @throws IllegalArgumentException when a new one tells no reason, or alters one which is not kept.
     */
    private suspend fun constitutionOf(
        invocation: Invocation,
        unfolding: Unfolding,
        skills: List<String>
    ): Pair<Constitution, String?> {
        val inherited = unfolding.cogitation.constitution
        // the one of the invoker, also when given, is inherited, the skills it lists told anew
        val given = invocation.constitution?.takeUnless { it.id == inherited.id }
        if (given == null) {
            val template = unfolding.template ?: return inherited to null
            val text = told(template, skills)
            if (text == inherited.text) return inherited to template
            val reason = "Listed the skills of the invoked cogitation: ${skills.joinToString().ifEmpty { "none" }}"
            return hostConstitution(text, inherited.model, inherited, reason) to template
        }
        constitutions.load(given.id)?.let { return it to null }
        require(!given.reason.isNullOrBlank()) {
            "The constitution ${given.id} is not kept by the host, and tells no reason for it, see Constitution.altered"
        }
        val alters = given.alters
        require(alters == null || constitutions.load(alters) != null) {
            "The constitution $alters, which the constitution ${given.id} alters, is not kept by the host"
        }
        return constitutions.keep(given.copy(created = Clock.System.now())).also {
            logger.info { "[${unfolding.id}] Kept constitution ${it.id} of invocation ${invocation.id}, altering ${it.alters}" }
        } to null
    }

    /**
     * The constitution of the host of the [text] meant for the [model]: the one kept of the same text,
     * or else a new one altering the [former] one, if any, for the [reason].
     */
    private suspend fun hostConstitution(text: String, model: String, former: Constitution?, reason: String): Constitution =
        constitutions.constitutions(model).lastOrNull { it.text == text }
            ?: constitutions.keep(Constitution(text, model, alters = former?.id, reason = former?.let { reason })).also {
                logger.info { "Kept constitution ${it.id} of the host, meant for $model, altering ${it.alters}: ${it.reason}" }
            }

    /**
     * Delivers the output of the rested [unfolding] to its invoker, see [Cogitation.output],
     * or, when the host impeded it, only the phenomena of the [extra] enunciation telling why,
     * followed by the [forwarded] outcomes of the cogitations its resting intent invoked, see [Unfolding.resting],
     * each named by the path of its invocation from the one of the unfolding, e.g. `middle/leaf`, see [Enunciation.invocation],
     * a root resting with their phenomena following its output.
     */
    private suspend fun rested(unfolding: Unfolding, runtime: Runtime, extra: Enunciation?, forwarded: List<Enunciation> = emptyList()) {
        // impeded by the host, the cogitation did not rest itself, so that nothing it enunciated is its output
        val enunciations = extra?.let(::listOf) ?: unfolding.cogitation.outputEnunciations
        val output = extra?.phenomena ?: unfolding.cogitation.output
        logger.info {
            "[${unfolding.id}] Rested after ${Clock.System.now() - unfolding.initiated}, " +
                    "${unfolding.cogitation.enunciations.size} enunciation(s), output: ${output.kinds()}"
        }
        runtime.invoked.forEach { it.job.cancel() }
        val parent = unfolding.parent
        val invocation = unfolding.invocation
        // the computer started for it, reached by no other cogitation, stopped before its invoker unfolds further
        invocation?.computer?.let { computer ->
            logger.info { "[${unfolding.id}] Stopping computer ${computer.id} of type ${computer.type}" }
            runtime.computers.stop(computer)
        }
        val now = Clock.System.now()
        if (parent == null || invocation == null) {
            runtime.rested.complete(Enunciation(
                actant = Actant.SELF,
                initiated = enunciations.firstOrNull()?.initiated ?: now,
                finalized = now,
                phenomena = output + forwarded.flatMap { it.phenomena }.filter { it !is Monologue },
                rests = true
            ))
            return
        }
        respond(parent, Enunciation(
            actant = Actant.SELF,
            initiated = unfolding.initiated,
            finalized = now,
            respondsTo = invocation.id,
            phenomena = output,
            invocation = invocation.name
        ), forwarded.map { it.copy(respondsTo = invocation.id, invocation = "${invocation.name}/${it.invocation}") })
    }

    /**
     * Keeps the [response] to an invocation of the unfolding [id] among its [Unfolding.outcomes],
     * until it awaits no more invocations: then all of them are appended to its cogitation, in the order of their invocations,
     * and it is queued for the next step, so that its cognizer decides what follows from them,
     * unless its intent rests, none of them impeded, see [Unfolding.resting]: then it rests, forwarding them to its invoker, see [rested].
     * The [forwarded] outcomes of the cogitations invoked by the responding one follow its [response].
     */
    private suspend fun respond(id: String, response: Enunciation, forwarded: List<Enunciation> = emptyList()) {
        val runtime = runtimes.getValue(id)
        runtime.mutex.withLock {
            var unfolding = checkNotNull(store.load(id)) { "No unfolding $id" }
            // delivered again, e.g. when retried
            if ((unfolding.cogitation.enunciations + unfolding.outcomes).any { it.id == response.id }) {
                logger.info { "[$id] Response to invocation ${response.respondsTo} already delivered" }
                return
            }
            unfolding = unfolding.copy(outcomes = buildList {
                addAll(unfolding.outcomes)
                add(response)
                addAll(forwarded)
            })
            val awaited = unfolding.awaited
            logger.info { "[$id] Response to invocation ${response.respondsTo} delivered, ${awaited.size} still awaited" }
            var forwarded: List<Enunciation>? = null
            if (awaited.isEmpty()) {
                val order = unfolding.invoked.map { it.id }
                // sorted stably, the outcomes a cogitation forwarded following its own
                val outcomes = unfolding.outcomes.sortedBy { order.indexOf(it.respondsTo) }
                if (unfolding.resting && outcomes.all { outcome -> outcome.phenomena.none { it is Impediment } }) forwarded = outcomes
                unfolding = unfolding.copy(
                    cogitation = outcomes.fold(unfolding.cogitation, Cogitation::plus),
                    outcomes = emptyList(),
                    resting = false
                )
            }
            if (forwarded != null) {
                logger.info { "[$id] Resting, as its intent rests, with the outcomes of its ${forwarded.size} invocation(s)" }
                val resting = unfolding
                // in its own scope, as resting cancels the ones of the cogitations it invoked, the responding one among them
                runtime.scope.launch { settle(resting, runtime, discarded = emptyList(), forwarded = forwarded) }
                return
            }
            store.save(unfolding)
            if (awaited.isEmpty()) {
                runtime.queue.send(id)
            }
        }
    }

    /**
     * The [cognizer] recording and logging each inference of the unfolding [id],
     * collecting them as the enunciations [Runtime.inferred] by the current step of the harness,
     * to tell the ones the harness discards.
     */
    private fun recordingCognizer(
        id: String,
        runtime: Runtime
    ) = Cognizer { cogitation ->
        runtime.recorder?.record(cogitation)
        logger.info { "[$id] Inferring from ${cogitation.enunciations.size} enunciation(s)" }
        val initiated = Clock.System.now()
        try {
            cognizer.cognize(cogitation)
        } catch (e: Exception) {
            logger.warn(e) { "[$id] Inference failed after ${Clock.System.now() - initiated}" }
            throw e
        }.also { (phenomena, inference) ->
            inference?.let { runtime.spent.addAndGet(it.total) }
            runtime.inferred += Enunciation(
                actant = Actant.SELF,
                initiated = initiated,
                finalized = Clock.System.now(),
                phenomena = phenomena,
                // stamped as the harness stamps it, so that an enunciated inference is told apart from a discarded one
                inference = inference?.copy(constitution = cogitation.constitution.id)
            )
            logger.info {
                "[$id] Inferred in ${Clock.System.now() - initiated}: ${phenomena.kinds()}" +
                        (inference?.let { ", by ${it.model} of ${it.provider}: ${it.tokensDescription()}${it.stopDescription()}" } ?: "")
            }
        }
    }

    /**
     * [Metacognition] of a single step of the harness unfolding the [unfolding]:
     * telling its cogitation, and the ones from the root to the [parent], loaded only when asked for,
     * and the content of their phenomena, kept by the [contents] of the host.
     */
    private inner class HostedMetacognition(
        private val unfolding: Unfolding,
        private val parent: String?
    ) : Metacognition {

        override suspend fun cogitation(): Cogitation = unfolding.cogitation

        override suspend fun ancestorCogitations(): List<Cogitation> = buildList {
            var id = parent
            while (id != null) {
                val ancestor = store.load(id) ?: break
                add(ancestor.cogitation)
                id = ancestor.parent?.takeUnless { ancestor.invocation?.independent == true }
            }
            reverse()
        }

        override suspend fun constitutions(model: String?): List<Constitution> = constitutions.constitutions(model)

        override suspend fun readText(phenomenon: Phenomenon, vararg lines: IntRange): String =
            contents.readText(phenomenon, lines.toList())

        override suspend fun readBytes(phenomenon: Phenomenon): ByteArray = contents.readBytes(phenomenon)

    }

}
/** This exception and its causes, each by its class and message, e.g. of an inference failing, as the stack tells nothing to a cognizer. */
private fun Throwable.described(): String =
    generateSequence(this) { it.cause }.take(5).joinToString("\nCaused by: ") { it.toString() }

/** The kinds of these phenomena, e.g. `[monologue, intent]`. */
private fun List<Phenomenon>.kinds(): String = joinToString(prefix = "[", postfix = "]") { it.kind }
