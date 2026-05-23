package io.github.tomczik76.scaladbg.tools

import io.github.tomczik76.scaladbg.mcp.Tool
import io.github.tomczik76.scaladbg.mcp.Tool.Schema as S
import io.github.tomczik76.scaladbg.session.Session

object DebugInspect extends Tool:
  val name = "debug_inspect"

  val description =
    """At the current stop, return: frame info (file, line, method), locals at the
      |chosen frame (top by default), and the full stack as a list of frame
      |descriptors. Designed to replace 5+ round-trips with one dense response.""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "frame_index" -> S.integer("Stack frame to read locals from (default: 0, top frame)."),
  )()

  def invoke(args: ujson.Value): ujson.Obj =
    val frameIdx = args.obj.get("frame_index").map(_.num.toInt).getOrElse(0)
    Session.client match
      case None    => Tool.textError("No active debug session.")
      case Some(c) =>
        c.snapshot(frameIdx) match
          case None =>
            Tool.textError("Debuggee not currently stopped, or invalid frame index.")
          case Some(snap) =>
            Tool.json(
              ujson.Obj(
                "file"   -> snap.file,
                "line"   -> snap.line,
                "method" -> snap.method,
                "locals" -> ujson.Obj.from(snap.locals.toSeq.map((k, v) => k -> ujson.Str(v))),
                "stack"  -> ujson.Arr.from(snap.allFrames.map(ujson.Str(_))),
              )
            )
