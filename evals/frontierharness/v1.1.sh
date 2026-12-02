#!/usr/bin/env bash
# Runs honest-annie in FrontierHarness Eval v1.1 (https://frontierharness.org/leaderboard/v1.1/), see README.md.
#
#   evals/frontierharness/v1.1.sh setup            # the eval at its v1.1 release, Harbor, and the adapters
#   evals/frontierharness/v1.1.sh build            # the Linux distribution of COMMIT, built where the trials run
#   evals/frontierharness/v1.1.sh dry-run [ARGS]   # validates the job with no runtime started
#   evals/frontierharness/v1.1.sh smoke [ARGS]     # one attempt of one task
#   evals/frontierharness/v1.1.sh run [ARGS]       # the published 62 tasks, 4 attempts each
#
# Unlike v1, a task is one Runta runtime, started by Harbor, with no container in it: Annie runs in the runtime,
# reaching the model through the proxy of the eval on its loopback, which sends every request to Baseten
# at the effort and the output limit of the study.
#
# With SANDBOX=docker a task is a container of the Docker of this host instead, started from the image of the task,
# and Annie reaches the model of any OpenAI-compatible endpoint directly, at her own settings:
# such a run costs no Runta nor Baseten, and does not compare with the leaderboard.
#
# Settings, from the environment:
#   SANDBOX      runta (default) or docker
#   RUNTA_MODEL_PROVIDER  the id or name of the managed model provider of Baseten in Runta, required to run in Runta
#   MODEL        the alias of the model in Runta, deepseek-v4.1-flash-1017 by default, see MODELS in the eval's run_baseten_eval.py
#   OPENAI_BASE_URL, OPENAI_MODEL, OPENAI_API_KEY   the endpoint and model in Docker, required there;
#                the endpoint must be reachable from a container, so host.docker.internal rather than localhost
#   ANNIE_EFFORT, ANNIE_MAX_TOKENS, ANNIE_PARALLELISM, ...   passed on to Annie, see honest_annie_adapter.py;
#                in Runta the proxy of the eval overrides the effort and the output limit;
#                in Docker ANNIE_PARALLELISM is 1 by default, the invoked cogitations stepping one at a time
#   ANNIE_CONSTITUTION  a constitution on this host, uploaded into each task, e.g. a variant to compare, see README.md
#   COMMIT       the commit of honest-annie to build, HEAD by default, which must be pushed to build in Runta
#   PLATFORM     of the containers of Docker, linux/amd64 by default, the one of the images of the tasks
#   CONCURRENCY  trials running at once, 16 by default in Runta, 2 in Docker
#   SMOKE_TASK   the glob of the task of smoke, */fix-git by default
#   JOB          the name of the job, <date>-honest-annie-<commit>-<model> by default, a new one for every run
# ARGS go to the launcher: --tasks GLOB..., --attempts N.
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
REPO_ROOT=$(cd "$HERE/../.." && pwd)
REPO_URL=https://github.com/xemantic/honest-annie
DATA="$HERE/data"
EVAL_REPO=https://github.com/frontier-harness-eval/eval.git
# the release of v1.1
EVAL_COMMIT=${EVAL_COMMIT:-84a29789534af5b316df642be279c23c84caa2e4}
WORKSPACE="$DATA/eval-v1.1"
DIST_DIR="$DATA/honest-annie-linux-x64"
SANDBOX=${SANDBOX:-runta}
PLATFORM=${PLATFORM:-linux/amd64}
if [ "$SANDBOX" = docker ]; then
  DIST_DIR="$DATA/honest-annie-$(echo "$PLATFORM" | tr / -)"
  # the name of the model in the names of the jobs
  MODEL=$(echo "${OPENAI_MODEL:-model}" | tr '/:' '--')
else
  [ "$SANDBOX" = runta ] || { echo "error: SANDBOX is runta or docker" >&2; exit 1; }
  MODEL=${MODEL:-deepseek-v4.1-flash-1017}
fi
COMMIT=$(git -C "$REPO_ROOT" rev-parse "${COMMIT:-HEAD}")
SHORT=${COMMIT:0:7}

die() { echo "error: $*" >&2; exit 1; }

# The Runta CLI answers on stdout, its errors included, shown only when it fails.
quiet() {
  local output
  output=$("$@" 2>&1) || { echo "$output" >&2; return 1; }
}

require_workspace() {
  [ -x "$WORKSPACE/.venv/bin/harbor" ] || die "no eval in $WORKSPACE, run: $0 setup"
}

