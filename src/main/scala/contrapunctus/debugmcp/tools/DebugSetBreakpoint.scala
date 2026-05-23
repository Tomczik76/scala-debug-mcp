package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.mcp.Tool.Schema as S
import contrapunctus.debugmcp.session.{Breakpoint, Session}

object DebugSetBreakpoint extends Tool:
  val name = "debug_set_breakpoint"

  val description =
    """Set a breakpoint that stops execution when hit.
      |Returns the actual line the debugger bound (may differ from requested due to inlining/desugaring).
      |For frequent decision points where stopping is too expensive, use debug_set_tracepoint instead.""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "file"          -> S.string("File path relative to repo root."),
    "line"          -> S.integer("1-based line number."),
    "condition"     -> S.string("Optional Scala expression — only break when it evaluates true. Example: \"measure == 23\"."),
    "hit_condition" -> S.string("Optional hit count expression, e.g. \">5\" to skip first 5 hits."),
  )("file", "line")

  def invoke(args: ujson.Value): ujson.Obj =
    val file = args("file").str
    val line = args("line").num.toInt
    val cond = args.obj.get("condition").map(_.str)
    val hit  = args.obj.get("hit_condition").map(_.str)
    val bp = Breakpoint(file = file, line = line, condition = cond, hitCondition = hit)
    Session.addBreakpoint(bp)
    Tool.text(
      s"""[stub] Recorded breakpoint at $file:$line${cond.map(c => s" (condition: $c)").getOrElse("")}.
         |Pending DAP wire-up — will return actual bound line once scala-debug-adapter resolves.""".stripMargin
    )
