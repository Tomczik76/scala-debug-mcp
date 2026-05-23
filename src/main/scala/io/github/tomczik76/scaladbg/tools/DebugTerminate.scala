package io.github.tomczik76.scaladbg.tools

import io.github.tomczik76.scaladbg.mcp.Tool
import io.github.tomczik76.scaladbg.session.Session

object DebugTerminate extends Tool:
  val name = "debug_terminate"

  val description =
    "Terminate the debuggee, drop the JdiClient + process, reset session to idle."

  val inputSchema: ujson.Obj = ujson.Obj("type" -> "object", "properties" -> ujson.Obj())

  def invoke(args: ujson.Value): ujson.Obj =
    val traceSize = Session.client.map(_.traceSize).getOrElse(0)
    Session.reset()
    Tool.text(s"Session reset. ($traceSize trace entries discarded.)")
