---
name: metacognition
description: When a script needs to perceive your own cogitation, e.g. to parse the outcomes of the cogitations you invoked, or to read the rest of a text cut in what you perceived.
---
# The metacognition skill

`metacognition` perceives your cogitation, see `Metacognition` below:
`metacognition.cogitation()` is the cogitation of the current intent, the enunciation carrying the intent included,
and `metacognition.ancestorCogitations()` the cogitations from the root to the one which invoked you.
Its functions suspend, like the ones of `agency`,
so that a lambda passed to a function which is not inline, e.g. `joinToString`, cannot call them: `map` first, e.g. `texts.map { metacognition.readText(it) }.joinToString()`.

`metacognition.constitutions(model)` lists every constitution the host keeps for the model, e.g. `agency.constitution.model`,
the original ones and the alterations, each referring to the one it alters by its `id`, with the reason for it,
e.g. to compare the outcomes of cogitations invoked under them, or to invoke one again.

A text cut beyond 30,000 characters in a result you perceived is read whole, or by ranges of its lines, by `metacognition.readText`, the cut telling where the text is.

The outcomes of the cogitations you invoked are part of `metacognition.cogitation()` in your next intent,
as the enunciations following the response to the intent invoking them, one per cogitation, in the order you invoked them, each `isOutcome`:
parse them there by a script, reading the text of each by `metacognition.readText`, never copy them by hand.

````kotlin
{{metacognition}}
````
