# scala-debug-mcp

An MCP server that lets [Claude Code](https://claude.com/claude-code) (or any MCP client) drive a JVM step debugger. Aimed at iterating on Scala — especially algorithmic / heuristic code where you want to watch decisions get made across many inputs — but works for any JVM language that has line debug info (Scala 2 + 3, Java, Kotlin, etc.).

The model is **tracepoint-first**: instead of stop / inspect / step, you set tracepoints that log named variables on each hit without stopping execution. One launch produces the full decision trace, which the LLM can then read holistically. Traditional breakpoints work too when you want to stop and probe.

## Why

LLM debugging loops with vanilla print-debugging are slow:

1. Edit code to add `println(...)` at the candidate spot
2. Recompile (cold sbt = 30s+ on a real project)
3. Run, scroll terminal, grep
4. Realize you want another value, GOTO 1

With this server it's:

1. Set a tracepoint with named variables — no code edit
2. Launch the target — one warm session, structured trace returned
3. Add / move / remove tracepoints without recompiling
4. Read the trace as JSON, not console scrollback

Tracepoints + structured returns are where this earns its keep. Stop-and-step still exists for the cases where you genuinely need to pause and probe object graphs.

## Tool surface

All ten tools speak through one persistent debug session. Single-session by design — Claude rarely needs parallel debuggers, and the simplification (no session IDs in every call) is worth it.

### Lifecycle
- `debug_launch(main_class, classpath, args?, jvm_args?, cwd?, breakpoints?, tracepoints?)` — spawn a JVM with JDWP, attach, apply initial breakpoints/tracepoints in the same call, resume. Returns the first stop snapshot or completion + trace size.
- `debug_continue()` — resume until next stop or termination. Blocks up to 120s.
- `debug_terminate()` — kill the debuggee, free the session.

### Inspection
- `debug_inspect(frame_index?)` — at the current stop, return frame info (file, line, method), locals, and the full stack. One call, dense JSON return — designed for low context cost.
- `debug_evaluate(expression, frame_index?)` — *stub.* Pending scala-debug-adapter integration for arbitrary Scala expression eval. Use `debug_inspect` for variable lookup today.

### Stepping
- `debug_step(kind, until?)` — *stub.* `over`/`into`/`out` + optional `until` predicate. Pending wire-up. Use `debug_continue` for now.

### Breakpoints & tracepoints
- `debug_set_breakpoint(file, line, condition?, hit_condition?)` — stops execution. Matched by source-file basename against JDI `sourceName`. Deferred binding via `ClassPrepareEvent` when the class isn't loaded yet.
- `debug_set_tracepoint(file, line, log_expressions)` — does NOT stop. Captures named local variables (or fields on `this`) and appends to the trace log. Way faster than stop/inspect/continue for many-iteration debugging.
- `debug_get_trace_log(limit?, offset?, file_filter?, since_ordinal?)` — return accumulated tracepoint output as structured JSON, paginated.
- `debug_clear_breakpoints()` — fresh start. Trace log preserved (use `debug_terminate` to fully reset).

## How it works

```
┌─────────────────┐    JSON-RPC over stdio
│   MCP client    │ ◄─────────────────────────┐
│ (Claude Code)   │                           │
└─────────────────┘                           │
                                              ▼
                                  ┌────────────────────────┐
                                  │   scala-debug-mcp      │
                                  │                        │
                                  │  ┌──────────────────┐  │
                                  │  │   MCP server     │  │
                                  │  │  (JSON-RPC)      │  │
                                  │  └────────┬─────────┘  │
                                  │           │            │
                                  │  ┌────────▼─────────┐  │
                                  │  │  Session +       │  │
                                  │  │  JdiClient       │  │
                                  │  └────────┬─────────┘  │
                                  └───────────┼────────────┘
                                              │ JDWP
                                              ▼
                                  ┌────────────────────────┐
                                  │ Target JVM (debuggee)  │
                                  │ launched with          │
                                  │ -agentlib:jdwp=...     │
                                  └────────────────────────┘
```

Uses **JDI** (Java Debug Interface, built into the JDK) directly — no external debug-adapter dependency. Trade-off vs scala-debug-adapter + DAP:

- ✅ No external deps; works anywhere a JDK 21+ runs.
- ✅ Same debugger primitives — breakpoints, locals, evaluate.
- ❌ No arbitrary Scala expression evaluation. Variables only.
- ❌ No automatic source-file/inline mapping for inlined methods.

If you want expression eval and richer Scala-3 source mapping later, swap the JDI layer for scala-debug-adapter — the MCP tool surface stays unchanged.

## Quick start

```bash
git clone https://github.com/<you>/scala-debug-mcp
cd scala-debug-mcp
sbt compile
```

Wire into Claude Code via `.mcp.json` or `~/.claude/mcp.json`:

```jsonc
{
  "mcpServers": {
    "scala-debug": {
      "command": "sbt",
      "args": ["--no-colors", "-Dsbt.log.noformat=true", "run"],
      "cwd": "/absolute/path/to/scala-debug-mcp"
    }
  }
}
```

(For production, package as an assembly jar so startup is fast — `sbt assembly`, then run `java -jar`. The sbt-fronted command is fine for local iteration.)

### Smoke test

A tiny Java target verifies the full pipeline. Compile it with debug info:

```bash
cat > /tmp/SmokeTarget.java <<'EOF'
public class SmokeTarget {
  public static void main(String[] args) throws InterruptedException {
    int sum = 0;
    String label = "trace";
    for (int i = 1; i <= 5; i++) {
      int doubled = i * 2;
      sum += doubled;
      System.out.println(label + ": i=" + i + " doubled=" + doubled + " sum=" + sum);
      Thread.sleep(20);
    }
  }
}
EOF
javac -g -d /tmp/smoke /tmp/SmokeTarget.java
```

Drive it through the server (tracepoint at line 8, log 4 variables):

```bash
{
  printf '%s\n' '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}'
  printf '%s\n' '{"jsonrpc":"2.0","method":"notifications/initialized"}'
  printf '%s\n' '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"debug_launch","arguments":{"main_class":"SmokeTarget","classpath":["/tmp/smoke"],"tracepoints":[{"file":"SmokeTarget.java","line":8,"log_expressions":["i","doubled","sum","label"]}]}}}'
  printf '%s\n' '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"debug_get_trace_log","arguments":{}}}'
  printf '%s\n' '{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"debug_terminate","arguments":{}}}'
} | sbt --no-colors -error 'run' | jq -c '.result.content[0].text // .error'
```

You should see 5 trace entries, one per loop iteration, with `i/doubled/sum/label` captured at each.

## Status

**Working end-to-end:**
- ✅ MCP stdio server (initialize, tools/list, tools/call)
- ✅ JDI-based debugger (attach via JDWP, event pump, deferred breakpoint binding)
- ✅ JVM launcher (spawn with `-agentlib:jdwp=...,suspend=y`)
- ✅ Breakpoints, tracepoints, inspect, continue, terminate, get-trace-log, clear-breakpoints
- ✅ Variable value rendering via `.toString()` on the debuggee with watchdog timeout
- ✅ Tested against Java (smoke target) and Scala 3 (real ~10kLOC project)

**Stubbed (next iterations):**
- ⬜ `debug_evaluate` — arbitrary expression eval. Needs scala-debug-adapter or scala-3-evaluator integration.
- ⬜ `debug_step` (over/in/out/until) — needs `EventRequestManager.createStepRequest` wiring.
- ⬜ Breakpoint conditions / hit counts — schema present but ignored, pending expression eval.

## Known gotchas (learned the hard way)

- **`ClassPrepareEvent` suspend policy MUST be `SUSPEND_ALL`.** With `SUSPEND_NONE`, the VM races ahead while the event handler binds the breakpoint, and early iterations are missed.
- **`locationsOfLine(N)` can return multiple bytecode locations per source line.** String-concat-heavy or lambda-heavy lines especially. Binding to all produces N hits per logical line. Bind only to `locs.head` for one hit per source-line execution.
- **`invokeMethod` for `.toString()` should NOT use `INVOKE_SINGLE_THREADED`.** Counter-intuitive but: with single-threaded, other debuggee threads stay suspended during the invocation. If the toString needs a class that hasn't been loaded yet (touched any enum / case class), the JVM's `<clinit>` lock might be held by a suspended thread → deadlock. Pass `0` instead; let all threads run during the invocation.
- **Stringify large collections can be slow.** A 278-element `Vector.toString` via JDI takes a noticeable fraction of a second. The server has a 2s watchdog timeout on each invokeMethod call. If a future case becomes pathological, manual rendering (size + first-N elements via direct field access) is the escape hatch.

All three of these were hit during real debugging sessions and are documented inline at the relevant places in `JdiClient.scala`.

## Architecture

Seventeen Scala files, ~1100 lines total. Layout:

```
src/main/scala/io/github/tomczik76/scaladbg/
├── Main.scala
├── mcp/
│   ├── Server.scala        # JSON-RPC stdio loop
│   └── Tool.scala          # Tool framework + schema helpers
├── jdi/
│   ├── JdiClient.scala     # JDI wrapper: attach, breakpoints, event pump, snapshot
│   └── JvmLauncher.scala   # Spawn target JVM with JDWP enabled
├── session/
│   └── Session.scala       # Single active session: client + process refs
└── tools/
    ├── Registry.scala
    ├── DebugLaunch.scala
    ├── DebugSetBreakpoint.scala
    ├── DebugSetTracepoint.scala
    ├── DebugClearBreakpoints.scala
    ├── DebugInspect.scala
    ├── DebugStep.scala           # stub
    ├── DebugEvaluate.scala       # stub
    ├── DebugContinue.scala
    ├── DebugGetTraceLog.scala
    └── DebugTerminate.scala
```

## License

MIT (or pick something). PRs welcome.
