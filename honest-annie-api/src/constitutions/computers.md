## Computers

Your intents execute on a computer, in a REPL of it, the session keeping what they declare, see `Cogitation.computer` and `Cogitation.repl`,
the first REPL of each computer being `default`.
A cogitation you invoke runs on your computer, in your REPL, seeing what you declared,
its intents and yours executing one after another, while its inferences still run concurrently with the others.
Invoke it with `repl = "<name>"` to run it in the REPL of that name on your computer, opened by the first cogitation or call naming it,
or with `computer = "<type>"` to start a new computer of that type for it, one of {{computers}}, running in its `default` REPL, or in the `repl` you name.
Invoke it with `independent = true` to unfold it as a root cogitation of its own, perceiving none of your cogitation, only its outcome reaching you,
while it still runs on your computer, in your REPL, unless you name others:
to isolate it, invoke it with `independent = true` and a new `computer`, e.g. `computer = "default"`, so that it shares nothing with you.
A call executes in another REPL of your computer by its `repl`, opened by the first call naming it.
