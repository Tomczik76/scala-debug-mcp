package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.mcp.Tool.Schema as S
import contrapunctus.debugmcp.session.{Session, Tracepoint}

/** Tracepoint = "log expressions when this line is hit, but DO NOT stop".
  *
  * The killer feature for iterating on heuristic algorithms that fire many times
  * (e.g. modulation detection called per measure × 48 preludes & fugues). Setting
  * a breakpoint here means 100s of round-trips per debug session; a tracepoint
  * means one launch produces the full decision trace.
  */
object DebugSetTracepoint extends Tool:
  val name = "debug_set_tracepoint"

  val description =
    """Set a tracepoint that logs evaluated expressions WITHOUT stopping execution.
      |Use for many-iteration probing — e.g. log (measure, candidateKey, score) every
      |time the modulation detector runs, so a single launch produces the full decision
      |trace. Retrieve the accumulated log with debug_get_trace_log.""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "file"            -> S.string("File path relative to repo root."),
    "line"            -> S.integer("1-based line number."),
    "log_expressions" -> S.array(
      S.string("Scala expression to evaluate at this point."),
      "Expressions evaluated on each hit. Each appears in the trace log keyed by the expression text.",
    ),
  )("file", "line", "log_expressions")

  def invoke(args: ujson.Value): ujson.Obj =
    val file  = args("file").str
    val line  = args("line").num.toInt
    val exprs = args("log_expressions").arr.map(_.str).toList
    val tp    = Tracepoint(file = file, line = line, logExpressions = exprs)
    Session.addTracepoint(tp)
    Tool.text(
      s"""[stub] Recorded tracepoint at $file:$line logging ${exprs.size} expression(s):
         |${exprs.map(e => s"  - $e").mkString("\n")}
         |
         |Pending DAP wire-up — will use DAP `logMessage` on Breakpoint with
         |{expression} substitution, capturing the resulting `output` events into the trace log.""".stripMargin
    )
