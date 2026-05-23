package io.github.tomczik76.scaladbg.mcp

import io.github.tomczik76.scaladbg.tools.Registry

/** MCP server speaking JSON-RPC 2.0 over stdio.
  *
  * Wire format: newline-delimited JSON messages (one per line).
  * (The MCP spec also defines an LSP-style Content-Length framing; clients in
  * practice send newline-delimited stdio, so that's what we read.)
  *
  * stderr is used for diagnostic logging; never write non-JSON to stdout.
  */
object Server:
  private val ProtocolVersion = "2024-11-05"
  private val ServerName      = "scala-debug-mcp"
  private val ServerVersion   = "0.1.0"

  def run(): Unit =
    log(s"$ServerName $ServerVersion starting (stdio)")
    val in = scala.io.Source.stdin.bufferedReader()
    var line: String | Null = in.readLine()
    while line != null do
      val l = line.nn.trim
      if l.nonEmpty then
        try
          val msg = ujson.read(l)
          handle(msg) match
            case Some(response) =>
              writeMessage(response)
            case None => () // notification, no reply
        catch
          case t: Throwable =>
            log(s"Error processing message: ${t.getMessage}")
            t.printStackTrace(System.err)
      line = in.readLine()
    log("EOF on stdin, shutting down")

  private def handle(msg: ujson.Value): Option[ujson.Obj] =
    val method = msg.obj.get("method").map(_.str).getOrElse("")
    val idOpt  = msg.obj.get("id")
    val params = msg.obj.get("params")

    (method, idOpt) match
      case ("initialize", Some(id))                 => Some(success(id, initializeResult()))
      case ("notifications/initialized", _)         => None
      case ("notifications/cancelled", _)           => None
      case ("tools/list", Some(id))                 => Some(success(id, listToolsResult()))
      case ("tools/call", Some(id))                 => Some(success(id, callTool(params)))
      case ("ping", Some(id))                       => Some(success(id, ujson.Obj()))
      case ("shutdown", Some(id))                   => Some(success(id, ujson.Obj()))
      case (_, Some(id)) if method.startsWith("notifications/") =>
        // Some clients send notifications with an id by mistake; respond empty.
        Some(success(id, ujson.Obj()))
      case (_, Some(id)) =>
        Some(error(id, -32601, s"Method not found: $method"))
      case (_, None) =>
        log(s"Ignoring notification with unknown method: $method")
        None

  private def initializeResult(): ujson.Obj =
    ujson.Obj(
      "protocolVersion" -> ProtocolVersion,
      "capabilities"    -> ujson.Obj("tools" -> ujson.Obj("listChanged" -> false)),
      "serverInfo"      -> ujson.Obj("name" -> ServerName, "version" -> ServerVersion),
    )

  private def listToolsResult(): ujson.Obj =
    ujson.Obj(
      "tools" -> ujson.Arr.from(Registry.all.map(_.descriptor))
    )

  private def callTool(params: Option[ujson.Value]): ujson.Obj =
    params match
      case None => Tool.textError("tools/call: missing params")
      case Some(p) =>
        val nameOpt = p.obj.get("name").map(_.str)
        val args    = p.obj.getOrElse("arguments", ujson.Obj())
        nameOpt match
          case None => Tool.textError("tools/call: missing 'name'")
          case Some(name) =>
            Registry.byName(name) match
              case Some(tool) =>
                try tool.invoke(args)
                catch
                  case t: Throwable =>
                    log(s"Tool $name threw: ${t.getMessage}")
                    Tool.textError(s"Tool $name failed: ${t.getMessage}")
              case None =>
                Tool.textError(s"Unknown tool: $name")

  private def success(id: ujson.Value, result: ujson.Obj): ujson.Obj =
    ujson.Obj("jsonrpc" -> "2.0", "id" -> id, "result" -> result)

  private def error(id: ujson.Value, code: Int, msg: String): ujson.Obj =
    ujson.Obj(
      "jsonrpc" -> "2.0",
      "id"      -> id,
      "error"   -> ujson.Obj("code" -> code, "message" -> msg),
    )

  private def writeMessage(msg: ujson.Obj): Unit =
    val out = msg.render()
    System.out.println(out)
    System.out.flush()

  private def log(s: String): Unit =
    System.err.println(s"[debug-mcp] $s")
