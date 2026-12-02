# FrontierHarness Eval

Runs honest-annie in [FrontierHarness Eval](https://frontierharness.org),
which holds the model at Kimi K3 and the tasks at 30 software-engineering ones,
21 of Terminal-Bench run by Harbor
and 9 of [DeepSWE](https://github.com/datacurve-ai/deep-swe) run by Pier,
so that only the harness differs from the [published baselines](https://github.com/frontier-harness-eval/eval#full-results),
e.g. Codex at 66.7% and Pi at 60.0%.

## Prerequisites

- the [Runta](https://runta.com/docs/) CLI, authenticated: `brew install runta-dev/tap/runta && runta login`
- `jq`, node >= 18, python3 >= 3.9, git
- the key of the provider of Kimi K3 stored as a Runta secret once, e.g. `runta secret set FIREWORKS_API_KEY --prompt`

## Running

```shell
evals/frontierharness/frontierharness.sh setup       # clones the eval into data/eval, checks the prerequisites
evals/frontierharness/frontierharness.sh provision   # builds the pushed HEAD into a golden checkpoint
evals/frontierharness/frontierharness.sh smoke       # one task of each suite, to check the plumbing
evals/frontierharness/frontierharness.sh run         # the published 30 tasks, one fresh restore each
evals/frontierharness/frontierharness.sh report <run-id>
```

`PROVIDER` selects who serves Kimi K3 (`fireworks` by default, like the baselines),
`COMMIT` the commit of honest-annie to evaluate (`HEAD` by default),
which must be pushed, as the build runtime clones it from GitHub.
Further arguments go to the script of the eval, e.g. `--tasks <file>` for a subset.
Everything under `data/` is local and ignored by git.

Before the full sweep, check the smoke run by hand, as the [eval's prompt](https://github.com/frontier-harness-eval/eval/blob/main/skills/frontierharness-eval/PROMPT.md) asks:
`jq . data/eval/runs/<run-id>/trials/*/trial.json` should show real token usage and a reward read from the verifier,
and the agent's directory of each job holds `honest-annie.txt`, her answer,
`honest-annie-stderr.txt`, and the `cogitations` she recorded.

## Running v1.1

[v1.1 of the eval](https://frontierharness.org/leaderboard/v1.1/) is another one:
62 tasks of a single Harbor dataset, 4 attempts each, and 5 models served by Baseten, e.g. DeepSeek-V4.1-Flash-1017,
each task being a Runta runtime started by Harbor from this host, with no checkpoint to provision.
[v1.1.sh](v1.1.sh) runs the job of the eval's own suite, with honest-annie as its only harness:

```shell
evals/frontierharness/v1.1.sh setup     # clones the eval at its v1.1 release into data/eval-v1.1
evals/frontierharness/v1.1.sh build     # builds the pushed HEAD into data/honest-annie-linux-x64, in a Runta runtime
evals/frontierharness/v1.1.sh dry-run   # validates the job, starting nothing
evals/frontierharness/v1.1.sh smoke     # one attempt of one task
evals/frontierharness/v1.1.sh run       # 62 tasks, 4 attempts each, 248 trials
```

`smoke` and `run` need `RUNTA_MODEL_PROVIDER`, the managed model provider of Baseten in Runta,
created once, its key given in the Dashboard the command opens:

```shell
runta model-provider create --name baseten --protocol openai_chat_completions --base-url https://inference.baseten.co/v1
```

`MODEL` selects the model, `deepseek-v4.1-flash-1017` by default, constituted by its family, e.g. [deepseek/deepseek.md](../../honest-annie-api/src/constitutions/deepseek/deepseek.md).
Annie runs in the runtime of the task, against the proxy of the eval on its loopback,
which sends every request to Baseten at the effort `max`, whatever `ANNIE_EFFORT` says.
The Python of the intents is prepared at the setup of each trial, the runtime still reaching the network, see `ANNIE_PYTHON_SETUP` in [the adapter](honest_annie_adapter.py):
`jep` is installed into the virtual environment of the task, its `VIRTUAL_ENV`, when it has one, so that the intents import its packages, e.g. numpy,
which, with the package of the Python library it is linked to, when the image lacks it, and the link of its unversioned name, e.g. `libpython3.12.so`, by which jep opens it, so that extension modules import, is the only change made to the image of a task, and what came of it is kept in `agent/setup/honest-annie-install.txt` of the trial.
The jobs are kept in `data/eval-v1.1/jobs`, shown by `harbor view jobs` of the eval's `.venv`.

### In the Docker of this host

The tasks of v1.1 are plain Docker images, so with `SANDBOX=docker` each runs in a container of this host instead,
Annie reaching the model of any OpenAI-compatible endpoint directly, at her own settings, with no Runta and no Baseten:

```shell
export SANDBOX=docker OPENAI_BASE_URL=http://<host>:<port>/v1 OPENAI_MODEL=deepseek-v4_1-flash OPENAI_API_KEY=<key>
evals/frontierharness/v1.1.sh setup
evals/frontierharness/v1.1.sh build     # in a container, of HEAD as this clone has it, pushed or not
evals/frontierharness/v1.1.sh smoke
evals/frontierharness/v1.1.sh run
```

The endpoint must be reachable from a container, so `host.docker.internal` rather than `localhost`.
`ANNIE_PARALLELISM` is 1 there unless set, so that the invoked cogitations of a task step one at a time,
and `CONCURRENCY`, 2 by default, is how many tasks run at once.
`ANNIE_CONSTITUTION` runs the tasks under a constitution of this host, e.g. a variant to compare, see [Comparing constitutions](#comparing-constitutions),
recorded with its hash in the config of the job, under a `JOB` of its own.
Such a run does not compare with the leaderboard:
the model is served and set differently, e.g. not at the effort `max` unless `ANNIE_EFFORT` says so,
and the agent timeouts of the tasks, 15 minutes for 26 of the 62, count the time of the hardware serving the model.
The images are of `linux/amd64`, emulated on another architecture, e.g. on Apple silicon.

The rest of this document is about v1.

## Comparing constitutions

Kimi K3 is constituted by [moonshot/kimi.md](../../honest-annie-api/src/constitutions/moonshot/kimi.md),
whatever the provider names it, e.g. `kimi-k3` or `moonshotai/Kimi-K3`,
so the evaluated commit carries the constitution of its runs.

To compare a variant against it, on this host, by [local.sh](local.sh),
copy the generated constitution, whose API is filled in,
change the copy, and run the same tasks with each, under runs of their own:

```shell
./gradlew generateConstitution
cp honest-annie-harness/build/generated/constitution/resources/constitutions/kimi.md /tmp/kimi-b.md   # then change it
RUN_ID=<date>-kimi-a evals/frontierharness/local.sh run <tasks>
RUN_ID=<date>-kimi-b ANNIE_CONSTITUTION=/tmp/kimi-b.md evals/frontierharness/local.sh run <tasks>
```

`ANNIE_CONSTITUTION` is a path on the host of the runner, uploaded into each task,
so under Runta, where the runner runs in the checkpoint, the variant to compare is committed as `kimi.md` instead.

## How it works

1. `provision` runs the eval's `provision-golden-checkpoint.sh` with [install-harness.sh](install-harness.sh),
   which builds the [runtime distribution](../../README.md#running-without-a-jdk) in the Runta build runtime,
   and makes the adapters importable by the uv tools of Harbor and Pier with a `.pth` file.
   The adapters, [run-task.sh](run-task.sh) and the settings in [annie.env](annie.env) come from the clone at the pinned commit,
   so they are frozen into the checkpoint together with the harness.
2. Each trial runs [run-task.sh](run-task.sh) as the `--cmd` of `run-trials.sh`, which keeps every flag of the eval's default runner templates,
   except for naming the agent:
   `-a honest_annie_harbor:HonestAnnie` for Harbor, and `--agent-import-path honest_annie_pier:HonestAnnie` for Pier,
   whose `--agent` takes only its built-in agents.
3. At setup, [the adapter](honest_annie_adapter.py) uploads the distribution into the task container,
   and adds the CA of the Runta egress, which terminates TLS, to its Java runtime.
   Annie runs inside the container, as her scripts must act on the files of the task,
   against the OpenAI-compatible endpoint of the provider of the model route,
   e.g. `fireworks_ai/accounts/fireworks/models/kimi-k3` → `https://api.fireworks.ai/inference/v1`,
   with the stub of the key, which the egress proxy replaces with the real one.
   Under Pier, the task is air-gapped, and only the endpoint is reachable, through an authenticated proxy,
   which honest-annie takes from `HTTPS_PROXY`, see [HttpsProxy.kt](../../honest-annie-harness/src/main/kotlin/cognizer/HttpsProxy.kt).
4. After the run, the adapter reads the tokens of every inference of the tree of cogitations from their `inferences.json`,
   reports their totals to the runner, the cached input included in the input, the reasoning in the output,
   and their cost at list prices as `cost_usd`, when honest-annie knows the prices of every inference,
   and writes each call to `honest-annie-calls.jsonl`, in the format of the `hermes` parser of the eval's `usage_details.py`,
   which `setup` registers for `honest-annie`, so that the first-cold cost and the turns are accounted for like those of the baselines.

## Caveats

- Like any new run, it is reported with `methodology_comparable: false`, unranked,
  since the egress policy of the baselines is not recorded,
  until a matched control, e.g. Pi, runs under the same policy, see the [eval's reference](https://github.com/frontier-harness-eval/eval/blob/main/skills/frontierharness-eval/reference.md#corpus-pin-and-pi-control).
- The distribution is linked against glibc, as are the task images of the eval; an Alpine-based task would fail at setup.
- The Python of the intents needs `jep`, which has no wheel, so it is built from source against the Python of the task image, needing a C compiler and a JDK.
  Under Pier, it is built into the image of the task, while the network is still open, see `python_install_command` in [honest_annie_adapter.py](honest_annie_adapter.py):
  the JDK and any other package it installs are purged afterwards, so that the packages of the task image stay as they were.
  At run time PyPI is out of reach of the egress, so without it, e.g. in a task image with no `apt-get` or no C compiler, or under Harbor,
  an intent using Python fails, like a missing tool would.
- `ANNIE_TOKEN_BUDGET` in [annie.env](annie.env) guards against a runaway tree of cogitations,
  far above the tokens the baselines spend on a task, so it should not decide any outcome.
- `local.sh` sets `ANNIE_TIME_LIMIT` of a DeepSWE task to its agent timeout less `ANNIE_TIME_MARGIN` (300 s),
  so that Annie is told how much time is left, and secures her change before the runner kills her.
- `local.sh` marks a trial whose verifier reported no test results, e.g. failing to download its test runner,
  as `infra_invalid` rather than a failure.
- The registry entry `setup` adds to the eval's `usage_details.py` is the only change made to the eval's scripts;
  it is a candidate for an upstream pull request.

## Testing

```shell
python3 -m unittest discover evals/frontierharness
```
