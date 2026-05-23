package io.github.tomczik76.scaladbg.mcp

/** A single MCP tool exposed to clients via tools/list and invoked via tools/call. */
trait Tool:
  def name: String
  def description: String
  def inputSchema: ujson.Obj
  def invoke(args: ujson.Value): ujson.Obj

  /** The descriptor returned in tools/list responses. */
  final def descriptor: ujson.Obj =
    ujson.Obj(
      "name"        -> name,
      "description" -> description,
      "inputSchema" -> inputSchema,
    )

object Tool:
  /** Standard text-content success response per MCP spec. */
  def text(body: String): ujson.Obj =
    ujson.Obj(
      "content" -> ujson.Arr(ujson.Obj("type" -> "text", "text" -> body))
    )

  /** Text response with isError flag set. */
  def textError(body: String): ujson.Obj =
    ujson.Obj(
      "isError" -> true,
      "content" -> ujson.Arr(ujson.Obj("type" -> "text", "text" -> body)),
    )

  /** Structured (JSON) content response — Claude reads this as JSON. */
  def json(value: ujson.Value): ujson.Obj =
    ujson.Obj(
      "content" -> ujson.Arr(ujson.Obj("type" -> "text", "text" -> value.render(indent = 2)))
    )

  /** Helpers for input schema construction. */
  object Schema:
    def obj(properties: (String, ujson.Value)*)(required: String*): ujson.Obj =
      ujson.Obj(
        "type"       -> "object",
        "properties" -> ujson.Obj.from(properties),
        "required"   -> ujson.Arr.from(required.map(ujson.Str(_))),
      )

    def string(desc: String): ujson.Obj =
      ujson.Obj("type" -> "string", "description" -> desc)

    def integer(desc: String): ujson.Obj =
      ujson.Obj("type" -> "integer", "description" -> desc)

    def boolean(desc: String): ujson.Obj =
      ujson.Obj("type" -> "boolean", "description" -> desc)

    def array(items: ujson.Value, desc: String): ujson.Obj =
      ujson.Obj("type" -> "array", "items" -> items, "description" -> desc)

    def enumStr(values: Seq[String], desc: String): ujson.Obj =
      ujson.Obj(
        "type"        -> "string",
        "enum"        -> ujson.Arr.from(values.map(ujson.Str(_))),
        "description" -> desc,
      )
