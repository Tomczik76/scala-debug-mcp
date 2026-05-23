package io.github.tomczik76.scaladbg.tools

import io.github.tomczik76.scaladbg.mcp.Tool
import io.github.tomczik76.scaladbg.mcp.Tool.Schema as S
import io.github.tomczik76.scaladbg.session.Session

/** Tracepoint = "log named variables when this line is hit, but DO NOT stop".
  *
  * Killer feature for iterating on heuristic algorithms that fire many times
  * (modulation detection called per measure × N preludes & fugues). One launch
  * produces the full decision trace.
  *
  * Today: log expressions are interpreted as local variable names. Future:
  * arbitrary Scala expression evaluation via scala-debug-adapter.
  */
object DebugSetTracepoint extends Tool:
  val name = "debug_set_tracepoint"

  val description =
    """Set a tracepoint that logs named local variables WITHOUT stopping execution.
      |Today the `log_expressions` array entries must be plain local variable names;
      |the variable's value is captured via .toString() on the debuggee. Arbitrary
      |Scala expression eval is planned but not yet wired.""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "file"            -> S.string("File path; matched by basename against JDI sourceName."),
    "line"            -> S.integer("1-based line number."),
    "log_expressions" -> S.array(
      S.string("Currently: a local variable name in scope at this line. Falls back to a field on `this` if no local of that name exists."),
      "Variables to capture on each hit.",
    ),
  )("file", "line", "log_expressions")

  def invoke(args: ujson.Value): ujson.Obj =
    val file = args("file").str
    val line = args("line").num.toInt
    val vars = args("log_expressions").arr.map(_.str).toList
    Session.client match
      case None    => Tool.textError("No active debug session. Call debug_launch first.")
      case Some(c) =>
        c.addTracepoint(file, line, vars)
        Tool.text(
          s"Tracepoint added at $file:$line logging ${vars.size} variable(s): ${vars.mkString(", ")}."
        )
