package io.github.tomczik76.scaladbg.tools

import io.github.tomczik76.scaladbg.mcp.Tool
import io.github.tomczik76.scaladbg.mcp.Tool.Schema as S
import io.github.tomczik76.scaladbg.session.Session

/** Arbitrary Scala expression evaluation. NOT YET WIRED — needs an
  * embedded compiler (scala-debug-adapter's evaluator, or scala-3-evaluator
  * directly). For variable-name-only inspection, use debug_inspect today.
  */
object DebugEvaluate extends Tool:
  val name = "debug_evaluate"

  val description =
    "Evaluate a Scala expression at the current stop. NOT YET WIRED. Use debug_inspect for variable inspection."

  val inputSchema: ujson.Obj = S.obj(
    "expression"  -> S.string("Scala expression. Pending compiler integration."),
    "frame_index" -> S.integer("Stack frame (default: 0)."),
  )("expression")

  def invoke(args: ujson.Value): ujson.Obj =
    Session.client match
      case None    => Tool.textError("No active debug session.")
      case Some(_) => Tool.text("[stub] debug_evaluate not yet wired. Use debug_inspect to see locals.")
