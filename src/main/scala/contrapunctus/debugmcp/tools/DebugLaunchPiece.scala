package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.mcp.Tool.Schema as S
import contrapunctus.debugmcp.session.Session

/** Launch a single corpus piece with debugger attached. Designed for the
  * inner-loop case: one piece, possibly with initial breakpoints/tracepoints,
  * so Claude can probe a specific decision without running the full suite.
  */
object DebugLaunchPiece extends Tool:
  val name = "debug_launch_piece"

  val description =
    """Launch a single corpus piece with the Scala debugger attached.
      |Pass `corpus_path` (e.g. "wtc1/fugue5") to target one piece, not the whole suite.
      |Optionally pre-set breakpoints and tracepoints in this same call to avoid round-trips.
      |Returns either the initial stop info (if a breakpoint hit immediately) or the trace
      |log + final result (if execution completed without stopping).""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "corpus_path" -> S.string("Identifier of the corpus piece to analyze, e.g. \"wtc1/fugue5\"."),
    "test_filter" -> S.string(
      "Optional sbt test filter (default: corpus benchmark test for this piece)."
    ),
    "breakpoints" -> S.array(
      S.obj(
        "file"      -> S.string("File path relative to repo root."),
        "line"      -> S.integer("1-based line number."),
        "condition" -> S.string("Optional Scala expression — only break if it evaluates true."),
      )("file", "line"),
      "Initial breakpoints to set before launching.",
    ),
    "tracepoints" -> S.array(
      S.obj(
        "file"            -> S.string("File path relative to repo root."),
        "line"            -> S.integer("1-based line number."),
        "log_expressions" -> S.array(S.string("Scala expression to evaluate."), "Expressions to log on each hit."),
      )("file", "line", "log_expressions"),
      "Tracepoints — log without stopping. Faster than breakpoints for many-iteration debugging.",
    ),
  )("corpus_path")

  def invoke(args: ujson.Value): ujson.Obj =
    val corpusPath = args("corpus_path").str
    val _          = Session.state // placeholder; real impl checks not-already-running
    Tool.text(
      s"""[stub] Would launch corpus piece "$corpusPath" with debugger attached.
         |Pending: DAP wire-up (see dap/DapClient.scala) + corpus_path → sbt test invocation mapping.
         |Once wired:
         |  1. Compile target via sbt-bsp or bloop (cached after first call).
         |  2. Spawn JVM with -agentlib:jdwp=...,suspend=y.
         |  3. Connect scala-debug-adapter, send setBreakpoints + setTracepoints.
         |  4. configurationDone → JVM runs.
         |  5. Block on next stopped/terminated event, return structured snapshot.""".stripMargin
    )
