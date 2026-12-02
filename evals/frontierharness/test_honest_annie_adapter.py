# python3 -m unittest discover evals/frontierharness
import asyncio
import json
import shlex
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace

import honest_annie_adapter as adapter


def inferences(*tokens, initiated=("2026-11-05T10:00:00Z",), costs=None):
    """An inferences.json in the layout honest-annie writes, see CogitationRecorder, the costs given only when known."""
    return json.dumps({
        "inferences": [
            {"enunciation": f"00{i}", "initiated": initiated[i], "model": "kimi-k3", "provider": "api.fireworks.ai",
             "tokens": t, "total": sum(t.values()), **({"cost": costs[i]} if costs else {}), "stop": None}
            for i, t in enumerate(tokens)
        ],
        "invoked": {},
        "total": {},
    })


def recording(costs=False):
    """A cogitation invoking another one, which was initiated between the two inferences of its invoker,
    its inferences costing 0.1, 0.02 and 0.003 when the costs are known."""
    root = Path(tempfile.mkdtemp())
    cogitation = root / "2026-11-05T10-00-00.000000Z"
    invoked = cogitation / "003-1-2026-11-05T10-00-30.000000Z"
    invoked.mkdir(parents=True)
    (cogitation / "inferences.json").write_text(inferences(
        {"input": 1000, "cacheRead": 0, "output": 200, "reasoning": 50},
        {"input": 100, "cacheRead": 1200, "output": 300},
        initiated=("2026-11-05T10:00:00Z", "2026-11-05T10:01:00Z"),
        costs=("0.1", "0.02") if costs else None,
    ))
    (invoked / "inferences.json").write_text(inferences(
        {"input": 400, "cacheRead": 600, "cacheWrite1h": 10, "output": 40},
        initiated=("2026-11-05T10:00:30Z",),
        costs=("0.003",) if costs else None,
    ))
    return root


class EndpointTest(unittest.TestCase):

    def test_resolves_fireworks_route_to_its_openai_compatible_endpoint(self):
        # when
        endpoint = adapter.resolve_endpoint("fireworks_ai/accounts/fireworks/models/kimi-k3", {})

        # then
        self.assertEqual(endpoint, adapter.Endpoint(
            base_url="https://api.fireworks.ai/inference/v1",
            model="accounts/fireworks/models/kimi-k3",
            key_env="FIREWORKS_API_KEY",
        ))
        self.assertEqual(endpoint.host, "api.fireworks.ai")

    def test_resolves_custom_route_from_overrides(self):
        # when
        endpoint = adapter.resolve_endpoint("openai/kimi-k3", {
            "ANNIE_OPENAI_BASE_URL": "https://gateway.example:8443/v1",
            "ANNIE_API_KEY_ENV": "MY_GATEWAY_API_KEY",
        })

        # then
        self.assertEqual(endpoint.model, "openai/kimi-k3")
        self.assertEqual(endpoint.key_env, "MY_GATEWAY_API_KEY")
        self.assertEqual(endpoint.host, "gateway.example")

    def test_resolves_anthropic_route_to_the_claude_api(self):
        # when
        endpoint = adapter.resolve_endpoint("anthropic/claude-sonnet-5-5", {})

        # then
        self.assertEqual(endpoint, adapter.Endpoint(
            base_url="https://api.anthropic.com",
            model="claude-sonnet-5-5",
            key_env="ANTHROPIC_API_KEY",
            anthropic=True,
        ))
        self.assertEqual(endpoint.host, "api.anthropic.com")

    def test_refuses_unknown_route_without_base_url(self):
        # when / then
        with self.assertRaises(ValueError):
            adapter.resolve_endpoint("openai/kimi-k3", {})


