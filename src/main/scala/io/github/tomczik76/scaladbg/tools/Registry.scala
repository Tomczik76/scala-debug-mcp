package io.github.tomczik76.scaladbg.tools

import io.github.tomczik76.scaladbg.mcp.Tool

/** Central registry of MCP tools the server advertises. */
object Registry:
  val all: List[Tool] = List(
    DebugLaunch,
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
