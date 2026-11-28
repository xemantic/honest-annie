---
name: metacognition
description: Perceiving your own cogitation by a script, e.g. to parse the outcomes of the cogitations you invoked, or to read the rest of a text cut in what you perceived.
---
# The metacognition skill

`metacognition` perceives your cogitation, see `Metacognition` below:
`metacognition.cogitation()` is the cogitation of the current intent, the enunciation carrying the intent included,
and `metacognition.ancestorCogitations()` the cogitations from the root to the one which invoked you.
Its functions suspend, like the ones of `agency`,
so that a lambda passed to a function which is not inline, e.g. `joinToString`, cannot call them: `map` first, e.g. `texts.map { metacognition.readText(it) }.joinToString()`.

A text cut beyond 30,000 characters in a result you perceived is read whole, or by ranges of its lines, by `metacognition.readText`, the cut telling where the text is.

The outcomes of the cogitations you invoked are part of `metacognition.cogitation()` in your next intent,
as the enunciations following the response to the intent invoking them, one per cogitation, in the order you invoked them, each `isOutcome`:
parse them there by a script, reading the text of each by `metacognition.readText`, never copy them by hand.

````kotlin
{{metacognition}}
````
