package io.github.tomczik76.scaladbg.tools

import io.github.tomczik76.scaladbg.mcp.Tool
import io.github.tomczik76.scaladbg.mcp.Tool.Schema as S
import io.github.tomczik76.scaladbg.session.Session

/** Stepping (over / in / out, with optional `until` predicate).
  *
  * Not yet implemented in JdiClient. The JDI primitives are
  * `EventRequestManager.createStepRequest(thread, size, depth)`; integration
  * follows the same event-pump pattern as breakpoints. `until` is implemented
  * in the MCP server side (loop locally, evaluating predicate at each stop)
  * to avoid round-trip cost — pending arbitrary expression eval.
  */
object DebugStep extends Tool:
  val name = "debug_step"

  val description =
    "Step execution (over/in/out), optionally until a predicate is satisfied. NOT YET WIRED."

  val inputSchema: ujson.Obj = S.obj(
    "kind"           -> S.enumStr(Seq("over", "into", "out"), "Step variant."),
    "until"          -> S.string("Reserved; needs expression eval."),
    "max_iterations" -> S.integer("Cap on steps when using `until`."),
  )("kind")

  def invoke(args: ujson.Value): ujson.Obj =
    Session.client match
      case None    => Tool.textError("No active debug session.")
      case Some(_) => Tool.text("[stub] debug_step not yet wired to JdiClient. Use debug_continue for now.")
