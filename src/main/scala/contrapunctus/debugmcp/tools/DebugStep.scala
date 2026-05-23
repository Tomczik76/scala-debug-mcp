package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.mcp.Tool.Schema as S
import contrapunctus.debugmcp.session.Session

/** Step with optional `until` predicate.
  *
  * Plain stepping is one DAP request per step. "Step until measure == 24" via
  * naive round-trips would be ~50 tool calls. The `until` predicate lets the
  * MCP server step in a tight loop locally, evaluating the predicate at each
  * stop, and only return when it's true (or the debuggee terminates).
  */
object DebugStep extends Tool:
  val name = "debug_step"

  val description =
    """Step execution. With `until`, steps repeatedly until the predicate evaluates to true,
      |the debuggee terminates, or `max_iterations` is reached. Returns the new stop snapshot.""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "kind"           -> S.enumStr(Seq("over", "into", "out"), "Step variant."),
    "until"          -> S.string("Optional Scala predicate; step repeatedly until this returns true."),
    "max_iterations" -> S.integer("Cap on steps when using `until` (default: 1000)."),
  )("kind")

  def invoke(args: ujson.Value): ujson.Obj =
    val kind  = args("kind").str
    val until = args.obj.get("until").map(_.str)
    Session.state match
      case Session.State.Stopped(_, _) =>
        Tool.text(
          s"""[stub] Would step $kind${until.map(u => s" until ($u)").getOrElse("")}.
             |Pending DAP wire-up.""".stripMargin
        )
      case other =>
        Tool.textError(s"Not stopped (state: $other). Step requires the debuggee to be at a stop.")
