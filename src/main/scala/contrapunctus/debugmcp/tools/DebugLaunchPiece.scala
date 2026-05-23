package contrapunctus.debugmcp.tools

import contrapunctus.debugmcp.jdi.{JdiClient, JvmLauncher}
import contrapunctus.debugmcp.mcp.Tool
import contrapunctus.debugmcp.mcp.Tool.Schema as S
import contrapunctus.debugmcp.session.Session

/** Launch a target JVM with debugger attached.
  *
  * Supported invocation modes:
  *
  *   - `main_class` + `classpath` (works today). Spawns a JVM directly.
  *   - `corpus_path` (NYI). Future: map a piece identifier to (main_class,
  *     classpath, test_filter) by reading .bloop/ project config + test
  *     framework knowledge.
  *
  * Optionally accepts initial breakpoints + tracepoints to set in one call.
  * After resuming the suspended JVM, blocks until the next stop or termination
  * and returns a structured snapshot.
  */
object DebugLaunchPiece extends Tool:
  val name = "debug_launch_piece"

  val description =
    """Launch a single target JVM with the debugger attached.
      |Required: main_class + classpath (list of jars/directories).
      |Optional: args, jvm_args, cwd, initial breakpoints, initial tracepoints.
      |Returns either the first stop info (if a breakpoint hit) or completion + trace size.
      |
      |Note: `corpus_path` mode (auto-derive main_class/classpath from a corpus
      |piece identifier) is planned but not yet wired.""".stripMargin

  val inputSchema: ujson.Obj = S.obj(
    "corpus_path" -> S.string("Corpus piece identifier (NYI). Use main_class + classpath today."),
    "main_class"  -> S.string("Fully-qualified main class to launch, e.g. \"contrapunctus.corpus.RunOnePiece\"."),
    "classpath"   -> S.array(S.string("Path to a jar or classes directory."), "Full classpath as a list."),
    "args"        -> S.array(S.string("CLI argument to pass to main()."), "Optional CLI args."),
    "jvm_args"    -> S.array(S.string("JVM option, e.g. \"-Xmx2g\"."), "Optional JVM options."),
    "cwd"         -> S.string("Working directory for the launched JVM."),
    "breakpoints" -> S.array(
      S.obj(
        "file"      -> S.string("File path (matched by basename against JDI sourceName)."),
        "line"      -> S.integer("1-based line number."),
        "condition" -> S.string("Reserved for future use; ignored today."),
      )("file", "line"),
      "Initial breakpoints to set before resuming the JVM.",
    ),
    "tracepoints" -> S.array(
      S.obj(
        "file"            -> S.string("File path (matched by basename against JDI sourceName)."),
        "line"            -> S.integer("1-based line number."),
        "log_expressions" -> S.array(
          S.string("Currently: a local variable name. Real expressions pending scala-debug-adapter wire-up."),
          "Variables to capture on each hit.",
        ),
      )("file", "line", "log_expressions"),
      "Initial tracepoints — log without stopping. Killer feature for many-iteration debugging.",
    ),
  )()

  def invoke(args: ujson.Value): ujson.Obj =
    if Session.isActive then
      Tool.textError("A session is already active. Call debug_terminate first.")
    else
      val mc         = args.obj.get("main_class").map(_.str)
      val cp         = args.obj.get("classpath").map(_.arr.map(_.str).toList)
      val launchArgs = args.obj.get("args").map(_.arr.map(_.str).toList).getOrElse(Nil)
      val jvmArgs    = args.obj.get("jvm_args").map(_.arr.map(_.str).toList).getOrElse(Nil)
      val cwd        = args.obj.get("cwd").map(_.str)
      val initBps    = args.obj.get("breakpoints").map(_.arr.toList).getOrElse(Nil)
      val initTps    = args.obj.get("tracepoints").map(_.arr.toList).getOrElse(Nil)

      (mc, cp) match
        case (Some(mainClass), Some(classpath)) =>
          doLaunch(mainClass, classpath, launchArgs, jvmArgs, cwd, initBps, initTps)
        case _ =>
          Tool.textError("Need `main_class` + `classpath`. `corpus_path` is not yet wired up.")

  private def doLaunch(
    mainClass:  String,
    classpath:  List[String],
    args:       List[String],
    jvmArgs:    List[String],
    cwd:        Option[String],
    initBps:    List[ujson.Value],
    initTps:    List[ujson.Value],
  ): ujson.Obj =
    try
      val launched = JvmLauncher.launch(mainClass, classpath, args, jvmArgs, cwd)
      Session.setProcess(launched)
      val client = JdiClient.attachSocket("localhost", launched.jdwpPort)
      Session.setClient(client)

      // Apply initial breakpoints / tracepoints BEFORE resuming the JVM.
      initBps.foreach: bp =>
        val o = bp.obj
        client.addBreakpoint(o("file").str, o("line").num.toInt, o.get("condition").map(_.str))
      initTps.foreach: tp =>
        val o = tp.obj
        client.addTracepoint(
          o("file").str,
          o("line").num.toInt,
          o("log_expressions").arr.map(_.str).toList,
        )

      // Resume the suspend=y JVM and wait for first stop or termination.
      client.vm.resume()
      client.waitForStopOrTerminate(timeoutMs = 120_000) match
        case JdiClient.StopState.Stopped(info) =>
          val snap = client.snapshot(0)
          Tool.json(
            ujson.Obj(
              "status" -> "stopped",
              "reason" -> info.reason,
              "frame"  -> snap.map: s =>
                ujson.Obj(
                  "file"   -> s.file,
                  "line"   -> s.line,
                  "method" -> s.method,
                ).asInstanceOf[ujson.Value]
              .getOrElse(ujson.Null),
              "locals" -> snap.map: s =>
                ujson.Obj.from(s.locals.toSeq.map((k, v) => k -> ujson.Str(v))).asInstanceOf[ujson.Value]
              .getOrElse(ujson.Obj()),
            )
          )
        case JdiClient.StopState.Terminated =>
          Tool.json(
            ujson.Obj(
              "status"     -> "terminated",
              "trace_size" -> client.traceSize,
              "note"       -> "Use debug_get_trace_log to read tracepoint output, then debug_terminate to free the session.",
            )
          )
        case JdiClient.StopState.TimedOut =>
          Tool.text("Timed out waiting for first stop or termination (120s).")
        case JdiClient.StopState.Running =>
          Tool.text("Still running (unexpected).")
    catch
      case t: Throwable =>
        Session.reset()
        Tool.textError(s"Launch failed: ${t.getClass.getSimpleName}: ${t.getMessage}")