class UsageTest(unittest.TestCase):

    def test_reads_every_inference_of_the_tree_in_the_order_initiated(self):
        # when
        calls = adapter.read_calls(recording())

        # then
        self.assertEqual([c["initiated"] for c in calls], [
            "2026-11-05T10:00:00Z", "2026-11-05T10:00:30Z", "2026-11-05T10:01:00Z"
        ])
        self.assertEqual(calls[0]["output_tokens"], 250)  # the reasoning is output too
        self.assertEqual(calls[1]["cache_write_tokens"], 10)

    def test_totals_count_the_cached_input_as_input(self):
        # when
        totals = adapter.usage_totals(adapter.read_calls(recording()))

        # then
        self.assertEqual(totals, {
            "n_input_tokens": 1000 + 100 + 1200 + 400 + 600 + 10,
            "n_cache_tokens": 1800,
            "n_output_tokens": 250 + 300 + 40,
            "cache_write_tokens": 10,
            "calls": 3,
        })

    def test_calls_are_written_in_the_format_of_the_hermes_parser(self):
        # given
        calls = adapter.read_calls(recording())

        # when
        first = json.loads(adapter.calls_jsonl(calls).splitlines()[0])

        # then the hermes parser of the eval reads fresh input_tokens and the cache_read_tokens apart
        self.assertEqual((first["input_tokens"], first["cache_read_tokens"], first["output_tokens"]), (1000, 0, 250))

    def test_populates_the_agent_context(self):
        # given
        context = SimpleNamespace(n_input_tokens=None, n_cache_tokens=None, n_output_tokens=None, metadata=None)

        # when
        adapter.populate(context, adapter.read_calls(recording()))

        # then
        self.assertEqual((context.n_input_tokens, context.n_cache_tokens, context.n_output_tokens), (3310, 1800, 590))
        self.assertEqual(context.metadata["honest_annie"]["cogitations"], 2)

    def test_populates_the_cost_of_the_agent_context_when_every_inference_has_one(self):
        # given
        context = SimpleNamespace(n_input_tokens=None, n_cache_tokens=None, n_output_tokens=None, cost_usd=None, metadata=None)

        # when
        adapter.populate(context, adapter.read_calls(recording(costs=True)))

        # then the costs are summed exactly, as decimals
        self.assertEqual(context.cost_usd, 0.123)

    def test_leaves_the_cost_of_the_agent_context_unknown_when_an_inference_has_none(self):
        # given
        context = SimpleNamespace(n_input_tokens=None, n_cache_tokens=None, n_output_tokens=None, cost_usd=None, metadata=None)
        root = recording(costs=True)
        (next(root.rglob("003-1-*")) / "inferences.json").write_text(inferences({"input": 1}))

        # when
        adapter.populate(context, adapter.read_calls(root))

        # then
        self.assertIsNone(context.cost_usd)

    def test_leaves_the_context_empty_without_a_recording(self):
        # given
        context = SimpleNamespace(n_input_tokens=None, n_cache_tokens=None, n_output_tokens=None, metadata=None)

        # when
        adapter.populate(context, adapter.read_calls(Path(tempfile.mkdtemp())))

        # then
        self.assertIsNone(context.n_input_tokens)


class FakeEnvironment:
    """The environment of Harbor and Pier as the agent uses it, recording what it is asked to do."""

    def __init__(self, return_code=0, proxy=None, hangs=False):
        self.hangs = hangs
        self.commands = []
        self.uploads = []
        self.return_code = return_code
        if proxy:
            self.agent_process_env = lambda env: {**env, "HTTPS_PROXY": proxy}

    async def exec(self, command, cwd=None, env=None, timeout_sec=None, user=None):
        self.commands.append((command, env, user))
        if self.hangs and "bin/honest-annie" in command:
            await asyncio.Event().wait()
        return SimpleNamespace(return_code=self.return_code if "bin/honest-annie" in command else 0,
                               stdout="", stderr="")

    async def upload_file(self, source_path, target_path):
        self.uploads.append((Path(source_path).read_bytes(), target_path))

    async def download_dir(self, source_dir, target_dir):
        raise FileNotFoundError(source_dir)


class Agent(adapter.HonestAnnieAgent):

    def __init__(self, logs_dir, env):
        self.logs_dir = logs_dir
        self.model_name = "fireworks_ai/accounts/fireworks/models/kimi-k3"
        self._extra_env = env


