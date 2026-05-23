package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.mcp.Tool.Schema as S
import contrapunctus.debugmcp.session.Session

/** Dense snapshot at the current stop: stack frames + locals + arbitrarily
  * evaluated expressions, all in one tool call. The LLM equivalent of "look at
  * everything I might want at a breakpoint without 10 round-trips".
  */
object DebugInspect extends Tool:
  val name = "debug_inspect"

  val description =
    """At the current stop, return a structured snapshot: stack frames, locals at the
      |selected frame, and optionally the results of arbitrary expressions evaluated
      |against live state. Designed to replace 5+ round-trips with one dense response.""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "frame_index" -> S.integer("Stack frame to read locals from (default: 0, the top frame)."),
    "evaluate" -> S.array(
      S.string("Scala expression to evaluate in the chosen frame's context."),
      "Optional list of expressions to evaluate alongside the snapshot.",
    ),
    "max_locals" -> S.integer("Cap on locals returned per scope (default: 50). Avoids context bloat."),
  )()

  def invoke(args: ujson.Value): ujson.Obj =
    Session.state match
      case Session.State.Stopped(reason, threadId) =>
        Tool.text(
          s"""[stub] Would return snapshot at stop (reason=$reason, thread=$threadId).
             |Pending DAP wire-up — will return JSON like:
             |{
             |  "stop_reason": "breakpoint",
             |  "frames": [{ "name": "KeyDetection.detect", "file": "...", "line": 142 }, ...],
             |  "locals": { "measure": "23", "candidates": "List(C maj -> 0.6, G maj -> 0.4)" },
             |  "evaluated": { "candidates.maxBy(_._2)": "(C maj, 0.6)" }
             |}""".stripMargin
        )
      case other =>
        Tool.textError(s"Not currently stopped (state: $other). Inspect requires the debuggee to be at a stop.")
