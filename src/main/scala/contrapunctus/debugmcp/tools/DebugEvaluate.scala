package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.mcp.Tool.Schema as S
import contrapunctus.debugmcp.session.Session

/** Evaluate an arbitrary Scala expression in the debuggee. The single most
  * valuable operation in the whole MCP server: it lets Claude probe state,
  * test hypothesis fixes ("what if I weighted dominant cadences 1.5×?"), and
  * understand object graphs without recompiling.
  */
object DebugEvaluate extends Tool:
  val name = "debug_evaluate"

  val description =
    """Evaluate a Scala expression against live runtime state at the current stop.
      |The expression sees the frame's locals and the surrounding closure scope.
      |Use for: probing values, testing fix hypotheses, exploring object graphs.""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "expression"  -> S.string("Scala expression. Can reference locals, `this`, etc."),
    "frame_index" -> S.integer("Stack frame to evaluate in (default: 0, the top frame)."),
  )("expression")

  def invoke(args: ujson.Value): ujson.Obj =
    val expr = args("expression").str
    Session.state match
      case Session.State.Stopped(_, _) =>
        Tool.text(
          s"""[stub] Would evaluate: $expr
             |Pending DAP wire-up — will return scala-debug-adapter's structured eval result.""".stripMargin
        )
      case other =>
        Tool.textError(s"Not stopped (state: $other). Evaluate requires the debuggee to be at a stop.")