setup() {
  for tool in uv git jq; do command -v "$tool" >/dev/null || die "$tool is not installed, see README.md"; done
  if [ "$SANDBOX" = docker ]; then
    docker info >/dev/null 2>&1 || die "docker is not reachable by $(id -un)"
  else
    command -v runta >/dev/null || die "runta is not installed, see README.md"
    runta ps >/dev/null || die "the runta CLI is not authenticated, run: runta login"
  fi
  [ -e "$WORKSPACE/.git" ] || git clone --quiet "$EVAL_REPO" "$WORKSPACE"
  git -C "$WORKSPACE" fetch --quiet origin
  git -C "$WORKSPACE" checkout --quiet --detach "$EVAL_COMMIT"
  (cd "$WORKSPACE" && uv sync --locked --quiet)
  # a custom agent of Harbor is any class importable by its Python
  local site
  site=$("$WORKSPACE/.venv/bin/python" -c 'import sysconfig; print(sysconfig.get_paths()["purelib"])')
  echo "$HERE" > "$site/honest_annie.pth"
  "$WORKSPACE/.venv/bin/python" -c 'import honest_annie_harbor; print("harbor agent:", honest_annie_harbor.HonestAnnie.import_path())'
  echo "eval ready: $WORKSPACE ($(git -C "$WORKSPACE" rev-parse --short HEAD), $("$WORKSPACE/.venv/bin/harbor" --version | tail -1))" >&2
}

# The distribution is native, and this host may be none of linux-x64, so it is built where the trials run.
build() {
  if [ "$SANDBOX" = docker ]; then build_in_docker; return; fi
  git -C "$REPO_ROOT" fetch --quiet origin
  [ -n "$(git -C "$REPO_ROOT" branch -r --contains "$COMMIT")" ] \
    || die "commit $SHORT is not pushed to origin, the runtime clones it from $REPO_URL"
  local runtime="fh-build-honest-annie-$SHORT"
  quiet runta run --name "$runtime" --cpus 4 --memory 8192 --disk-size-gib 32
  # shellcheck disable=SC2064
  trap "runta rm '$runtime' >/dev/null 2>&1 || true" EXIT
  local attempt
  for attempt in $(seq 30); do
    runta exec "$runtime" -- true >/dev/null 2>&1 && break
    # e.g. an organization with no credits left, which only the inspection of the runtime tells
    if [ "$attempt" = 30 ] || runta inspect "$runtime" --json 2>/dev/null | jq -e '.runtime.status == "error"' >/dev/null; then
      die "the runtime $runtime is not ready: $(runta inspect "$runtime" --json 2>/dev/null | jq -r '.failure_message // .runtime.status')"
    fi
    sleep 5
  done
  quiet runta cp "$HERE/install-harness.sh" "$runtime:/tmp/install-harness.sh"
  runta exec "$runtime" -- bash -lc "set -euo pipefail
    export DEBIAN_FRONTEND=noninteractive
    command -v git >/dev/null && command -v curl >/dev/null || { apt-get update -qq && apt-get install -y -qq git curl ca-certificates >/dev/null; }
    rm -rf /work/harness && mkdir -p /work && git clone --quiet $REPO_URL /work/harness
    cd /work/harness && git checkout --quiet $COMMIT
    ANNIE_REGISTER=0 bash /tmp/install-harness.sh"
  rm -rf "$DIST_DIR" && mkdir -p "$DIST_DIR"
  quiet runta cp "$runtime:/work/honest-annie/honest-annie-runtime.tar.gz" "$DIST_DIR/honest-annie-runtime.tar.gz"
  quiet runta cp "$runtime:/work/honest-annie/version.txt" "$DIST_DIR/version.txt"
  echo "distribution ready: $DIST_DIR/honest-annie-runtime.tar.gz, $(cat "$DIST_DIR/version.txt")" >&2
}

# The same build in a container of the platform of the tasks, of the commit as this clone has it, pushed or not.
build_in_docker() {
  docker info >/dev/null 2>&1 || die "docker is not reachable by $(id -un)"
  rm -rf "$DIST_DIR" && mkdir -p "$DIST_DIR"
  docker run --rm --platform "$PLATFORM" -v "$REPO_ROOT:/src:ro" -v "$DIST_DIR:/out" ubuntu:22.04 bash -c "set -euo pipefail
    export DEBIAN_FRONTEND=noninteractive
    apt-get update -qq && apt-get install -y -qq git curl ca-certificates binutils >/dev/null
    git config --global --add safe.directory '*'
    git clone --quiet /src /work/harness
    cd /work/harness && git checkout --quiet $COMMIT
    ANNIE_REGISTER=0 bash /src/evals/frontierharness/install-harness.sh
    cp /work/honest-annie/honest-annie-runtime.tar.gz /work/honest-annie/version.txt /out/"
  echo "distribution ready: $DIST_DIR/honest-annie-runtime.tar.gz, $(cat "$DIST_DIR/version.txt")" >&2
}

