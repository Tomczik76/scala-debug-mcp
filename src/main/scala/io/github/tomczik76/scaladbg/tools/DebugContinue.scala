package io.github.tomczik76.scaladbg.tools

import io.github.tomczik76.scaladbg.jdi.JdiClient
import io.github.tomczik76.scaladbg.mcp.Tool
import io.github.tomczik76.scaladbg.session.Session

object DebugContinue extends Tool:
  val name = "debug_continue"

  val description =
    """Resume execution until the next breakpoint hit, exception, or termination.
      |Blocks until that event arrives or 120s timeout. Returns the new snapshot.""".stripMargin

  val inputSchema: ujson.Obj = ujson.Obj("type" -> "object", "properties" -> ujson.Obj())

  def invoke(args: ujson.Value): ujson.Obj =
    Session.client match
      case None    => Tool.textError("No active debug session.")
      case Some(c) =>
        c.continueExec()
        c.waitForStopOrTerminate(timeoutMs = 120_000) match
          case JdiClient.StopState.Stopped(info) =>
            val snap = c.snapshot(0)
            Tool.json(
              ujson.Obj(
                "status" -> "stopped",
                "reason" -> info.reason,
                "frame"  -> snap.map: s =>
                  ujson.Obj("file" -> s.file, "line" -> s.line, "method" -> s.method).asInstanceOf[ujson.Value]
                .getOrElse(ujson.Null),
              )
            )
          case JdiClient.StopState.Terminated =>
            Tool.json(
              ujson.Obj(
                "status"     -> "terminated",
                "trace_size" -> c.traceSize,
              )
            )
          case JdiClient.StopState.TimedOut =>
            Tool.text("Timed out after 120s waiting for next stop or termination.")
          case JdiClient.StopState.Running =>
            Tool.text("Unexpected state: still running after wait.")
