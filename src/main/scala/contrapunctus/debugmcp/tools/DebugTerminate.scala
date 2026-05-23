package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.session.Session

object DebugTerminate extends Tool:
  val name = "debug_terminate"

  val description =
    "Terminate the debuggee, drop all breakpoints/tracepoints, and clear the trace log. Resets the session to idle."

  val inputSchema: ujson.Obj = ujson.Obj("type" -> "object", "properties" -> ujson.Obj())

  def invoke(args: ujson.Value): ujson.Obj =
    val trace = Session.trace.size
    Session.reset()
    Tool.text(s"Session reset. Discarded $trace trace log entries.")
