# Camel CLI TUI plugin

This module provides `camel tui`, the terminal dashboard for running Camel integrations, including the
F8 AI panel and the embedded MCP server (`camel tui --mcp`).

User documentation lives in the user manual: `docs/user-manual/modules/ROOT/pages/camel-jbang-tui.adoc`.

## Building

```bash
mvn install -DskipTests
```

installs the plugin JAR into the local Maven repository, which is what a locally built `camel` CLI picks up.
Restart `camel tui` afterwards.

## AI panel prompt size and local model performance

The F8 panel sends a static prefix (system prompt plus the schemas of the `tui_*` tools) with every request.
A local model pays for every token of it in prompt-processing time on every question, so its size is
guarded and measured by two tests in `src/test/java/org/apache/camel/dsl/jbang/core/commands/tui`.

### `AiPanelPromptBudgetTest` (always runs)

Builds the real system prompt and tool schemas for the `core` set (sent to local providers) and the
`full` set (sent to hosted providers) and fails when they exceed a budget of estimated tokens. It runs in
milliseconds, needs no model, and prints the breakdown:

```bash
mvn test -Dtest=AiPanelPromptBudgetTest
```

If a change genuinely needs more room, raise the budget in the same commit and explain why in the message.

### `AiPanelOllamaBenchmarkTest` (opt-in)

Sends the AI panel's real system prompt and tool schemas to a local Ollama in both `full` and `core` modes.
It runs three monitoring prompts plus two authoring prompts: one that must use the problem-level recipe index and
then `name=recipe:<id>`, and one that must use the named EIP sample path. The harness follows the tool-call loop and
executes the shared Camel authoring tools locally. For the problem-level case it extracts the final fenced YAML route
and validates that exact source with `camel_validate_source`. It records timings, selected tools and arguments,
selection paths, generated YAML and validation details in a JSON report under `target/`; the test fails when either
expected selection path is missed or the generated route is absent or invalid. It is skipped unless
`CAMEL_TUI_OLLAMA_BENCH` names the model to use.

Prerequisites:

1. Ollama installed natively (`brew install ollama` on macOS) and running: `ollama serve`
2. The model pulled, for example `ollama pull qwen3.6:35b-a3b`

Run from the Camel repository root:

```bash
CAMEL_TUI_OLLAMA_BENCH=qwen3.6:35b-a3b \
  ./mvnw -pl dsl/camel-jbang/camel-jbang-plugin-tui -Dtest=AiPanelOllamaBenchmarkTest test
```

`OLLAMA_HOST` overrides the server URL (default `http://localhost:11434`). The test measures prompt processing,
model loading, generation and wall-clock time across tool-call rounds. The JSON report is written to
`dsl/camel-jbang/camel-jbang-plugin-tui/target/ollama-recipe-benchmark-<model>-<timestamp>.json` and contains the
complete tool arguments, observed recipe-vs-EIP selection path, generated route, final answer and validator response.
Run the same model and command against separate commits to compare a prompt or tool-schema change; keep the hardware,
Ollama version and model tag constant when comparing timings.

The benchmark is deliberately opt-in because it requires a local model and can take several minutes. A missing model
or a model that chooses the wrong tool path, fails to produce fenced YAML, or produces a route rejected by the Camel
YAML validator is reported as a test failure; it is not silently counted as a pass.

### `AskOllamaRecipeBenchmarkTest` (opt-in)

Evaluates the shared authoring tools used by `camel ask` and the MCP server. Unlike the TUI AI-panel benchmark above,
this test uses the actual `AskTools` system prompt, the complete local-model core tool schema set and
`AskTools.executeTool` executor.
It exercises the two distinct recipe-selection paths and validates the generated YAML through the real
`camel_validate_source` tool.

The test uses Camel's existing `camel-test-infra-ollama` service. It reuses Ollama already running on the host, or
starts the existing Testcontainers Ollama service and pulls the selected model. It is skipped before creating the
service unless `CAMEL_TUI_OLLAMA_BENCH` is set, so normal builds do not start Docker or download a model.

Prerequisites:

- Either a native Ollama server, or Docker/Podman available to Testcontainers.
- A tool-calling model. `granite4:3b` is a small starting point; larger models can be selected for local evaluation.

