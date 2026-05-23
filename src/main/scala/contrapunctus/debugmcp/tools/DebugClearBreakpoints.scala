package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.session.Session

object DebugClearBreakpoints extends Tool:
  val name        = "debug_clear_breakpoints"
  val description = "Remove all breakpoints and tracepoints. Trace log preserved."
  val inputSchema: ujson.Obj = ujson.Obj("type" -> "object", "properties" -> ujson.Obj())

  def invoke(args: ujson.Value): ujson.Obj =
    Session.client match
      case None    => Tool.textError("No active debug session.")
      case Some(c) =>
        c.clearAll()
        Tool.text("Cleared all breakpoints and tracepoints.")
