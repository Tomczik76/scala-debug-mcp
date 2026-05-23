# contrapunctus-debug-mcp

An MCP server that lets Claude Code drive a Scala step debugger, designed for iterating on the contrapunctus analysis engine (key/modulation detection, chord identification, etc.) against the corpus benchmark suite.

## Motivating workflow

> "WTC Book 1 Fugue 5 measure 23: modulation to V should be detected but isn't. Why?"

1. Claude calls `debug_set_tracepoint` at the modulation detector entry, logging `(measure, keyCandidates.map(c => c.key -> c.score))`.
2. Claude calls `debug_launch_piece` for just that fugue (no full suite — too slow).
3. The piece runs end-to-end; the MCP server returns the full tracepoint log.
4. Claude reads the log and sees the V-key score is too low at measure 23.
5. Claude calls `debug_set_breakpoint` at the score-aggregation function, conditional on `measure == 23`, and re-launches.
6. At the stop, Claude calls `debug_evaluate` to probe candidate scores under different weightings.
7. Claude edits the heuristic, re-launches. Confirm the fix didn't regress other pieces by running the full benchmark suite (no debugger).

The win over "edit println, recompile, rerun" is roughly 10×: one warm session, structured trace data, expression evaluation against live state.

## Tool surface

All tools speak through one persistent debug session.

### Lifecycle
- `debug_launch_piece(corpus_path, test_filter?, breakpoints?, tracepoints?)` — launch one piece with debugger attached, returns initial stop info (or trace log if no breakpoints).
- `debug_continue()` — resume until next stop or termination.
- `debug_terminate()` — kill the debuggee, free the session.

### Inspection
- `debug_inspect(frame?, evaluate?)` — at the current stop, return stack frames + locals + arbitrarily evaluated expressions. One call, dense return.
- `debug_evaluate(expression, frame?)` — run a Scala expression against live runtime state. The killer feature for testing hypothesis fixes without recompiling.

### Stepping
- `debug_step(kind, until?)` — `over` | `into` | `out`. The optional `until` is a predicate expression that's evaluated at each stop, looping silently until it returns true. Replaces N round-trips for "step until measure == 24".

### Breakpoints & tracepoints
- `debug_set_breakpoint(file, line, condition?, hit_condition?)` — stops execution. Returns the actual bound line (may differ from requested due to inlining).
- `debug_set_tracepoint(file, line, log_expressions)` — does NOT stop execution; evaluates expressions and appends to trace log each time hit. Way faster than stop/inspect/continue for many-iteration debugging.
- `debug_get_trace_log()` — return accumulated tracepoint data as structured JSON.
- `debug_clear_breakpoints()` — fresh start.

## Architecture

```
┌───────────────────────┐    JSON-RPC over stdio
│ Claude Code           │ ◄─────────────────────────┐
└───────────────────────┘                           │
                                                    ▼
                                       ┌────────────────────────┐
                                       │ contrapunctus-debug-mcp│
                                       │ (this project)         │
                                       │                        │
                                       │  ┌──────────────────┐  │
                                       │  │ MCP server (TS-  │  │
                                       │  │ shaped JSON-RPC) │  │
                                       │  └────────┬─────────┘  │
                                       │           │            │
                                       │  ┌────────▼─────────┐  │
                                       │  │ Session +        │  │
                                       │  │ DapClient        │  │
                                       │  └────────┬─────────┘  │
                                       └───────────┼────────────┘
                                                   │ DAP
                                                   ▼
                                       ┌────────────────────────┐
                                       │ scala-debug-adapter    │
                                       │ (subprocess)           │
                                       └───────────┬────────────┘
                                                   │ JDWP
                                                   ▼
                                       ┌────────────────────────┐
                                       │ Test JVM running       │
                                       │ corpus analysis        │
                                       └────────────────────────┘
```

## Status

