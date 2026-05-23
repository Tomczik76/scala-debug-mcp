package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.session.Session

object DebugContinue extends Tool:
  val name = "debug_continue"

  val description =
    """Resume execution until the next breakpoint, exception, or termination.
      |Returns the new stop snapshot, or termination info + trace log if execution completed.""".stripMargin

  val inputSchema: ujson.Obj = ujson.Obj("type" -> "object", "properties" -> ujson.Obj())

  def invoke(args: ujson.Value): ujson.Obj =
    Session.state match
      case Session.State.Stopped(_, _) | Session.State.Running =>
        Tool.text(
          """[stub] Would call DAP `continue`, then block on next stopped/terminated event.
            |Pending DAP wire-up.""".stripMargin
        )
      case other =>
        Tool.textError(s"No active debuggee (state: $other). Call debug_launch_piece first.")
