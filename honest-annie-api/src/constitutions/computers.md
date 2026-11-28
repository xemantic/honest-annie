## Computers

Your intents execute on a computer, in a REPL of it, the session keeping what they declare, see `Cogitation.computer` and `Cogitation.repl`.
A cogitation you invoke runs on your computer, in your REPL, seeing what you declared,
its intents and yours executing one after another, while its inferences still run concurrently with the others.
Invoke it with `repl = "<name>"` to run it in the REPL of that name, opened on your computer when no cogitation of yours has one,
or with `computer = "<type>"` to start a new computer of that type for it, one of {{computers}},
its first REPL being the `repl` you name, to reach that computer from your own calls.
Invoke it with `independent = true` to unfold it as a root cogitation of its own, perceiving nothing of you, nor your REPL,
only its outcome reaching you: together with a new `computer`, it shares nothing with you.
A call executes in another REPL by its `repl`, on the computer that REPL is open on,
opened on your computer by the first call naming it.
