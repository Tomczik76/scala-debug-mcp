package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.session.Session

object DebugClearBreakpoints extends Tool:
  val name        = "debug_clear_breakpoints"
  val description = "Remove all breakpoints and tracepoints. Trace log is preserved (use debug_terminate to fully reset)."
  val inputSchema: ujson.Obj = ujson.Obj("type" -> "object", "properties" -> ujson.Obj())

  def invoke(args: ujson.Value): ujson.Obj =
    val nbBp = Session.allBreakpoints.size
    val nbTp = Session.allTracepoints.size
    Session.clearBreakpoints()
    Tool.text(s"Cleared $nbBp breakpoint(s) and $nbTp tracepoint(s).")
