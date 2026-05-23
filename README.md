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

- ✅ MCP stdio server skeleton (initialize, tools/list, tools/call)
- ✅ Tool definitions with input schemas
- ⬜ DAP client (scala-debug-adapter subprocess + protocol)
- ⬜ Session lifecycle (launch test JVM, attach, manage breakpoints)
- ⬜ Tracepoint emulation (DAP "logMessage" on breakpoint + capture into trace log)
- ⬜ `until`-predicate stepping (stepLoop in MCP server, not exposed to user)
- ⬜ Corpus integration (mapping `corpus_path` → sbt test invocation)

The tools currently return placeholder responses describing what they'd do. Run the server with `sbt run` and connect via any MCP client (e.g., add to `.mcp.json` in Claude Code's config).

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
