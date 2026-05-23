package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool

/** Central registry of MCP tools the server advertises. */
object Registry:
  val all: List[Tool] = List(
    DebugLaunchPiece,
    DebugSetBreakpoint,
    DebugSetTracepoint,
    DebugClearBreakpoints,
    DebugInspect,
    DebugStep,
    DebugEvaluate,
    DebugContinue,
    DebugGetTraceLog,
    DebugTerminate,
  )

  def byName(name: String): Option[Tool] = all.find(_.name == name)
