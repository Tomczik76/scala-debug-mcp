package contrapunctus.debugmcp.session

import contrapunctus.debugmcp.dap.DapClient

import scala.collection.mutable

/** Single-session debug state. The MCP server is single-session by design:
  * a Claude turn debugging a corpus piece doesn't need parallel sessions, and
  * the simplification (no session IDs in every tool call) is significant.
  */
object Session:
  enum State:
    case Idle                                   // no debuggee launched
    case Running                                // debuggee executing, no stop
    case Stopped(reason: String, threadId: Int) // at breakpoint, step, exception, etc.
    case Terminated

  private var stateRef: State                       = State.Idle
  private val breakpoints: mutable.Buffer[Breakpoint] = mutable.Buffer.empty
  private val tracepoints: mutable.Buffer[Tracepoint] = mutable.Buffer.empty
  private val traceLog:    mutable.Buffer[TraceEntry] = mutable.Buffer.empty
  private var clientOpt:   Option[DapClient]        = None

  def state: State                  = stateRef
  def client: Option[DapClient]     = clientOpt
  def allBreakpoints: List[Breakpoint] = breakpoints.toList
  def allTracepoints: List[Tracepoint] = tracepoints.toList
  def trace: List[TraceEntry]          = traceLog.toList

  def setState(s: State): Unit = stateRef = s
  def setClient(c: DapClient): Unit = clientOpt = Some(c)

  def addBreakpoint(bp: Breakpoint): Unit = breakpoints += bp
  def addTracepoint(tp: Tracepoint): Unit = tracepoints += tp
  def appendTrace(entry: TraceEntry): Unit = traceLog += entry

  def clearBreakpoints(): Unit =
    breakpoints.clear()
    tracepoints.clear()

  def reset(): Unit =
    stateRef = State.Idle
    breakpoints.clear()
    tracepoints.clear()
    traceLog.clear()
    clientOpt = None

case class Breakpoint(
  file:        String,
  line:        Int,
  condition:   Option[String] = None,
  hitCondition: Option[String] = None,
  boundLine:   Option[Int] = None, // actual line bound after scala-debug-adapter resolution
)

case class Tracepoint(
  file:           String,
  line:           Int,
  logExpressions: List[String],
)

case class TraceEntry(
  file:        String,
  line:        Int,
  hitOrdinal:  Int,
  values:      Map[String, String], // expression -> evaluated string form
  timestampMs: Long,
)
