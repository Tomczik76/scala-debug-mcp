package io.github.tomczik76.scaladbg.tools

import io.github.tomczik76.scaladbg.mcp.Tool
import io.github.tomczik76.scaladbg.mcp.Tool.Schema as S
import io.github.tomczik76.scaladbg.session.Session

object DebugSetBreakpoint extends Tool:
  val name = "debug_set_breakpoint"

  val description =
    """Set a breakpoint that stops execution when hit.
      |Matching is by source file basename (per JDI's Location.sourceName()).
      |If the class containing this line isn't loaded yet, binding is deferred
      |until ClassPrepareEvent fires.""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "file"          -> S.string("File path; matched by basename against JDI sourceName."),
    "line"          -> S.integer("1-based line number."),
    "condition"     -> S.string("Reserved; not yet honored (needs expression eval)."),
    "hit_condition" -> S.string("Reserved; not yet honored."),
  )("file", "line")

  def invoke(args: ujson.Value): ujson.Obj =
    val file = args("file").str
    val line = args("line").num.toInt
    val cond = args.obj.get("condition").map(_.str)
    Session.client match
      case None    => Tool.textError("No active debug session. Call debug_launch first.")
      case Some(c) =>
        c.addBreakpoint(file, line, cond)
        Tool.text(s"Breakpoint added at $file:$line${cond.fold("")(c => s" (condition: $c — unsupported, ignored)")}.")
