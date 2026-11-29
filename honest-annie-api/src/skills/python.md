---
name: python
description: When an analysis needs Python, e.g. numpy or another package of PyPI, its state kept across your intents.
---
# The python skill

`python` runs Python code from your Kotlin scripts, see `Python` below,
and a call of the `language` `python` runs its script in the same Python, keeping its state.
A Python script is written as it is, never embedded in a Kotlin string,
and its result is what it printed, followed by the `repr` of the value of its last line, unless `None`.
It cannot use `agency`: enunciate an answer it computed by a Kotlin script, or write it as your text.
The `timeout` of a call, in seconds, cancels its script, by default never,
but Python code blocking its thread runs on, and your next calls wait for it.

````kotlin
{{python}}
````
