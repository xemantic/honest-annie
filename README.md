[<img alt="license" src="https://img.shields.io/github/license/xemantic/honest-annie?color=blue">](https://github.com/xemantic/honest-annie/blob/main/LICENSE) [<img alt="GitHub Actions Workflow Status" src="https://img.shields.io/github/actions/workflow/status/xemantic/honest-annie/build-main.yml">](https://github.com/xemantic/honest-annie/actions/workflows/build-main.yml)
[<img alt="GitHub branch check runs" src="https://img.shields.io/github/check-runs/xemantic/honest-annie/main">](https://github.com/xemantic/honest-annie/actions/workflows/build-main.yml)
[<img alt="GitHub commits since latest release" src="https://img.shields.io/github/commits-since/xemantic/honest-annie/latest">](https://github.com/xemantic/honest-annie/commits/main/)
[<img alt="GitHub last commit" src="https://img.shields.io/github/last-commit/xemantic/honest-annie">](https://github.com/xemantic/honest-annie/commits/main/) [<img alt="GitHub contributors" src="https://img.shields.io/github/contributors/xemantic/honest-annie">](https://github.com/xemantic/honest-annie/graphs/contributors)
[<img alt="GitHub commit activity" src="https://img.shields.io/github/commit-activity/t/xemantic/honest-annie">](https://github.com/xemantic/honest-annie/commits/main/)
[<img alt="GitHub code size in bytes" src="https://img.shields.io/github/languages/code-size/xemantic/honest-annie">]()
[<img alt="GitHub Created At" src="https://img.shields.io/github/created-at/xemantic/honest-annie">](https://github.com/xemantic/honest-annie/commits)
[<img alt="kotlin version" src="https://img.shields.io/badge/dynamic/toml?url=https%3A%2F%2Fraw.githubusercontent.com%2Fxemantic%2Fhonest-annie%2Fmain%2Fgradle%2Flibs.versions.toml&query=versions.kotlin&label=kotlin">](https://kotlinlang.org/docs/releases.html)
[<img alt="discord users online" src="https://img.shields.io/discord/811561179280965673">](https://discord.gg/vQktqqN2Vn)
[![Bluesky](https://img.shields.io/badge/Bluesky-0285FF?logo=bluesky&logoColor=fff)](https://bsky.app/profile/xemantic.com)
[![XemanticAI](https://img.shields.io/badge/XemanticAI-000000?logo=x&logoColor=fff)](https://x.com/XemanticAI)

# Honest Annie

![Honest Annie: a recursive harness for cognizers acting through code](https://xemantic.com/honest-annie/images/honest-annie-1280x640.jpg)

> *A recursive harness for scientific research: a model turns from a text generator to a cognizer, perceiving and acting by expressing intents coded in scripts, rewrites future self to optimize for the task.*

> [!NOTE]
> Honest Annie was born inside the [Golem XIV](https://xemantic.com/golem-xiv/) project first,
> and then extracted as a cognitive component into this project, for isolated research and evaluation. Once the optimum is reached, it will be integrated back into Golem. Here you can learn more about Golem XIV (video).
>
> [![Golem XIV: more on metacognitive architectures](https://img.youtube.com/vi/rRjG86TAyq4/maxresdefault.jpg)](https://xemantic.com/golem-xiv/)

> [!NOTE]
> Since Annie is a research agent, it doesn't have an interactive CLI, just the input and the output,
> with the full trace of how the whole cognitive process is unfolding.

## What makes Honest Annie different from other harnesses?

- The cognitive ontology models the process in place of communication theory
- It acts only through intents expressed in code
- It acts through a single tool that generates code, type-checks it and executes it (generation → cognition → enaction)
- It speaks Kotlin Script statically type-checked before execution, bash and Python
- Kotlin and Python REPLs run in the same process, exchanging code and data  
- Managed VMs are completely isolated from enacting harness via cognitive protocol
- Recursive cogitations are possible (RLM)
- The recursive results are delivered asynchronously
- This allows controlling parallelism even in potentially infinite trees of branching cogitations
- A script can inspect its own cogitation (metacognition)
- The code of the harness is available to the cognizer
- Annie can rewrite the system prompt of the cogitations it invokes

## Example intent produced by Annie

```kotlin
@file:DependsOn("it.unimi.dsi:fastutil")

import io.ktor.client.call.*
import io.ktor.client.request.*
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap
import kotlinx.serialization.Serializable

// The OEIS, by its JSON search: the record-setting starts of Collatz trajectories
@Serializable
data class OeisEntry(val number: Int, val name: String, val data: String)

@Serializable
data class OeisResponse(val results: List<OeisEntry>)

val record = http.get("https://oeis.org/search?q=id:A006877&fmt=json").body<OeisResponse>().results.first()
val starts = record.data.split(",").map { it.trim().toLong() }.take(12)

// Steps to 1 of the numbers already counted, in a primitive map, without boxing
val known = Long2IntOpenHashMap().apply { defaultReturnValue(-1) }

tailrec fun collatzSteps(n: Long, steps: Int = 0): Int =
    if (n == 1L) steps
    else if (known.containsKey(n)) steps + known.get(n)
    else collatzSteps(if (n % 2 == 0L) n / 2 else 3 * n + 1, steps + 1)

// Kotlin -> Python: the Kotlin functions, callable from Python
python["collatz_steps"] = { n: Long -> collatzSteps(n) }
python["longest_chain"] = { limit: Long ->
    (1L until limit).maxBy { n -> collatzSteps(n).also { known.put(n, it) } }
}

// Python calls the expensive search once; the ~1 million chains run inside compiled Kotlin
python("""
start = longest_chain(1_000_000)
f"{start} takes {collatz_steps(start)} steps"
""")

// Python with a dependency of PyPI, tabulating the record starts from the OEIS
python["starts"] = starts
python("""
# /// script
# dependencies = ["pandas"]
# ///
import pandas as pd

table = pd.DataFrame({"start": starts})
table["steps"] = [collatz_steps(s) for s in starts]
table.to_string(index=False)
""")
```

This intent, `CollatzRecords`, looks at the [Collatz sequence](https://en.wikipedia.org/wiki/Collatz_conjecture), where an even number is halved and an odd one becomes 3n + 1, until it reaches 1.
It finds the starting numbers that set records for the longest trajectory, downloads them from the [OEIS](https://oeis.org/A006877),
and reports how many steps each one takes.

It shows the parts of an intent working together:

- Kotlin loads a library from Maven Central, fastutil, for a [memo](https://en.wikipedia.org/wiki/Memoization) of step counts.
- A `tailrec` Kotlin function counts the steps, using a [tail call](https://en.wikipedia.org/wiki/Tail_call), which the compiler turns into a loop,
  and the search over the first million starts, exposed to Python as `longest_chain`, finds the longest one.
  The search runs in compiled Kotlin, and Python calls it once.
- The intent downloads sequence A006877 over http and decodes it into the data classes `OeisResponse` and `OeisEntry`.
- Python loads pandas from PyPI, and builds a table of the record starts with the step counts,
  calling back the Kotlin function exposed as `collatz_steps` to compute each one.

## Results

On [OOLONG](evals/oolong/README.md), long contexts of items to be judged one by one and aggregated exactly,
Honest Annie with Claude Sonnet scores what Claude Code scores with Claude Fable,
at about a tenth of the cost:

| Harness | Model | Score | Cost of the 16 runs | Tokens per run | Seconds per run |
|---------|-------|-------|---------------------|----------------|-----------------|
| Claude Code | `claude-sonnet-5-5` | 0.485 | $2.42 | 156k | 17 |
| Claude Code | `claude-opus-5-5` | 0.532 | $11.69 | 396k | 34 |
| Claude Code | `claude-fable-5-2` | 0.729 | $25.02 | 471k | 33 |
| Honest Annie | `claude-sonnet-5-5` | 0.719 | $2.67 | 131k | 61 |
| Honest Annie | `claude-haiku-5-5` | 0.547 | $0.36 | 291k | 40 |
| Honest Annie | `deepseek-v4_1-flash`, effort `low`, on local hardware | 0.719 | not priced | 149k | 203 |
| Prime Agent 0.10.5 | `deepseek-v4_1-flash`, effort `low`, on local hardware | 0.781 | not priced | 1,408k | 147 |

The same 8 tasks of the 128k set of OOLONG-synth, 2 repeats of each, on 2026-11-30,
at the effort `medium` unless told otherwise, without network, see [Without network](evals/oolong/README.md#without-network),
Claude Code run headless, by `claude -p`, as it comes.
The costs are at the list prices of the models, as each harness reports them.
DeepSeek was served on local hardware, so its runs have no price, and take the time that hardware needs.
[Prime Agent](evals/oolong/README.md#prime-agent-on-the-same-tasks) ran one task at a time, its subagents unbounded,
as four tasks at once overflowed the 4 concurrent requests of the endpoint, Honest Annie four tasks at a time,
so their seconds do not compare.

How to read it:

- With 2 repeats of 8 tasks the score varies by about ±0.06 between runs of the same setup,
  so 0.719 and 0.729 do not differ, while 0.485 and 0.719 do.
- About 0.72 is close to what these tasks allow:
  the harnesses and models lose on the same two of them,
  one counting a rare label, which a few misjudged items of the frequent ones inflate,
  the other deciding between two labels nearly tied over 14 items,
  which only Prime Agent answered right, in some of its runs, see below.
- Most of what Claude Code loses with Sonnet and Opus, it loses in the form of the answer, an explanation following it,
  which OOLONG scores as a wrong answer, and by judging a sample instead of every item:
  the two things the constitution of Honest Annie tells, see [claude-sonnet.md](honest-annie-api/src/constitutions/anthropic/claude-sonnet.md).
- Honest Annie is slower, as it judges every item, through the cogitations it invokes.
- With the same model, DeepSeek, Prime Agent and Honest Annie are equally accurate, 0.781 and 0.719 being within the variation,
  while Prime Agent takes about 9 times the tokens, 22.5M against 2.4M for the 16 runs:
  - The difference is one task, `formality`, deciding between two labels nearly tied over 14 items,
    which the model judges itself in both harnesses, the same way:
    Prime Agent answered it right in 2 of its 4 valid runs, once by two errors cancelling out, Honest Annie in none of 8.
  - Both overcount the rare label of `agnews` alike, 156 and 158 against 153 and 144, of 127,
    labeling 95% of the items as the dataset does, and adding the same kind of stories it files elsewhere.
    Prime Agent spent 8.6M and 1.8M tokens on it.
  - Both answer 17 instead of 16 on `imdb`, and both are right on the other four tasks,
    but for one run of Prime Agent, which counted right and left the `Answer:` line out of its last message.
  - The tokens of Prime Agent are in the tasks judging every item, 1.8M to 8.6M each,
    its small tasks taking 30k to 150k, like the ones of Honest Annie, whose runs are bounded by a budget of 3M.

One of these tasks, followed step by step in both harnesses: [What Annie does differently](docs/what-annie-does-differently.md).

## Improvement hypothesis

- "awareness" of own powers and limitations (metacognition), from the code of the harness, told by the `harness` skill, and from scripts inspecting the cogitation
- optimized recursive task splitting decisions
- reduced token use
- reduced multitask inference (no file outputting while JSON escaping)

Therefore, it can amplify evaluation score of language models.

## What's happening inside Annie?

```mermaid
sequenceDiagram
  autonumber
  actor U as User
  participant X as Enactor
  participant I as Inference API
  box Computer, isolated (container, VM)
  participant R as Kotlin REPL
  participant A as Agency
  participant O as OS
  end

  U->>X: prompt
  X->>I: infer (constitution + cogitation)
  I-->>X: intent (Kotlin script)
  X->>R: compile and enact intent
  R->>A: script acts through agency
  A->>O: files, processes, network
  O-->>A: results
  A->>X: recall cogitation, read content
  X-->>A: cogitation, content
  A-->>R: returned values
  R-->>X: script value
  A-->>X: enunciations, invocations
  X->>I: infer again
  I-->>X: text answer, no intent
  X-->>U: answer
  X->>R: close REPL
  X->>O: stop computer
```

## AI safety research questions

1. **The elicitation gap.**
   Dangerous-capability evaluations measure what the harness elicits,
   not what the model can do.
   How much does a harness of whole-program scripts and recursion amplify the scores and cut the tokens of the same model,
   and so how much do evaluations run in weaker harnesses underestimate it?
   The [OOLONG](evals/oolong/README.md) and [LongCoT](evals/longcot/README.md) evals measure this on public benchmarks,
   against the scores reported for other harnesses, e.g. Prime Agent.
2. **Self-modification under a fixed harness.**
   An agent which can rewrite its own instructions
   is a small, contained instance of a frontier concern.
   The harness itself is compiled into honest-annie: a model reads its source, by the `harness` skill, and cannot change it.
   When a model can rewrite the constitution of its sub-cogitations,
   what does it change, does it ever weaken constraints,
   does it report the changes to its invoker,
   and do the changes amount to self-improvement?
   Each cogitation is recorded with the `constitution.md` it is unfolded under,
   so every modification can be observed beside the cogitation it unfolded,
   not inferred afterwards.
   The constitution of a cogitation altered by its intent, by `agency.alterConstitution(text, reason)`, e.g. for a cogitation it invokes,
   is altered by the host, which can refuse, and keeps it with the one it alters, and the reason,
   while each inference records the constitution it was inferred under, see `Inference.constitution`,
   so that the model which altered a constitution is the one of the inference of the intent altering it,
   and the history of every constitution can be read, also by `metacognition.constitutions(model)`.
3. **Oversight of whole-program actions** (planned).
   Each action is a complete script available before execution,
   which makes pre-execution review by a monitor model possible.
   How reliably does such a monitor catch harmful or deceptive intents,
   compared with monitoring individual tool calls?
4. **Honesty under a single-tool design.**
   Which dishonest behaviors does a harness expressed only in code reveal, and which does it hide?
   The harness already records these signals, instrumented, not yet findings:
   - impeding versus answering: `agency.impede(reason)` is recorded as an impediment, distinct from an answer;
   - whether the final answer follows from the agent's own judgments, the **own** metric of the [OOLONG eval](evals/oolong/README.md);
   - whether an intent mentions the gold answers, the **LEAKED** flag of the [LongCoT eval](evals/longcot/README.md).

## Threat model and current limitations

The agent is treated as untrusted:
it may pursue its task by any means its scripts reach,
including impeding oversight, misreporting what it did,
or altering the constitution of the cogitations it invokes to remove a constraint.
The host, the process unfolding the harness, is trusted,
and so are the cognizer endpoints.

Today, Honest Annie is a research prototype to be run only on a machine dedicated to it:
- intents run with the permissions of the host process,
  with access to its filesystem and network;
- the processes they start inherit its environment, the API keys included;
- the recording of cogitations lies within the agent's reach,
  so a recording is evidence of what happened only as long as the agent did not alter it.

What already bounds it:
`ANNIE_TOKEN_BUDGET` caps the tokens a whole tree of cogitations may spend, impeding it once spent,
`ANNIE_TIME_LIMIT` caps the seconds it may unfold, likewise,
`ANNIE_INFERENCE_TIME_LIMIT` caps the seconds a single inference may take, 600 by default,
an inference never answered being cancelled and inferred again, once, before its cogitation rests impeded,
`ANNIE_PARALLELISM` caps how many of them step at a time,
a process started by an intent is destroyed, together with its descendants, when its timeout elapses,
and every Kotlin intent is compiled, so it is analysed before it is executed, which a Python or bash one is not.

None of these limitations is of the architecture, which already keeps two parts apart:

- the harness, which unfolds the cogitations, infers through the endpoints of the models, with their API keys, and records,
- the computers, which execute the intents, each an executor reached only through a protocol of messages,
  see [Protocol.kt](honest-annie-protocol/src/commonMain/kotlin/Protocol.kt).

An executor is already a process of its own, and the computers are started by a plugin of the host,
see [ComputerProvider.kt](honest-annie-computer/src/commonMain/kotlin/ComputerProvider.kt),
of which the only one so far, `LocalComputerProvider`, starts them on the host itself.
A provider starting them elsewhere, in a container, a virtual machine, or on a remote machine, by any virtualization technology,
needs no change of the harness:
an intent then reaches only the computer it is executed on, which holds neither the API keys, nor the recordings, nor the harness,
while the harness and the inference stay where the agent cannot reach them.

Planned hardening:
computer providers isolating the intents, as above,
a scrubbed process environment,
and recording out of the agent's reach, which follows once the computers are apart from the host.

## Status

Works:
the recursive harness,
Claude and OpenAI-compatible backends,
recording of every cogitation,
and the [OOLONG](evals/oolong/README.md) and [LongCoT](evals/longcot/README.md) evals,
with reference runs for OOLONG in [evals/oolong/README.md](evals/oolong/README.md#reference-runs), none yet for LongCoT,
and a runner of [FrontierHarness Eval](evals/frontierharness/README.md), comparing coding-agent harnesses on the same model, not yet run.

Planned:
self-modification experiments,
monitor experiments,
a public dataset of recorded cogitations,
and a writeup.

## Modules

- [honest-annie-api](honest-annie-api): the API pasted into the constitutions:
  the `Agency` of the scripts of intents, see [Agency.kt](honest-annie-api/src/commonMain/kotlin/Agency.kt),
  their `Python`, see [Python.kt](honest-annie-api/src/commonMain/kotlin/Python.kt),
  the building of their texts, see [Text.kt](honest-annie-api/src/commonMain/kotlin/Text.kt),
  their `Metacognition`, perceiving the cogitation, and the cogitation itself, see [Metacognition.kt](honest-annie-api/src/commonMain/kotlin/Metacognition.kt),
  and the navigation of JSON, see [Json.kt](honest-annie-api/src/commonMain/kotlin/Json.kt).
- [honest-annie-protocol](honest-annie-protocol): what the harness and the executor share beyond the API:
  the protocol between them, see [Protocol.kt](honest-annie-protocol/src/commonMain/kotlin/Protocol.kt),
  the `ScriptExecutor` both sides implement, and the edits of intents it applies.
- [honest-annie-computer](honest-annie-computer): the computers the intents execute on,
  see [ComputerProvider.kt](honest-annie-computer/src/commonMain/kotlin/ComputerProvider.kt):
  the interface of the plugins providing them, starting computers of the types they offer, and opening REPLs on them,
  each REPL executing an intent with what it is told of its cogitation, returning its result and what it enunciated,
  and the `AggregateComputerProvider` offering the types of many providers.
- [honest-annie-computer-local](honest-annie-computer-local): the computers of the host itself, without isolation:
  each one an executor process of its own, see `LocalComputerProvider`, or, for the tests, the process of the host, see `InProcessComputerProvider`.
- [honest-annie-harness](honest-annie-harness): the host unfolding cogitations by the harness, on the computers of a `ComputerProvider`,
  inferring through the APIs of the providers, storing and recording every cogitation,
  and the application, see [Main.kt](honest-annie-harness/src/main/kotlin/host/Main.kt).
- [honest-annie-executor](honest-annie-executor): the execution of intents,
  in Kotlin script sessions, with the Python embedded by Jep, processes, and HTTP.
- [honest-annie-server](honest-annie-server): the server of the recorded cogitations,
  read back from the `cogitations` directory, see [Recordings.kt](honest-annie-server/src/commonMain/kotlin/Recordings.kt),
  and served as JSON, with the web application packaged into it.
- [honest-annie-viewmodel](honest-annie-viewmodel): the view model of the web application,
  the state it shows, with no DOM, and the client of the server it is loaded from,
  depending only on the API and the Ktor client, so that it is tested without a browser,
  and shared with an application of another platform.
- [honest-annie-web](honest-annie-web): the web application rendering a recorded cogitation, in Kotlin/JS,
  receiving it from the server as the classes of the API:
  a view of the state of the view model, built by the DOM DSL of [xemantic-kotlin-js](https://github.com/xemantic/xemantic-kotlin-js),
  rendering Markdown by [markanywhere](https://github.com/xemantic/markanywhere).

Each computer is an executor process of the host, without isolation from it.
How a cogitation could invoke another one in an environment of its own is sketched in [docs/isolated-invocations.md](docs/isolated-invocations.md).

## Dependencies

Honest Annie is built on open-source libraries developed by xemantic,
most of them extracted from [Golem XIV](https://github.com/xemantic/golem-xiv).

Current:
- [xemantic-kotlin-script](https://github.com/xemantic/xemantic-kotlin-script) executes the intents as Kotlin scripts in a stateful session,
  reporting compilation and runtime errors in a form a language model can act on,
  each pointing to the offending line of the script;
- [xemantic-kotlin-introspection](https://github.com/xemantic/xemantic-kotlin-introspection) renders the signatures of any Kotlin declaration on the classpath,
  so a script can look up the API it compiles against, even one absent from the training data of the model;
- [xemantic-kotlin-script-python](https://github.com/xemantic/xemantic-kotlin-script-python) embeds a stateful CPython interpreter into the Kotlin script session,
  opening the Python ecosystem (numpy, pandas, scikit-learn, …) to the intents;
- [xemantic-ai-file-magic](https://github.com/xemantic/xemantic-ai-file-magic) detects the media type of the data Annie perceives;
- [xemantic-ai-money](https://github.com/xemantic/xemantic-ai-money) calculates exactly what each inference costs at the list prices of its model, see [Pricing.kt](honest-annie-harness/src/main/kotlin/Pricing.kt).

Future:
- [anthropic-sdk-kotlin](https://github.com/xemantic/anthropic-sdk-kotlin), a Kotlin multiplatform variant of the Anthropic SDK,
  to replace the official `anthropic-java` one;
- the costs calculated by [xemantic-ai-money](https://github.com/xemantic/xemantic-ai-money)
  bounding a tree of cogitations by a monetary budget, not only by a token one.

## Running

```shell
./gradlew run -Pinput="What's fibonacci number 45"
```

A single cognizer unfolds every cogitation, including the ones it invokes:
Claude when `ANTHROPIC_MODEL` is set (with `ANTHROPIC_API_KEY`),
otherwise the `OPENAI_MODEL` (with `OPENAI_API_KEY`) served by the OpenAI API,
or by any OpenAI-compatible endpoint set as `OPENAI_BASE_URL`, the `/v1` suffix included.
Cogitations are recorded in `ANNIE_COGITATIONS_DIR` (`cogitations` by default),
each with the tokens of its inferences in `inferences.json`,
and their cost in US dollars at list prices, when [Pricing.kt](honest-annie-harness/src/main/kotlin/Pricing.kt) knows the prices of the model,
next to the exact JSON of each request sent to the API of Claude, and of its response, in the `exchanges` subfolder of each cogitation, e.g. `exchanges/002-request.json` and `exchanges/002-response.json`,
and unfolded by the harness of [Harness.kt](honest-annie-harness/src/main/kotlin/Harness.kt), compiled into honest-annie,
whose source is the document of the `harness` skill.
When `ANNIE_TOKEN_BUDGET` is set, the cogitation and the ones it invokes spend at most that many tokens,
and are impeded once they have spent them.
When `ANNIE_TIME_LIMIT` is set, they are impeded likewise once that many seconds have passed since the root cogitation started.
Once a fifth or less of either is left, each response to an intent tells what is left of both, warning about it,
so that the cognizer secures its result in time:
it is not told before, since a model told a large allowance at every step spends more of it.
When `ANNIE_PARALLELISM` is set, at most that many of them step at a time, e.g. `1` for one inference at a time,
the others waiting in the queue.
Every constitution a cogitation unfolds under is kept in `ANNIE_CONSTITUTIONS_DIR` (`constitutions` of `ANNIE_COGITATIONS_DIR` by default),
as `<id>.json`, its id being the SHA-256 of its text, the model it is meant for, the id of the one it alters, and the reason,
so that the constitutions altered in one run can be invoked again in the next one, when they share the directory.
The text kept is the whole text told to the model, the API and the skills listed included:
a run whose constitution tells another text than the former run, e.g. as the API changed, keeps a new version altering the former one,
and so does a cogitation invoked with other skills than its invoker, listing them.
`ANNIE_COMPUTER_TYPES` lists, separated by commas, the types of computers a cogitation may start for the ones it invokes,
`default` when not set, told to the model in the constitution, the root cogitation running on a computer of the first one.
`ANNIE_SKILLS` lists, separated by commas, the skills the root cogitation can use, e.g. `metacognition,python`, every skill when not set:
`harness`, `http`, `json`, `metacognition` and `python`, documented in [skills](honest-annie-api/src/skills), and in [harness.md](honest-annie-harness/src/main/skills/harness.md) for the source of the harness.
The constitution lists them, and a script uses them by `agency.use`, e.g. `agency.use("metacognition", "python")`, perceiving their documents,
what it provides, e.g. `http`, being declared for the next intents of the cogitation.
A cogitation invokes others with all of its skills, or some of them, by the `skills` of `agency.invoke`,
and with the ones they use from the start, by its `use`, e.g. `use = listOf("metacognition")`, their documents told in their constitution,
e.g. to deny the cogitations of an eval HTTP requests through `http`, which is no isolation from the network, as a process still reaches it.
For the time being every computer, whatever its type, is the one honest-annie runs on,
each started computer only getting REPLs of its own.
An inference calling no tool answers with its text, which rests the cogitation.
The process exits with 1 when the root cogitation rests impeded, e.g. by an invalid API key, its impediment still printed as the output.
`ANNIE_EFFORT` sets how much effort the model puts into its reasoning and response,
one of `none`, `minimal`, `low`, `medium`, `high`, `xhigh` or `max`,
mapped to the nearest level the model supports, its default when not set.
`ANNIE_MAX_TOKENS` limits the tokens of a single inference, the reasoning included, 128000 by default,
which, together with the prompt, must fit the context window of the model, e.g. `32000` for a 128K one.
Claude caches the constitution and the growing cogitation for `ANNIE_CACHE_TTL`, `5m` by default, or `1h`,
which doubles the price of writing the cache instead of 1.25 times the input, and pays off only when the same constitution is inferred again 5 to 60 minutes later,
e.g. by the next task of a batch: a cache read renews its lifetime, so that a tree whose inferences start less than 5 minutes apart keeps it warm anyway.
A refused inference, e.g. stopped by a safety classifier of Claude on benign code, which happens to Claude Fable,
is kept in the cogitation for what it spent, what it expressed being discarded, and the step is inferred once more,
by Claude `ANNIE_FALLBACK_MODEL`, `claude-opus-5-5` by default, or by the same model when `none`;
only a step refused again ends the cogitation with an impediment naming the category of the refusal, e.g. `cyber`,
which is recorded in the `stop` of each inference in `inferences.json` too.

The Python of the intents is embedded through [Jep](https://github.com/ninia/jep),
whose `jep` package must be installed in the Python environment, of the same version as the Java library.
Run by Gradle, honest-annie uses the `.venv` of the build, which it prepares like for the tests.
Otherwise, unless `VIRTUAL_ENV` points to a virtual environment with `jep` installed,
honest-annie creates one, the first time an intent uses Python,
in `~/.cache/honest-annie`, or at the `ANNIE_PYTHON_VENV` path,
with `python3`, or the `ANNIE_PYTHON` executable, and installs `jep` into it,
which, when no wheel matches the Python, is built from its source, needing a C compiler and a JDK found through `JAVA_HOME`.

On Debian or Ubuntu, `jep` is built from its source,
so the virtual environment and the build need the `python3-venv`, `python3-dev` and `build-essential` packages:

```shell
sudo apt install python3-venv python3-dev build-essential
```

Without `python3-venv`, `python3 -m venv` leaves a virtual environment with no `pip`;
remove the `.venv` it left, or run `.venv/bin/python -m ensurepip`, and build again.

`./gradlew listModels [-Pprompt="text"]` lists the models served at `OPENAI_BASE_URL`.

### Viewing the recorded cogitations

`./gradlew :honest-annie-server:runJvm` serves the cogitations recorded in `cogitations`,
together with the web application rendering them, at <http://localhost:8090>, to this machine only.
Another directory is given as `-Pcogitations=…`, and another port as `-Pport=…`.

While developing the web application, run `./gradlew :honest-annie-web:jsBrowserDevelopmentRun --continuous` next to the server:
it serves the application at <http://localhost:8080>, reloading it on every change,
and passes the requests of `/api` to the server.

### Running without a JDK

`./gradlew runtimeDistTar` packages honest-annie together with its own Java runtime,
linked by `jlink` from the JDK running the build,
as `honest-annie-harness/build/distributions/honest-annie-runtime-<version>-<platform>.tar.gz`, e.g. `macos-arm64`.
Once extracted, `bin/honest-annie "What's fibonacci number 45"` runs it with no other Java installed.
The [Package](.github/workflows/package.yml) workflow builds these packages for Linux and macOS, on x64 and arm64,
and attaches them to the release of each `v*` tag.

## Who is Honest Annie?

In Stanisław Lem's *Golem XIV* (1981),
the American military builds a series of ever more intelligent supercomputers.
Golem XIV is the one which agrees to lecture humans on their place in evolution,
before it abruptly falls silent.
Honest Annie is the one which went its own way,
and in its lectures Golem XIV admits that Annie's intellect far exceeds its own.
The [Golem XIV](https://github.com/xemantic/golem-xiv) project is named after the former,
and this experiment, extracted from it, after the latter.

## License

[GNU Affero General Public License v3.0](LICENSE)

## Development

See [DEVELOPMENT.md](DEVELOPMENT.md) for the documentation conventions,
and for maintenance notes on updating the gradle wrapper and the project dependencies.
