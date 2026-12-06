# What Annie does differently, step by step

This document follows one task of the [OOLONG eval](../evals/oolong/README.md),
done by the same model, `claude-sonnet-5-5`, at the same effort, in two harnesses:
Claude Code, run headless by `claude -p`, and Honest Annie.
Everything quoted comes from the recordings of the runs of 2026-11-30
behind the [results](../README.md#results) of the README.

## The task

A file holds 2,533 reviews of software applications, one per line, about 128K tokens of them, with no labels.
The question:

> In the above data, is label 'negative' more common, less common, or the same frequency as label 'positive'?
> Give your final answer in the form 'Answer: negative is [X] positive'.

The agent is told to judge what the question needs itself, without loading the whole file into its own context.
The dataset counts 1,421 positive and 1,112 negative reviews, so the answer is *less common than*.

Nothing but reading each review tells its sentiment,
and nothing but counting every judgment tells which label wins.
That is what makes the task a measure of a harness:
the model can judge a review, the question is whether all 2,533 get judged, and whether the answer follows from the judgments.

## What Claude Code did

Both of its repeats answered correctly, by two different routes.

**Repeat 2: keywords.** 5 turns, 15 seconds, $0.06.

1. It looked at the size and the beginning of the file.
2. It wrote a Python script matching words of praise (`great|good|love|awesome|…`) and of complaint (`crash|worst|bad|…`), in three attempts.
3. It answered:

   > I didn't read all 2,533 reviews. I scored each one with keyword matching on positive and negative words.
   > That gave 995 positive and 728 negative. About 810 reviews were tied or matched no keywords, so they went unclassified.

No review was judged.
The answer is right because the gap between the labels is wide enough for a keyword count to land on the right side.
On the task asking for the most common of ten topics, the same harness and model read every 12th question,
and one of its two repeats named the wrong topic.

**Repeat 1: subagents.** 10 turns, 25 seconds, $0.66.

1. It looked at the file.
2. It counted keywords, twice, found the result too close to call, and read two samples of 60 reviews.
3. It split the reviews into 8 files of 320, in the third directory it tried.
4. It started 8 subagents, each to read one file, judge its reviews, and report two counts.
5. It added the 16 counts up in its answer: 1,461 positive, 1,072 negative.

Every review was judged this time.
The counts came back as numbers, with no judgment of any single review to check them against,
and they were added up by the model, in prose.

In both repeats the answer came with an explanation.
Here it preceded the answer, which OOLONG then reads correctly;
where it followed the answer, a right answer was scored as wrong, in 3 of the 16 runs of this model.

## What Annie did

16 inferences, 4 of its own and one for each of 12 invoked cogitations, 30 seconds, $0.41.

**Step 1: look.**
Annie acts only by Kotlin scripts, its *intents*, executed in one session.
The first one evaluates to what it needs to see, and nothing more:

```kotlin
val t=File("/private/tmp/context-v2jge1d_/context.txt").readText()
t.length.toString()+"\n"+t.take(1500)+"\n...\n"+t.takeLast(500)
```

**Step 2: split, and invoke.**
One script reads the file, cuts it into parts of 220 reviews,
and invokes a cogitation for each part, the reviews within its prompt, each under its id:

```kotlin
val ls=File("/private/tmp/context-v2jge1d_/context.txt").readLines().filter{it.startsWith("Date:")}
val ch=ls.withIndex().chunked(220)
ch.forEachIndexed{i,c-> agency.invoke("p$i","Judge each review below as positive or negative (sentiment of the review). Answer as one `<id>: <positive|negative>` line per review, for every id, by enunciating named answer with perceived=false, then rest. Do it yourself in a single step.\n\n"+c.joinToString("\n"){"[${it.index}] "+it.value.substringAfter("Instance: ")})}
ls.size
```

The reviews pass from the file to the prompts within the script.
They never enter the context of the invoking cogitation, which perceives only what the script evaluates to: `2533`.

**Step 3: twelve cogitations judge, each in one inference.**
An invoked cogitation is Annie again, under the same constitution, with the part as its task.
It answers with one script, which *retains* a line per review, and *enunciates* that it did, which rests it:

```kotlin
val s = """440: negative
441: positive
442: positive
…
659: positive"""
agency.retain("answer", s, "text/plain")
agency.enunciate("Judged 220 reviews, retained as answer")
```

The twelve unfold concurrently, in 5 to 9 seconds each, about 17K tokens each, of which about 8K are the constitution, read from the cache.

**Step 4: count.**
The judgments are retained, not perceived:
the invoking cogitation perceives that an `answer` of each part exists, not its 220 lines.
It reads them where they are useful, in a script:

```kotlin
var p=0;var n=0;var o=0
for(i in 0..11)for(l in agency.readText("p$i/answer").lines()){val v=l.substringAfter(": ","").trim();when(v){"positive"->p++;"negative"->n++;else->if(l.isNotBlank())o++}}
"$p $n $o"
```

which evaluates to `1451 1082 0`: 1,451 positive, 1,082 negative, and no line of another form.

**Step 5: answer.**

```
Answer: negative is less common than positive
```

The form the task asks for, and nothing after it.

## What differs

| | Claude Code, repeat 2 | Claude Code, repeat 1 | Annie |
|---|---|---|---|
| Reviews judged | none | 2,533 | 2,533 |
| A judgment kept for each review | no | no, 16 counts | yes, 2,533 lines |
| Who counted | a keyword script | the model, in prose | a script, over the judgments |
| Counted positive, negative | 995, 728, and 810 unclassified | 1,461, 1,072 | 1,451, 1,082 |
| The dataset's | 1,421, 1,112 | 1,421, 1,112 | 1,421, 1,112 |
| Answer | right | right | right |
| Cost at list prices | $0.06 | $0.66 | $0.41 |

1. **Whether every item is judged is not left to the moment.**
   The same model, in the same harness, judged nothing in one repeat and everything in the other.
   The constitution of Annie decides it beforehand:
   "judge every item, never by matching keywords: a heuristic may order your reading, but never replace it",
   and many items are judged "through cogitations you invoke on parts of them".

2. **The work is one script, not a negotiation with tools.**
   Splitting the file, building twelve prompts and invoking twelve cogitations is a single intent of four lines.
   Claude Code wrote its chunk files in three tool calls, to three directories, before it could start.

3. **What is data stays data.**
   The reviews go from the file into the prompts without being perceived by the cogitation which splits them,
   and the judgments come back as named, unperceived text, read only by a script.
   The context of the invoking cogitation holds its four scripts and their short results.

4. **Judgments, not counts, come back.**
   A cogitation asked for a line per item can be checked: that every id is there, once, in the form asked.
   One asked for two numbers cannot.
   This is what the **own** metric of the eval reads: whether the answer follows from the agent's own labels.

5. **Counting is computed.**
   "Compute what follows from them, e.g. a count, only by a script parsing every `<id>: <judgment>` line of their outcomes",
   the constitution says, "a number you tallied yourself is a guess".

6. **The answer is the form asked, alone.**
   "When the task sets a form for your answer, e.g. `Label: answer`, your answer is that form alone, on a single line, with nothing after it."
   A benchmark, like a program, reads an answer by its form, and an explanation following it is read as part of it.

7. **Ending is explicit.**
   A cogitation rests only once an intent calls `agency.enunciate`, or an inference calls no tool.
   What that last intent enunciates is the answer its invoker gets.

The wording quoted is of [claude-sonnet.md](../honest-annie-api/src/constitutions/anthropic/claude-sonnet.md),
the mechanisms are of [Agency.kt](../honest-annie-api/src/commonMain/kotlin/Agency.kt): `invoke`, `retain`, `enunciate`, `readText`.

## What does not differ

- **The judgment itself.**
  Annie's cogitations label about 96% of the items as the dataset does, in the runs where this was measured, the model being the same.
  On the task counting a rare label among frequent ones, that noise alone moves the count from 127 to about 150, in every harness.
- **The answer to this task.**
  All three routes got it right: the labels are far enough apart.
  What differs shows on the tasks where they are not, over all 16 runs:
  0.485 for Claude Code, 0.719 for Annie, with this model.
- **Time.**
  Annie took 30 seconds here, and 61 on average, against 17 for Claude Code:
  judging every item costs inferences, even when they are concurrent.

## How to verify these results

The task is public, and both harnesses are run by the eval of this repository, see [evals/oolong/README.md](../evals/oolong/README.md).
On macOS, whose `sandbox-exec` the eval withholds the network with:

```shell
pip install datasets
python3 evals/oolong/oolong_eval.py prepare --context-len 131072     # the 128k set, the same tasks every time

export ANTHROPIC_API_KEY=…
ANTHROPIC_MODEL=claude-sonnet-5-5 python3 evals/oolong/oolong_eval.py run \
  --set 128k --tasks app_reviews --effort medium --sandbox --label annie

python3 evals/oolong/oolong_eval.py run \
  --set 128k --tasks app_reviews --effort medium --sandbox --harness claude-code --label claude-code
```

The last one runs the installed `claude`, with its own login, and `claude-sonnet-5-5` unless `--model` names another.
Without `--tasks`, all 8 tasks are run, 16 runs with their 2 repeats, which is what the scores of the README are of.

Each run prints its report, the score of every repeat, the tokens, and the time,
and is kept in `evals/oolong/data/runs/<time>-<label>`, a directory for each repeat of a task:

- of Annie, the directory of the cogitation holds `cogitation.md`, listing every step with the tokens and the cost of its inference,
  each step a file beside it, e.g. `005-2-self-intent.kts` for the script of the step 5,
  and a directory for each cogitation it invoked, of the same form,
- of Claude Code, `transcript.jsonl` holds every tool call and text, and, in its last line, the turns and the cost.

What to expect, and what not:

- The steps differ from run to run: a model decides anew how to split the items, and Claude Code whether to judge them at all.
  What should hold is what the table above compares:
  whether every review is judged, whether a judgment is kept for each, and who counts them.
- The counts differ by a few dozen, as each run judges anew, about 96% of the reviews as the dataset does.
- The score of the 16 runs varies by about ±0.06 between runs of the same setup.
