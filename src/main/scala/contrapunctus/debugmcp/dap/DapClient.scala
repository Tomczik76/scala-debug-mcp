package contrapunctus.debugmcp.dap

/** Placeholder for the DAP client that will talk to scala-debug-adapter.
  *
  * Real implementation outline:
  *
  *   1. Spawn `scala-debug-adapter` as a subprocess (or embed via the
  *      `scala-debug-adapter-core` library and run an in-process server).
  *   2. Send DAP `initialize` request, then `launch` (with `mainClass`,
  *      `classpath`, optional `jvmOptions`) OR `attach` (to a pre-launched
  *      JVM started with `-agentlib:jdwp=...`).
  *   3. Wait for `initialized` event, then send `setBreakpoints` for each
  *      file with breakpoints, plus `configurationDone`.
  *   4. Pump events on a background thread: `stopped` updates Session state
  *      and unblocks any pending synchronous tool call; `output` events go
  *      to stderr log; `terminated` resets the session.
  *   5. Tool calls translate to DAP requests: `stackTrace`, `scopes`,
  *      `variables`, `evaluate`, `next`/`stepIn`/`stepOut`/`continue`.
  *
  * Two specific design decisions deferred until wire-up:
  *
  *   - Tracepoint emulation: DAP supports `logMessage` on Breakpoint, which
  *     causes the adapter to emit an `output` event instead of stopping. The
  *     log message can include `{expression}` substitutions. We can capture
  *     those outputs into the trace log. Confirm scala-debug-adapter honors
  *     the substitution syntax; if not, fall back to "breakpoint with
  *     condition that always returns false after evaluating + side-effect".
  *
  *   - Synchronous bridging: each tool call that waits for a `stopped` event
  *     (launch, step, continue) needs a blocking wait with timeout. Use a
  *     CompletableFuture/Promise keyed on session epoch, completed by the
  *     event pump. Timeout default ~30s; surface as `timed_out` in tool
  *     response so Claude can decide to terminate vs. wait more.
  */
class DapClient private (/* TODO: process handle, channels */ ):
  def launch(mainClass: String, classpath: List[String], jvmArgs: List[String]): Unit = ???
  def attach(host: String, port: Int): Unit = ???
  def setBreakpoints(file: String, lines: List[(Int, Option[String])]): List[Int] = ???
  def setTracepoints(file: String, lines: List[(Int, String)]): Unit = ???
  def stackTrace(threadId: Int): List[StackFrame] = ???
  def scopes(frameId: Int): List[Scope] = ???
  def variables(variablesReference: Int): List[Variable] = ???
  def evaluate(expr: String, frameId: Option[Int]): String = ???
  def stepOver(threadId: Int): Unit = ???
  def stepIn(threadId: Int): Unit = ???
  def stepOut(threadId: Int): Unit = ???
  def continueExec(threadId: Int): Unit = ???
  def terminate(): Unit = ???

object DapClient:
  def notYetImplemented: Nothing =
    throw new NotImplementedError(
      "DapClient wire-up pending; see src/main/scala/contrapunctus/debugmcp/dap/DapClient.scala"
    )

case class StackFrame(id: Int, name: String, file: String, line: Int, column: Int)
case class Scope(name: String, variablesReference: Int)
case class Variable(name: String, value: String, `type`: Option[String], variablesReference: Int)
