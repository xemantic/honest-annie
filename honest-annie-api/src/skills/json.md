---
name: json
description: When your scripts read, navigate or decode JSON, e.g. of files, JSONL logs, process output or HTTP responses.
---
# The json skill

To explore JSON of a shape you don't know yet, parse it as a `Node` of the API, needing no import,
and navigate it as in JavaScript or Python, e.g.:

```kotlin
val item = parseJson(Path("item.json").readText())
val tags = item["tags"].list.filter { it["active"].boolean }.map { it["label"].string }
buildString {
    +"${item["name"].string}: ${item["stock"]["count"].int} in stock, price ${item.getOrNull("price")?.double}\n"
    for (tag in tags) +"- $tag\n"
}
```

Parse JSON Lines, e.g. a log, with `parseJsonLines(Path("session.jsonl").readText())`,
and JSON you already have as `JsonElement` of kotlinx.serialization, e.g. received by the http skill, by its `.node`.
Never parse JSON by regular expressions, nor add another JSON library by `@file:DependsOn`.

Build a digest of many lines with `buildString { }`, appending each with `+`, see `unaryPlus` of the API.

An absent key fails, naming the keys present, so a wrong guess shows you the shape;
read an optional one with `getOrNull(key)`, and list them with `keys`.

The API of nodes:

````kotlin
{{json}}
````

Once you know the shape, declare `@Serializable` data classes matching it, with only the fields you need,
and decode it by kotlinx.serialization, ignoring the other keys, e.g.:

```kotlin
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
data class Result(val title: String, val url: String)

val lenient = Json { ignoreUnknownKeys = true }
val results = lenient.decodeFromString<List<Result>>(Path("results.json").readText())
```