# The job of the eval's own suite, its environment, datasets and attempts kept, with honest-annie as its only harness.
job() {
  require_workspace
  if [ "${1:-}" != --dry-run ]; then
    [ -f "$DIST_DIR/honest-annie-runtime.tar.gz" ] || die "no distribution, run: $0 build"
    grep -q "($COMMIT)" "$DIST_DIR/version.txt" \
      || echo "warning: the distribution is of $(cat "$DIST_DIR/version.txt"), not of $SHORT" >&2
  fi
  export PROVIDER_STUB_KEY=${PROVIDER_STUB_KEY:-runta-secret-stub}
  export RUNTA_CONFIG=${RUNTA_CONFIG:-$HOME/.config/runta/config.toml}
  export ANNIE_DIST="$DIST_DIR/honest-annie-runtime.tar.gz" ANNIE_VERSION_FILE="$DIST_DIR/version.txt"
  if [ -n "${ANNIE_CONSTITUTION:-}" ]; then
    [ -f "$ANNIE_CONSTITUTION" ] || die "no constitution at $ANNIE_CONSTITUTION"
    # the launcher runs in the directory of the eval
    ANNIE_CONSTITUTION="$(cd "$(dirname "$ANNIE_CONSTITUTION")" && pwd)/$(basename "$ANNIE_CONSTITUTION")"
    export ANNIE_CONSTITUTION
  fi
  local job_name=${JOB:-$(date +%Y-%m-%d)-honest-annie-$SHORT}
  local concurrency=${CONCURRENCY:-16}
  if [ "$SANDBOX" = docker ]; then
    : "${OPENAI_BASE_URL:?set OPENAI_BASE_URL}" "${OPENAI_MODEL:?set OPENAI_MODEL}" "${OPENAI_API_KEY:?set OPENAI_API_KEY}"
    case "$OPENAI_BASE_URL" in *://localhost*|*://127.*)
      die "OPENAI_BASE_URL is the loopback of this host, which a container does not reach: name the host, e.g. host.docker.internal" ;;
    esac
    export OPENAI_BASE_URL OPENAI_MODEL OPENAI_API_KEY DOCKER_DEFAULT_PLATFORM="$PLATFORM"
    concurrency=${CONCURRENCY:-2}
    # an endpoint of one's own hardware is not assumed to serve the invoked cogitations of a task at once
    export ANNIE_PARALLELISM=${ANNIE_PARALLELISM:-1}
  fi
  # Harbor 0.24 keeps the dataset of a job with both its version and its ref, which it then refuses to read,
  # so a job cannot be resumed, nor run again under its name.
  if [ "${1:-}" != --dry-run ] && [ -e "$WORKSPACE/jobs/$job_name-$MODEL" ]; then
    die "the job $job_name-$MODEL exists, and Harbor cannot resume it: set another JOB, or remove $WORKSPACE/jobs/$job_name-$MODEL"
  fi
  (cd "$WORKSPACE" && SANDBOX="$SANDBOX" .venv/bin/python - "$HERE/annie.env" "$MODEL" "$job_name" "$concurrency" "$@" <<'LAUNCH'
import hashlib, json, os, subprocess, sys, tempfile
from pathlib import Path

sys.path.insert(0, os.getcwd())
from scripts import run_baseten_eval as launcher

settings_file, alias, prefix, concurrency, *args = sys.argv[1:]
dry_run = "--dry-run" in args
args = [arg for arg in args if arg != "--dry-run"]
options = {"--tasks": [], "--attempts": []}
current = None
for arg in args:
    if arg in options:
        current = options[arg]
    elif current is None:
        sys.exit(f"unknown argument {arg}")
    else:
        current.append(arg)

settings = {}
for line in Path(settings_file).read_text().splitlines():
    line = line.strip()
    if line and not line.startswith("#"):
        name, _, value = line.partition("=")
        settings[name] = os.environ.get(name, value)
# what the environment sets beyond annie.env, see PASSED_ON of the adapter
for name in ("ANNIE_PARALLELISM", "ANNIE_EFFORT", "ANNIE_TIME_LIMIT", "ANNIE_SKILLS", "ANNIE_REINFERENCES", "ANNIE_MAX_TOKENS"):
    if os.environ.get(name):
        settings[name] = os.environ[name]
if os.environ.get("ANNIE_CONSTITUTION"):
    # A variant to compare, which the adapter reads from the environment of this process, and uploads into each task.
    # Recorded in the config of the job under names of their own: Harbor sets the env of an agent over the one
    # of each command it executes, so ANNIE_CONSTITUTION here would replace the path in the task with the one on this host.
    constitution = Path(os.environ["ANNIE_CONSTITUTION"]).resolve(strict=True)
    settings["ANNIE_CONSTITUTION_VARIANT"] = str(constitution)
    settings["ANNIE_CONSTITUTION_VARIANT_SHA256"] = hashlib.sha256(constitution.read_bytes()).hexdigest()[:16]

suite = json.loads(launcher.SUITE.read_text())
suite["snippets"] = {}
suite["n_concurrent_trials"] = int(concurrency)
if os.environ["SANDBOX"] == "docker":
    # the containers of this host, with no proxy of the eval in them: the endpoint is reached as it is,
    # its key read by Harbor from the environment, never written into the config of the job
    suite["environment"] = {"type": "docker"}
    suite["agent_defaults"] = {
        "model_name": "openai/" + os.environ["OPENAI_MODEL"],
        "override_setup_timeout_sec": suite["agent_defaults"]["override_setup_timeout_sec"],
        "env": {"OPENAI_API_KEY": "${OPENAI_API_KEY}"},
    }
    endpoint = {"ANNIE_OPENAI_BASE_URL": os.environ["OPENAI_BASE_URL"], "ANNIE_OPENAI_MODEL": os.environ["OPENAI_MODEL"]}
    launcher.MODELS[alias] = os.environ["OPENAI_MODEL"]
else:
    # the proxy of the eval, on the loopback of the runtime, takes any name of the model, and no TLS
    endpoint = {"ANNIE_OPENAI_BASE_URL": suite["agent_defaults"]["env"]["OPENAI_BASE_URL"], "ANNIE_OPENAI_MODEL": "{alias}"}
suite["agents"] = [{
    "import_path": "honest_annie_harbor:HonestAnnie",
    "env": {
        **settings,
        **endpoint,
        "ANNIE_EGRESS_CA": "/nonexistent",
        "ANNIE_PYTHON_SETUP": "1",
        "ANNIE_DIST": os.environ["ANNIE_DIST"],
        "ANNIE_VERSION_FILE": os.environ["ANNIE_VERSION_FILE"],
    },
}]
with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as file:
    json.dump(suite, file)
launcher.SUITE = Path(file.name)

job = f"{prefix}-{alias}"
attempts = int(options["--attempts"][0]) if options["--attempts"] else None
config = launcher.job_config(alias, job, attempts, options["--tasks"])
launcher.JOBS.mkdir(exist_ok=True)
path = launcher.JOBS / f"{job}.config.json"
path.write_text(json.dumps(config, indent=2) + "\n")
os.unlink(file.name)
print(f"{job}: {launcher.MODELS[alias]}, {config['n_attempts']} attempts, {concurrency} at once, {path}", flush=True)
command = [str(launcher.HARBOR), "run", "-c", str(path), "--jobs-dir", str(launcher.JOBS)]
sys.exit(subprocess.call(command + (["--dry-run"] if dry_run else []), cwd=launcher.ROOT))
LAUNCH
  )
}

run() {
  [ "$SANDBOX" = docker ] || [ -n "${RUNTA_MODEL_PROVIDER:-}" ] || die "set RUNTA_MODEL_PROVIDER to the managed model provider of Baseten, see README.md"
  job "$@"
  echo "results: (cd $WORKSPACE && .venv/bin/harbor view jobs)" >&2
}

command=${1:-}
[ $# -gt 0 ] && shift
case "$command" in
  setup) setup ;;
  build) build ;;
  dry-run) RUNTA_MODEL_PROVIDER=${RUNTA_MODEL_PROVIDER:-none} job --dry-run "$@" ;;
  smoke) JOB=${JOB:-$(date +%Y-%m-%d)-honest-annie-$SHORT-smoke} run --tasks "${SMOKE_TASK:-*/fix-git}" --attempts 1 "$@" ;;
  run) run "$@" ;;
  *) sed -n '2,32p' "$0" | sed 's/^# \{0,1\}//'; exit 2 ;;
esac
