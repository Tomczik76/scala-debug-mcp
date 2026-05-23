package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.mcp.Tool.Schema as S
import contrapunctus.debugmcp.session.Session

/** Return the accumulated tracepoint log. Structured JSON so Claude can
  * pattern-match on decision sequences rather than parsing log text.
  */
object DebugGetTraceLog extends Tool:
  val name = "debug_get_trace_log"

  val description =
    """Return the accumulated tracepoint log as structured JSON, ordered by hit time.
      |Each entry: file, line, hit_ordinal, values (expression -> evaluated string), timestamp_ms.""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "limit"          -> S.integer("Cap on entries returned (default: 500). Use offset for pagination."),
    "offset"         -> S.integer("Number of entries to skip (default: 0)."),
    "file_filter"    -> S.string("Optional substring filter on file path."),
    "since_ordinal"  -> S.integer("Return only entries with hit_ordinal >= this value."),
  )()

  def invoke(args: ujson.Value): ujson.Obj =
    val limit         = args.obj.get("limit").map(_.num.toInt).getOrElse(500)
    val offset        = args.obj.get("offset").map(_.num.toInt).getOrElse(0)
    val fileFilter    = args.obj.get("file_filter").map(_.str)
    val sinceOrdinal  = args.obj.get("since_ordinal").map(_.num.toInt).getOrElse(0)

    val filtered = Session.trace
      .filter(e => e.hitOrdinal >= sinceOrdinal)
      .filter(e => fileFilter.forall(f => e.file.contains(f)))

    val total = filtered.size
    val page  = filtered.slice(offset, offset + limit)

    val entries = ujson.Arr.from(page.map { e =>
      ujson.Obj(
        "file"         -> e.file,
        "line"         -> e.line,
        "hit_ordinal"  -> e.hitOrdinal,
        "values"       -> ujson.Obj.from(e.values.toSeq.map((k, v) => k -> ujson.Str(v))),
        "timestamp_ms" -> e.timestampMs,
      )
    })

    Tool.json(ujson.Obj(
      "total_matching" -> total,
      "returned"       -> page.size,
      "offset"         -> offset,
      "entries"        -> entries,
    ))
