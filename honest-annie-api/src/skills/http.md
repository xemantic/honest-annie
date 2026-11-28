---
name: http
description: HTTP requests from your scripts, e.g. to the REST APIs of databases and services, through a shared client decoding JSON, and the navigation of JSON of an unknown shape.
---
# The http skill

`http` is a ktor client, shared by every cogitation, which decodes JSON through kotlinx.serialization, ignoring unknown keys:
use it, rather than creating a client of your own,
and receive JSON decoded, rather than parsing its text yourself.
Its functions suspend, like the ones of `agency`.

To explore JSON of a shape you don't know yet, receive it as `JsonElement`,
and navigate it as in JavaScript or Python, with the functions of the API, e.g.:

```kotlin
import io.ktor.client.call.*
import io.ktor.client.request.*
import kotlinx.serialization.json.*

val item = http.get("https://api.example.com/items/42").body<JsonElement>()
val tags = item["tags"].list.filter { it["active"].boolean }.map { it["label"].string }
buildString {
    +"${item["name"].string}: ${item["stock"]["count"].int} in stock, price ${item.getOrNull("price")?.double}\n"
    for (tag in tags) +"- $tag\n"
}
```

Build a digest of many lines with `buildString { }`, appending each with `+`, see `unaryPlus` of the API.

Receive `JsonElement`, not `JsonObject`, whose own `get` returns a nullable value instead.
An absent key fails, naming the keys present, so a wrong guess shows you the shape;
read an optional one with `getOrNull(key)`, and list them with `keys`.

The functions of the API navigating JSON:

````kotlin
{{json}}
````

Once you know the shape, or to send JSON, declare `@Serializable` data classes matching it, with only the fields you need, e.g.:

```kotlin
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.serialization.Serializable

@Serializable
data class Search(val query: String, val limit: Int)

@Serializable
data class Result(val title: String, val url: String)

@Serializable
data class Results(val results: List<Result>)

val results = http.post("https://api.example.com/search") {
    contentType(ContentType.Application.Json)
    setBody(Search(query = "honest annie", limit = 10))
}.body<Results>()
results.results.joinToString("\n") { "${it.title} ${it.url}" }
```

Send independent requests concurrently, within `coroutineScope { }`:
a script runs in the scope of the whole session, which neither waits for what the script launches in it, nor cancels the other requests once one fails.
Limit how many are sent at once, as public APIs limit the rate of requests, e.g.:

```kotlin
import io.ktor.client.call.*
import io.ktor.client.request.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.json.*

val permits = Semaphore(5)
val items = coroutineScope {
    ids.map { id ->
        async { permits.withPermit { http.get("https://api.example.com/items/$id").body<JsonElement>() } }
    }.awaitAll()
}
```

`awaitAll` fails as soon as any request fails:
to keep the other responses, wrap each request in `runCatching` within its `async`.
A `Semaphore` limits how many requests are sent at once, not how many per second:
when an API accepts many ids in a single request, e.g. NCBI E-utilities, or the POST endpoints of Ensembl,
send one request with all of them rather than a request for each.

A response with an error status throws, e.g. `ClientRequestException` on `404`, failing your script with its status,
rather than letting you parse an error as if it were the body.
The client already retries a request limited by rate (`429`), failed by the server (`5xx`), or by the network, up to 5 times, backing off:
never retry it yourself.
A request times out after a minute, unless you set its own timeout, e.g. `timeout { requestTimeoutMillis = 300_000 }`
in the block of the request, importing `io.ktor.client.plugins.*`.
Let the script evaluate to a digest of the response, e.g. the fields you need, unless what you need is the body itself.
