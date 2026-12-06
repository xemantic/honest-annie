# CLAUDE.md

This file captures only what cannot be inferred from the codebase itself.

## Rules for editing this file

Both developers and AI agents are expected to add entries as they encounter surprises.

- **Add an entry** when you encounter something unexpected: a build quirk, a non-obvious constraint, a dependency gotcha, or any behavior that would surprise the next agent or developer.
- **Add an entry** when a developer flags an anti-pattern produced by AI — describe the anti-pattern and the preferred alternative.
- **Do not** add codebase overviews, directory listings, or anything discoverable by reading the source.
- Keep entries concise: the lesson and its non-obvious *why*, grouped under a heading if a theme emerges.
  Name a symbol or test as a pointer, but don't restate what its source comment already says.

## Conventions

### Markdown authoring

Markdown files use [semantic line breaks](https://sembr.org/):
break a line after a sentence,
and optionally at clause boundaries within a long sentence,
so that diffs stay meaningful and reviewable.

There is no column width limit —
never reflow or hard-wrap a paragraph to fit some character count.
Modern editors soft-wrap Markdown visually,
see [DEVELOPMENT.md](DEVELOPMENT.md#markdown-soft-wrapping-in-the-ide) for how to enable it.

The constitutions (`honest-annie-api/src/constitutions`) are the exception:
write each paragraph and each list item of them as a single line, with no semantic line breaks.
They are read by cognizers, not rendered,
and every line break inside a paragraph costs one token on the Claude models, while the space replacing it costs none
(blank lines between paragraphs are free).

### Kotlin

- Place `@OptIn(...)` at the narrowest scope — on the statement or expression using the experimental API, not on the enclosing function.
  Annotating the whole function silently opts every other call in its body into the same API, hiding future accidental usages.

- Context-sensitive resolution is enabled, so a type check of a sealed type names the subtype alone, e.g. `is Data` rather than `is Phenomenon.Data`, with no import of it.
  It does not reach a type argument: `filterIsInstance<Phenomenon.Text>()` keeps the qualifier, `filterIsInstance<Text>()` not compiling.
  Nor a constructor call: `CogitationState.Loaded(id, cogitation)` keeps it, while the object `Absent` resolves alone.
  Keep the qualifier where the short name already resolves to another class, e.g. `Phenomenon.Skill` where `Skill` of the harness is visible, which the compiler refuses as ambiguous,
  and in the scripts of intents, e.g. the ones of tests and constitutions, which are compiled without it.
- Serialize with the reified functions, e.g. `Json.encodeToString(cogitation)` and `Json.decodeFromString<Cogitation>(text)`,
  rather than passing `Cogitation.serializer()`, which AI agents tend to write: the compiler plugin resolves the same serializer.
  Give the type argument where the inferred type is not the one to serialize, e.g. a subtype of a sealed type, whose discriminator would be left out.
- Build strings with the `+` of the API, see `Text.kt`, e.g. `buildString { +"$name: " + length }`, or `builder { +"…" }` on a `StringBuilder` kept in a property,
  rather than with chains of `append`: it is what the constitutions teach the cognizers, so the code of the harness, pasted into the harness skill, shows the same.

### Tests

- **Write the failing test first.**
  For any newly found bug, edge case or use case, add a test that reproduces it *before* touching the implementation, watch it fail, then make it pass.
  Add it at the narrowest level that exercises the behavior — an end-to-end test can pass while the bug hides in an untested combination.
  Scratch tests used to probe behavior are fine, but replace them with a named regression test before finishing.
- Tests keep the `// given`, `// when`, `// then` comment structure — AI agents tend to omit it.
  In a functional-style test where the setup is inlined into the action, `// given` may be omitted, but `// when` and `// then` stay.
- Assert a boolean expression with `assert(expr)` from `com.xemantic.kotlin.test` — it is power-assert-instrumented in `build.gradle.kts`, so a failure prints every subvalue of the expression.
  Do not fall back to `assertEquals` / `assertTrue` / `assertNotNull` from `kotlin.test`, which discard that information.
- The tests of `commonTest` of the API also run on Kotlin/Native, which rejects a backticked test name containing a comma (and other characters, e.g. `.`, `:`, `/`), while the JVM accepts it — word a common test's name without them.
- Never assert on wall-clock time (a ratio or a bound): tests run under whatever CI load there is, and fail with no code change.
  To guard against, say, quadratic backtracking, feed an input large enough that the regression hangs for minutes while the correct code takes milliseconds.

### Working with AI agents

- In Claude Code "auto mode", never commit on your own — leave the changes in the working tree so the developer can review the diff first, and commit only when explicitly asked.
- The copyright year range (e.g. 2025-2026) is applied on autosave — a new file uses only the current year.

## Known gotchas

- After upgrading the Gradle wrapper, `test` may fail with `NoSuchFileException: build/test-results/test/binary/in-progress-results-generic.bin`, because the results of the previous Gradle version are stale — delete `build/test-results` (or run `clean`) and retry.
- The Gradle configuration cache is enabled (`gradle.properties`), so a task action (`doLast { … }`) must not call a function declared in the build script — the script object is not serializable.
  Inline the logic or move the helper into `buildSrc` / an included build, and register tasks with `tasks.register(...)` rather than the `by tasks.registering` delegate.
- Calling `environment(...)` on an `Exec` / `JavaExec` task at configuration time snapshots the *whole* process environment into the configuration cache, so a reused entry runs with stale variables (e.g. a freshly exported `ANTHROPIC_MODEL` is missing).
  Set it in `doFirst` instead, as the `run` task does.
- `ExecutorProcess` starts the executor with the JVM arguments of the harness, `-Xmx` included, so under Gradle tests it gets the 512 MB of the test worker:
  a test cognizer that never rests fills it with snippets in minutes, the executor exiting with an `OutOfMemoryError`, logged as a warning of `ExecutorProcess`, not as a failure of the protocol.
  Make every scripted cognizer of a test answer with text once its script goes unexpected.
  A script using what a skill provides, e.g. `metacognition`, in a cogitation which did not use the skill, is refused, so a test cognizer always answering with it repeats it forever:
  its cogitation uses the skill first, by `agency.use`, or the test gives it as used, by `Cogitation.usedSkills`.
  So does an intent which never enunciates, as an intent rests its cogitation only by `agency.enunciate`:
  a test looping this way is reported by Gradle as *skipped*, not failed, so check the report for skipped tests too.
- `createPythonVenv` only checks that `.venv/bin/python` exists, so a `.venv` with no pip (see the Debian/Ubuntu note in [README.md](README.md#running)) is never recreated, and `installPythonPackages` fails with `No module named pip`.

- Since xemantic-kotlin-script 0.3.0 cancelling an intent never interrupts the thread of its session, so an intent blocking it, e.g. in `Thread.sleep`, or in `python`, runs to its end, and the next intents of the session wait for it.
  `agency.execute` interrupts the thread itself, with `runInterruptible` in `ExecutorAgency`: wrap any blocking function of the agency the same way.
  A test cancelling a slow intent must make it suspend, e.g. in `delay`, or execute a process, or it hangs.
- `ScriptSession` of xemantic-kotlin-script offers no default imports beyond `kotlinx.coroutines.*`, so `SessionScriptExecutor` imports annie's API in a snippet of its own before the first intent:
  the snippets of the intents are numbered from `snippet2`, which compilation errors name, so never assert on `snippet1`.
  So does it declare what a skill provides, e.g. `val http get() = …`, in a snippet of its own once a cogitation used the skill, as the properties of a `ScriptSession` are fixed when it is created:
  the numbers of the snippets of the intents shift then too.

- A `Phenomenon.Text` or `Data` carries only the ref of its content, so one built without keeping its content, e.g. by `textOf` alone, fails once read, at the next inference, with `No content of sha256:… is kept`.
  `HarnessHost` defaults to a `Contents` of its own: a test, or `Main`, must give the host and the cognizer the same one, as the harness tests do with `testContents`.

- `honest-annie-api` holds only what `generateConstitution` pastes into the constitutions and the documents of the skills, every line of it costing the context of each cognizer:
  a function of the scripts whose body is more than a delegation is declared on `Agency` when it acts on the computer, e.g. `Agency.read`, implemented by the agency of the executor,
  and otherwise as an `expect` declaration, e.g. of `Json.kt`, its `actual` one in `implMain`, the source set shared by every target, the generator stripping the `expect` keyword.
  A class of the API whose implementation is hidden is an interface, e.g. `Node`, `expect class` still being Beta.
- Never write a placeholder of a constitution, e.g. `{{skills}}` or `{{computers}}`, in a comment of `honest-annie-api`: the source is pasted into the constitution, where the host fills in every placeholder, so the comment would tell the cognizer the skills instead.
- `honest-annie-api` is also compiled for JS, for the web application, so it holds only serializable classes, with no cryptography:
  WebCrypto hashes only asynchronously, so nothing of the API can hash in a property or a non-suspending function, which is why `Constitution.id` is stored, given by the host, see `constitutionId`.
  The tests of `commonTest` of the API therefore run on Node.js too, by `allTests`.
- The server packages the distribution of the web application into its resources, so `:honest-annie-server:runJvm`, and its jar, run the production webpack of `honest-annie-web` first.
  `kotlin-js-store/yarn.lock` is committed: after changing a dependency of a JS target, the build fails until `./gradlew kotlinUpgradeYarnLock` updates it.
- The tests of `honest-annie-web` run in a headless Chrome, by Karma, as rendering needs a DOM, so `build` needs a Chrome installed (`CHROME_BIN` naming another one).
- The parser of markanywhere keeps the raw HTML of Markdown, e.g. an `<iframe>`, an `onerror` attribute, or a `javascript:` link, and `appendSemanticEvents` appends it as it is:
  the web application renders Markdown only through `markdown`, or `content`, of `Markdown.kt`, which filter the events by `harmless`, most of the Markdown of a cogitation being written by a cognizer, or read from the web.
- Only the host makes constitutions, by `newConstitution`, or `agency.alterConstitution` of an intent, which asks the host: an executor, or the web application, cannot compute the id.
  A test outside the harness gives a constitution any id, e.g. `Constitution("kept", …)`.
  Never trust the id of a constitution a script gave, which `copy` carries along another text: the host identifies it by `constitutionId` of what it tells.
  Two equal alterations are not `==`, as `created` is stamped at creation: compare them by `id`, which leaves `created` out.
- A recording made before the constitutions carried their ids, i.e. a `cogitation.json` whose constitution has no `id`, is not read anymore, by the evals nor by the server:
  only the files of `FileConstitutionStore` are, their id being their name.
- `./gradlew test` runs only the JVM modules: the tests of the multiplatform ones, e.g. `honest-annie-api` and `honest-annie-protocol`, run by `allTests` (or `jvmTest`).

- The system clock steps back now and then, e.g. adjusted while an intent executes, so two readings of `Clock.System.now()` are not ordered,
  and an `Enunciation` built from them fails its `finalized >= initiated` check, resting the cogitation impeded, as one oolong run did.
  Measure what takes time with `TimeSource.Monotonic`, adding it to the moment it was initiated, as `unfold` does.

- Harbor sets the `env` of an agent of a job config over the environment of every command the agent executes in the task,
  so a variable the adapter rewrites for the task, e.g. `ANNIE_CONSTITUTION`, a path on the host becoming a path in the task,
  must reach the adapter through the environment of the runner, never through that `env`, see `v1.1.sh`.

### Model APIs

- Some OpenAI-compatible proxies apply `stop` sequences to reasoning content too, so a `<golem:stop/>` stop sequence kills generation inside the thinking block; detect the stop tag client-side instead.
- Unlike the OpenAI API, the `/v1/models` response of some OpenAI-compatible endpoints omits the `created` field; the SDK only fails when that field is read, so never read it (nor call `validate()` on these models).
- In anthropic-java 3.x `MessageParam` is a union (`MessageParam.ofUser(...)`, `ofAssistantOfContentBlockParams(...)`), not the `builder().role(...)` shape of 2.x that most examples, including AI agents' priors, still show.

## Anti-patterns to avoid

- Do not wrap literal values of the API, like content types (`"text/plain"`, `"text/markdown"`), in named constants: the scripts are mostly written by LLMs, which read and write the plain string more reliably than a symbol they have to look up.

- The `description` of a skill, listed in every constitution, tells only when to use the skill, e.g. "When your scripts read, navigate or decode JSON, …", never how to do the work, e.g. which library is on the classpath:
  a cognizer told how by the description never uses the skill, so its document, and the delegation to a cogitation using it, are skipped.
  Write the how in the document of the skill.

- Do not add content to this file that is already discoverable by reading the source or build scripts — that inflates context without adding signal, reducing AI agent task success rates (see [arxiv 2602.11988](https://arxiv.org/abs/2602.11988)).
