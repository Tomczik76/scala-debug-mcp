package io.github.tomczik76.scaladbg.tools

import io.github.tomczik76.scaladbg.mcp.Tool
import io.github.tomczik76.scaladbg.mcp.Tool.Schema as S
import io.github.tomczik76.scaladbg.session.Session

object DebugGetTraceLog extends Tool:
  val name = "debug_get_trace_log"

  val description =
    """Return accumulated tracepoint log as structured JSON, ordered by hit time.
      |Each entry: file, line, hit_ordinal, values (varname -> stringified), timestamp_ms.""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "limit"         -> S.integer("Cap on entries returned (default: 500)."),
    "offset"        -> S.integer("Entries to skip (default: 0)."),
    "file_filter"   -> S.string("Optional substring filter on file path."),
    "since_ordinal" -> S.integer("Return only entries with hit_ordinal >= this."),
  )()

  def invoke(args: ujson.Value): ujson.Obj =
    val limit        = args.obj.get("limit").map(_.num.toInt).getOrElse(500)
    val offset       = args.obj.get("offset").map(_.num.toInt).getOrElse(0)
    val fileFilter   = args.obj.get("file_filter").map(_.str)
    val sinceOrdinal = args.obj.get("since_ordinal").map(_.num.toInt).getOrElse(0)

    Session.client match
      case None => Tool.textError("No active debug session.")
      case Some(c) =>
        val all = c.drainTrace()
        val filtered = all
          .filter(_.hitOrdinal >= sinceOrdinal)
          .filter(t => fileFilter.forall(f => t.file.contains(f)))
        val total = filtered.size
        val page  = filtered.slice(offset, offset + limit)
        val entries = ujson.Arr.from(page.map: e =>
          ujson.Obj(
            "file"         -> e.file,
            "line"         -> e.line,
            "hit_ordinal"  -> e.hitOrdinal,
            "values"       -> ujson.Obj.from(e.values.toSeq.map((k, v) => k -> ujson.Str(v))),
            "timestamp_ms" -> e.timestampMs,
          )
        )
        Tool.json(ujson.Obj(
          "total_matching" -> total,
          "returned"       -> page.size,
          "offset"         -> offset,
          "entries"        -> entries,
        ))
