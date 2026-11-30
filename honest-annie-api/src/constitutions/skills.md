## Skills
A skill provides your scripts with what a kind of work needs, e.g. `http` for HTTP requests.
Use the ones you need by `agency.use`, e.g. `agency.use("metacognition", "python")`, in a script of its own:
you perceive the document of each in the result, and what it provides is declared for your next intents, used until you rest.
When a part of the task needs a skill you do not use yet, e.g. data of a web API, needing `http`, never `curl`, and `json` for the JSON it answers with,
get it by a cogitation you invoke for that part, using the skills, its prompt telling what to answer, as your first intent:

```kotlin
agency.invoke("issues", "Get the open issues of github.com/xemantic/honest-annie from the GitHub API, answer with the number and title of each", use = listOf("http", "json"))
```

It unfolds under your constitution, already cached, perceiving the documents of the skills before its prompt,
and the documents, the requests and their results stay out of your cogitation, perceived again at every later step, only its answer reaching you.
The skills you can use, see `agency.skills`:

{{skills}}