class AgentTest(unittest.TestCase):

    def test_runs_annie_on_the_instruction_against_the_endpoint_of_the_model(self):
        # given
        environment = FakeEnvironment(proxy="http://agent:token@pier-egress-proxy:8080")
        agent = Agent(Path(tempfile.mkdtemp()), {"FIREWORKS_API_KEY": "runta-secret-stub", "ANNIE_TOKEN_BUDGET": "3000000",
                                                  "ANNIE_TIME_LIMIT": "5100", "ANNIE_CACHE_TTL": "1h",
                                                  "ANNIE_FALLBACK_MODEL": "claude-opus-5"})
        context = SimpleNamespace(n_input_tokens=None, n_cache_tokens=None, n_output_tokens=None, metadata=None)

        # when
        asyncio.run(agent.run("Fix the failing test.", environment, context))

        # then
        self.assertEqual(environment.uploads, [(b"Fix the failing test.", "/installed-agent/instruction.md")])
        command, env, user = environment.commands[-1]
        self.assertIn("/installed-agent/honest-annie/bin/honest-annie \"$(cat /installed-agent/instruction.md)\"", command)
        self.assertIsNone(user)  # the default user of the task, not root
        self.assertEqual(env["OPENAI_BASE_URL"], "https://api.fireworks.ai/inference/v1")
        self.assertEqual(env["OPENAI_MODEL"], "accounts/fireworks/models/kimi-k3")
        self.assertEqual(env["OPENAI_API_KEY"], "runta-secret-stub")
        self.assertEqual(env["ANNIE_TOKEN_BUDGET"], "3000000")
        self.assertEqual(env["ANNIE_TIME_LIMIT"], "5100")
        self.assertEqual(env["ANNIE_CACHE_TTL"], "1h")
        self.assertEqual(env["ANNIE_FALLBACK_MODEL"], "claude-opus-5")
        self.assertEqual(env["HTTPS_PROXY"], "http://agent:token@pier-egress-proxy:8080")

    def test_runs_annie_under_the_constitution_given_on_the_runner_host(self):
        # given
        constitution = Path(tempfile.mkdtemp()) / "constitution.md"
        constitution.write_text("Delegate.")
        environment = FakeEnvironment()
        agent = Agent(Path(tempfile.mkdtemp()), {"FIREWORKS_API_KEY": "stub", "ANNIE_CONSTITUTION": str(constitution)})
        context = SimpleNamespace(n_input_tokens=None, n_cache_tokens=None, n_output_tokens=None, metadata=None)

        # when
        asyncio.run(agent.run("Fix the failing test.", environment, context))

        # then
        self.assertIn((b"Delegate.", "/installed-agent/constitution.md"), environment.uploads)
        _, env, _ = environment.commands[-1]
        self.assertEqual(env["ANNIE_CONSTITUTION"], "/installed-agent/constitution.md")

    def test_runs_annie_against_claude_for_an_anthropic_route(self):
        # given
        environment = FakeEnvironment()
        agent = Agent(Path(tempfile.mkdtemp()), {"ANTHROPIC_API_KEY": "sk-ant-test"})
        agent.model_name = "anthropic/claude-sonnet-5-5"
        context = SimpleNamespace(n_input_tokens=None, n_cache_tokens=None, n_output_tokens=None, metadata=None)

        # when
        asyncio.run(agent.run("Fix the failing test.", environment, context))

        # then
        _, env, _ = environment.commands[-1]
        self.assertEqual(env["ANTHROPIC_MODEL"], "claude-sonnet-5-5")
        self.assertEqual(env["ANTHROPIC_API_KEY"], "sk-ant-test")
        self.assertEqual(env["ANTHROPIC_BASE_URL"], "https://api.anthropic.com")
        self.assertNotIn("OPENAI_MODEL", env)
        self.assertNotIn("OPENAI_API_KEY", env)

    def test_records_the_usage_of_annie_timed_out_by_the_runner(self):
        # given
        logs_dir = Path(tempfile.mkdtemp())
        (logs_dir / "cogitations").symlink_to(recording(), target_is_directory=True)
        agent = Agent(logs_dir, {"FIREWORKS_API_KEY": "stub"})
        context = SimpleNamespace(n_input_tokens=None, n_cache_tokens=None, n_output_tokens=None, metadata=None)

        async def timed_out():
            await asyncio.wait_for(agent.run("Fix it.", FakeEnvironment(hangs=True), context), timeout=0.5)

        # when
        with self.assertRaises(TimeoutError):
            asyncio.run(timed_out())

        # then what the trial spent before the runner cancelled it is reported, rather than nothing
        self.assertEqual(context.n_input_tokens, 3310)

    def test_raises_when_annie_crashes(self):
        # given
        agent = Agent(Path(tempfile.mkdtemp()), {"FIREWORKS_API_KEY": "stub"})
        context = SimpleNamespace(n_input_tokens=None, n_cache_tokens=None, n_output_tokens=None, metadata=None)

        # when / then
        with self.assertRaises(RuntimeError):
            asyncio.run(agent.run("Fix it.", FakeEnvironment(return_code=1), context))

    def test_refuses_to_run_without_the_key_of_the_provider(self):
        # given
        agent = Agent(Path(tempfile.mkdtemp()), {"ANNIE_EGRESS_CA": "/nonexistent/runta-egress.crt"})

        # when / then
        with self.assertRaises(RuntimeError):
            agent.process_env(FakeEnvironment())

    def test_sends_the_stub_without_the_key_behind_the_runta_egress(self):
        # given the egress CA of Runta, whose rule injects the key, while the runtime has no stub variable
        ca = Path(tempfile.mkdtemp()) / "runta-egress.crt"
        ca.write_text("CA")
        agent = Agent(Path(tempfile.mkdtemp()), {"ANNIE_EGRESS_CA": str(ca)})

        # when
        env = agent.process_env(FakeEnvironment())

        # then
        self.assertEqual(env["OPENAI_API_KEY"], "runta-secret-stub")

    def test_install_trusts_the_egress_ca_in_the_bundled_java_runtime(self):
        # when
        command = adapter.install_command("/installed-agent/honest-annie.tar.gz", "/installed-agent/egress-ca.crt")

        # then
        self.assertIn("--strip-components=1", command)
        self.assertIn("runtime/bin/keytool -importcert -noprompt -cacerts", command)

    def test_install_replaces_the_egress_ca_the_java_runtime_already_trusts(self):
        # when
        command = adapter.install_command("/installed-agent/honest-annie.tar.gz", "/installed-agent/egress-ca.crt")

        # then the import, failing on an existing alias, follows deleting it, whose failure is ignored
        delete = command.index("keytool -delete -cacerts -storepass changeit -alias runta-egress")
        self.assertLess(delete, command.index("keytool -importcert"))
        self.assertIn("|| true", command[delete:command.index("keytool -importcert")])

    def test_prepares_the_python_of_the_intents_with_the_jep_of_the_distribution(self):
        # when
        command = adapter.python_install_command()

        # then
        self.assertIn(f"python3 -m venv {adapter.PYTHON_VENV}", command)
        self.assertIn(f"{adapter.PYTHON_VENV}/bin/pip install", command)
        self.assertIn(f"jep=={adapter.JEP_VERSION}", command)
        # the version of the org.ninia:jep library of the distribution
        versions = (Path(__file__).parents[2] / "gradle" / "libs.versions.toml").read_text()
        self.assertIn(f'jep = "{adapter.JEP_VERSION}"', versions)

    def test_prepares_the_python_of_the_intents_purging_only_the_packages_it_installed(self):
        # when
        command = adapter.python_install_command()

        # then the packages of the task image stay, e.g. never removed by autoremove
        self.assertNotIn("autoremove", command)
        self.assertLess(command.index("dpkg-query"), command.index("apt-get install"))
        self.assertLess(command.index("apt-get install"), command.index("apt-get purge"))

    def test_prepares_the_python_of_the_intents_at_setup_when_asked_to(self):
        # given a runner whose setup still reaches the network, e.g. Harbor in a Runta runtime
        dist = Path(tempfile.mkdtemp()) / "honest-annie-runtime.tar.gz"
        dist.write_bytes(b"distribution")
        environment = FakeEnvironment()
        agent = Agent(Path(tempfile.mkdtemp()), {"ANNIE_DIST": str(dist), "ANNIE_EGRESS_CA": "/nonexistent",
                                                  "ANNIE_PYTHON_SETUP": "1"})

        # when
        asyncio.run(agent.setup(environment))

        # then
        prepared = [(command, user) for command, _, user in environment.commands if "jep==" in command]
        # by bash, whose process substitution the command uses, whatever shell the environment executes with,
        # into the virtual environment of the task, when it has one, as that is the Python Annie embeds then
        self.assertEqual(prepared, [(f"bash -c {shlex.quote(adapter.python_install_command(task_venv=True))}", "root")])
        # and what came of it is kept with the setup of the trial
        self.assertIn("the Python of the intents:", (agent.logs_dir / "setup" / "honest-annie-install.txt").read_text())

    def test_prepares_the_python_of_the_intents_in_the_virtual_environment_of_the_task(self):
        # when
        command = adapter.python_install_command(task_venv=True)

        # then jep is installed into the VIRTUAL_ENV of the task image, whose packages the intents then import,
        # and into a virtual environment of its own only when the task has none
        self.assertIn('venv="${VIRTUAL_ENV:-}"', command)
        self.assertLess(command.index('venv="${VIRTUAL_ENV:-}"'), command.index(f"venv={adapter.PYTHON_VENV} && python3 -m venv"))
        self.assertIn(f'"$venv/bin/python" -m pip install --quiet --disable-pip-version-check jep=={adapter.JEP_VERSION}', command)
        # a virtual environment of uv has no pip
        self.assertIn(f'uv pip install --quiet --python "$venv/bin/python" jep=={adapter.JEP_VERSION}', command)
        # what building jep needs, and the image may lack, is purged with the JDK afterwards
        self.assertLess(command.index("gcc"), command.index("apt-get purge"))
        self.assertLess(command.index("python3-dev"), command.index("apt-get purge"))
        self.assertIn('find_spec("jep")', command)

    def test_keeps_the_python_library_jep_is_linked_to_when_purging_what_built_it(self):
        # when
        command = adapter.python_install_command(task_venv=True)

        # then the package of libpython, installed with the headers and purged with them, is installed again,
        # and jep is checked to load its libraries, as the Python of the intents is unavailable without it
        keep = command.index("keep=$(ldd")
        purge = command.index("apt-get purge")
        again = command.index("--no-install-recommends $keep")
        self.assertLess(keep, purge)
        self.assertLess(purge, again)
        self.assertLess(again, command.index("! ldd \"$so\" | grep -q 'libpython.*not found'"))

    def test_links_the_python_library_under_the_name_jep_opens_it_by(self):
        # when
        command = adapter.python_install_command(task_venv=True)

        # then the unversioned name, e.g. libpython3.12.so, a link of the purged headers package,
        # which jep opens to share the symbols of Python with the extension modules, e.g. numpy, exists again
        again = command.index("--no-install-recommends $keep")
        link = command.index('ln -s "$lib" "${lib%%.so*}.so"')
        self.assertLess(again, link)
        self.assertIn('[ -e "${lib%%.so*}.so" ] ||', command)

    def test_prepares_the_python_of_the_intents_apart_from_the_task_at_build_time(self):
        # when
        command = adapter.python_install_command()

        # then, as before, for Pier
        self.assertNotIn("VIRTUAL_ENV", command)

    def test_leaves_the_python_of_the_intents_to_the_image_of_the_task_by_default(self):
        # given
        dist = Path(tempfile.mkdtemp()) / "honest-annie-runtime.tar.gz"
        dist.write_bytes(b"distribution")
        environment = FakeEnvironment()
        agent = Agent(Path(tempfile.mkdtemp()), {"ANNIE_DIST": str(dist), "ANNIE_EGRESS_CA": "/nonexistent"})

        # when
        asyncio.run(agent.setup(environment))

        # then
        self.assertFalse([command for command, _, _ in environment.commands if "jep==" in command])

    def test_runs_annie_with_the_python_prepared_at_build_time(self):
        # given
        agent = Agent(Path(tempfile.mkdtemp()), {"FIREWORKS_API_KEY": "key"})

        # when
        env = agent.process_env(FakeEnvironment())

        # then
        self.assertEqual(env["ANNIE_PYTHON_VENV"], adapter.PYTHON_VENV)


if __name__ == "__main__":
    unittest.main()