**Working end-to-end:**
- ✅ MCP stdio server (initialize, tools/list, tools/call)
- ✅ JDI-based debugger client (attach via JDWP, event pump, deferred breakpoint binding via ClassPrepareEvent)
- ✅ JVM launcher (spawn target with `-agentlib:jdwp=...,suspend=y`)
- ✅ `debug_launch_piece` with `main_class` + `classpath` — launches, attaches, applies initial breakpoints/tracepoints, runs
- ✅ `debug_set_breakpoint` — line-level breakpoints with deferred binding for classes not yet loaded
- ✅ `debug_set_tracepoint` — log named local variables (or `this`-fields) on each hit without stopping; values via `.toString()` on the debuggee
- ✅ `debug_inspect` — file/line/method + locals + stack at current stop
- ✅ `debug_continue` — resume to next stop or termination, blocking up to 120s
- ✅ `debug_get_trace_log` — structured JSON, paginated, file/ordinal filters
- ✅ `debug_clear_breakpoints`, `debug_terminate`

**Stubbed (next iterations):**
- ⬜ Arbitrary Scala expression evaluation — needs scala-debug-adapter or scala-3-evaluator integration. Until then, `log_expressions` entries must be local variable names, and `debug_evaluate` returns a stub.
- ⬜ `debug_step` (over/in/out/until) — needs `EventRequestManager.createStepRequest` wiring + the `until`-predicate loop. Use `debug_continue` for now.
- ⬜ Breakpoint conditions / hit counts — schema present but ignored, pending expression eval.
- ⬜ `corpus_path` mode — automated mapping from "wtc1/fugue5" → (main_class, classpath, test_filter) by reading `.bloop/*.json`. Today, pass `main_class` + `classpath` explicitly.

## Smoke-tested scenarios

A tiny Java target (`SmokeTarget.java`, loops 5x with `i`, `doubled`, `sum`, `label` locals) verifies the full pipeline:

**Tracepoint scenario** — launch with one tracepoint, log 4 variables per iteration. Result: 5 ordered entries, each with all 4 variables stringified correctly.

**Breakpoint scenario** — launch with one breakpoint. Stops at iteration 1 (`i=1, sum=2`), inspect, continue, stops at iteration 2 (`i=2, sum=6`), inspect.

Both flows pass on JDK 21 with the JdiClient in [src/main/scala/.../jdi/](src/main/scala/contrapunctus/debugmcp/jdi/).

## Known gotchas (and why they bit during development)

- **ClassPrepareEvent suspend policy MUST be SUSPEND_ALL.** With SUSPEND_NONE, the VM races ahead while our handler binds the breakpoint, and we miss early iterations. The first 3 of 5 iterations were missed before this fix.
- **`locationsOfLine(N)` can return multiple locations.** Javac/scalac emit multiple line entries for string-concat-heavy lines and lambda lifting. Binding to all of them produces N hits per source-line execution. We bind only to `locs.head` to get one hit per logical line.
- **`invokeMethod` for `.toString()` must use `INVOKE_SINGLE_THREADED`.** Otherwise other suspended threads can deadlock if they hold locks the toString implementation needs.

## Connecting to Claude Code

Once built:

```jsonc
// .mcp.json or ~/.claude/mcp.json
{
  "mcpServers": {
    "contrapunctus-debug": {
      "command": "sbt",
      "args": ["--no-colors", "-Dsbt.log.noformat=true", "run"],
      "cwd": "/path/to/contrapunctus-debug-mcp"
    }
  }
}
```

For production use, package as a native image or assembly jar so startup is fast.

## Why not just use sbt + println debugging?

You can. But:

- Each iteration costs sbt cold-start time (10-30s) and full recompile.
- Adding `println(s"key=$key score=$score")` mid-algorithm requires code edits per probe.
- Numeric output dumps into terminal as wall of text, no structure.
- Can't probe "what if this weight were 0.5?" without editing and re-running.

Tracepoints + `debug_evaluate` solve all four. The MCP server is the glue that makes them accessible to Claude as one cohesive interface.

## Why a separate repo from contrapunctus?

The MCP server isn't contrapunctus-specific — it debugs any Scala JVM code via DAP. It only *happens* to be tuned for corpus benchmark workflows in its tool naming and docs. Keeping it separate avoids polluting the contrapunctus build with debugger infrastructure dependencies.