Run from the Camel repository root (the `-am` flag builds the Test Infra dependency in the reactor):

```bash
CAMEL_TUI_OLLAMA_BENCH=granite4:3b \
  ./mvnw -pl dsl/camel-jbang/camel-jbang-plugin-tui -am \
    -Dtest=AskOllamaRecipeBenchmarkTest -Dsurefire.failIfNoSpecifiedTests=false test
```

`OLLAMA_HOST` overrides the host URL used for local-server detection (default `http://localhost:11434`). Pull the model
manually when using a native server (`ollama pull <model>`); Test Infra pulls it automatically when it starts a
container. For container GPU support, pass `-Dollama.container.enable.gpu=enabled` on a host with supported Docker GPU
access.

The report includes tool names and arguments, tool-call count, route-validation result, route size, prompt/cache and
generation tokens, prefill/decode rates, model load time and wall time. The problem-oriented scenario must first call
`camel_catalog_sample` without `name`, then retrieve
`name=recipe:file-polling-with-idempotent-repository`. The named-EIP scenario must call
`camel_catalog_sample name=idempotentConsumer kind=eip` directly, without requesting the recipe index. Both scenarios
must submit complete route content to `camel_validate_source`, receive `valid=true`, and return a final answer. The
harness executes only catalog and validation tools; it never writes files or runs unrelated CLI/runtime actions.

`CAMEL_TUI_RECIPE_EVAL_RUNS=3` repeats each scenario. The default minimum pass rate is 0.66; override it with
`CAMEL_TUI_RECIPE_EVAL_MIN_PASS_RATE` (for example, `1.0` to require every run to pass). Model output is stochastic,
so multiple runs are recommended when comparing prompt changes. Native Ollama is preferable for hardware performance
measurements; the container path is primarily a reproducible functional integration test.

### `ChaosRequestEvalTest` (opt-in)

The eval set of "describe the chaos you want" (`d` on the Chaos screen): 18 loose requests in
`src/test/resources/chaos-eval/requests.json`, such as "the order route should fail 5% of the time, or
when the country is spain", each with the rules it should become. Each request goes to a local model as
the AI panel sends it (its system prompt, the core tools and the chaos tools, and the question of
`ChaosAiPrompt.ofRequest`). camel-chaos answers `tui_chaos_check` over routes shaped like the chaos
demo; the rules the model adds or changes are recorded, as if the user confirmed them, and scored: each
expected rule must match one rule (its target, fault and options as regular expressions, `null` for an
option that must be absent, the texts of its `when=`), and no rule may be left over. It is skipped unless
`CAMEL_TUI_CHAOS_EVAL` names the model:

```bash
CAMEL_TUI_CHAOS_EVAL=qwen3.6:35b-mlx mvn test -Dtest=ChaosRequestEvalTest
```

`CAMEL_TUI_CHAOS_EVAL_RUNS=3` runs each request three times, `CAMEL_TUI_CHAOS_EVAL_ONLY=<id>` runs only
the requests whose id contains it, and `CAMEL_TUI_CHAOS_EVAL_VERBOSE=true` prints each tool call. It
measures a model and the prompt; it does not fail on a wrong answer. A line per request and a summary:

```
FAIL fail-or-spain             12.0s  2 calls  1 checks  14177 tok  rate=0.05, expected none in [route=orders error rate=0.05]
PASS stock-503                 13.0s  3 calls  1 checks  28456 tok  [endpoint=http://localhost:8765/stock error status=503 rate=0.2]
...
7 of 18 passed (39%), 11.1s and 4 tool calls on average
```

With `qwen3.6:35b-mlx` (Apple M4 Pro, 2026-11-07) single runs pass 6 or 7 of 18; one run of the same
prompt can differ from the next by several requests, so compare a change of the prompt over three runs.
The known rules of the catalog in the question took it from 3 to 6: timeouts, stalled routes, the polls
of a consumer and outages then come out right. What it still gets wrong: the same fault at two places
(the service and the route that calls it), a value of the examples (`rate=0.05`) in rules that did not
ask for one, `drop` for "cut in half" (`corrupt mode=truncate`), and a check repeated with the same
mistake.

The same figures are available live inside the TUI: `/context` in the F8 panel shows the prefix and
history size of the next request, and `/usage` the tokens and latency spent so far.
