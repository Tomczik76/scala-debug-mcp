package io.github.tomczik76.scaladbg.jdi

import com.sun.jdi.*
import com.sun.jdi.event.*
import com.sun.jdi.request.*

import java.util.concurrent.{CompletableFuture, Executors, TimeUnit, TimeoutException}
import scala.collection.mutable
import scala.jdk.CollectionConverters.*

/** JDI (Java Debug Interface) based debugger client.
  *
  * Communicates with a running JVM over JDWP. JDI is part of the JDK, so no
  * external dependency. Trade-off vs scala-debug-adapter + DAP:
  *   - We lose arbitrary Scala expression evaluation.
  *   - We keep variable inspection (locals + .toString() on objects), which
  *     handles the modulation-detection trace-logging use case fine.
  *
  * Threading model:
  *   - Background event thread drains vm.eventQueue() and dispatches events.
  *   - Tool calls (called from the MCP main thread) may block on a future
  *     completed by the event thread when a "stop-worthy" event arrives
  *     (real breakpoint hit or VM termination).
  *   - All mutating operations on internal state are synchronized on this.
  */
class JdiClient private (val vm: VirtualMachine):

  import JdiClient.*

  private val erm = vm.eventRequestManager()

  // Pending breakpoint/tracepoint records, keyed by simple source-file name
  // (the form JDI's Location.sourceName() returns — bare filename, no path).
  private val pendingByFile = mutable.Map[String, mutable.Buffer[Pending]]()

  // Successfully bound EventRequests with their original record.
  private val bound = mutable.Map[BreakpointRequest, Pending]()

  // Single global ClassPrepareRequest, enabled lazily on first pending.
  private var classPrepareReq: Option[ClassPrepareRequest] = None

  // Stop state for synchronous waits.
  @volatile private var stopState: StopState = StopState.Running
  @volatile private var pendingStopFuture: Option[CompletableFuture[StopState]] = None

  // Trace log.
  private val trace = mutable.Buffer[TraceCapture]()
  private var hitOrdinal = 0

  // Event loop thread.
  private val eventThread = new Thread(() => eventLoop(), "jdi-event-loop")
  eventThread.setDaemon(true)

  /** Start the event loop. Call once after construction. */
  def start(): Unit = eventThread.start()

  // --- public API ---------------------------------------------------------

  def addBreakpoint(file: String, line: Int, condition: Option[String]): Unit = synchronized:
    addPending(Pending.Breakpoint(file, line, condition))

  def addTracepoint(file: String, line: Int, logVariables: List[String]): Unit = synchronized:
    addPending(Pending.Tracepoint(file, line, logVariables))

  def clearAll(): Unit = synchronized:
    for req <- bound.keys do req.disable()
    bound.clear()
    pendingByFile.clear()
    classPrepareReq.foreach(_.disable())
    classPrepareReq = None

  /** Block until the debuggee hits a real breakpoint (not a tracepoint) or
    * terminates. Returns the new state. */
  def waitForStopOrTerminate(timeoutMs: Long = 60_000): StopState =
    val pending: Option[CompletableFuture[StopState]] =
      synchronized:
        stopState match
          case StopState.Running =>
            val f = new CompletableFuture[StopState]()
            pendingStopFuture = Some(f)
            Some(f)
          case _ => None // already at a terminal state — return current
    pending match
      case None    => stopState
      case Some(f) =>
        try f.get(timeoutMs, TimeUnit.MILLISECONDS)
        catch case _: TimeoutException => StopState.TimedOut

  /** Resume execution after a stop. */
  def continueExec(): Unit = synchronized:
    stopState match
      case StopState.Stopped(info) =>
        stopState = StopState.Running
        info.eventSet.resume()
      case _ => () // nothing to resume

  /** Read current stack trace + locals (top frame only by default). */
  def snapshot(frameIndex: Int = 0): Option[FrameSnapshot] = synchronized:
    stopState match
      case StopState.Stopped(info) =>
        try
          val frames = info.thread.frames().asScala.toList
          if frameIndex >= frames.size then None
          else
            val f = frames(frameIndex)
            val loc = f.location()
            val vars = readVisibleVariables(f, info.thread)
            Some(FrameSnapshot(
              file       = Option(loc.sourceName()).getOrElse("?"),
              line       = loc.lineNumber(),
              method     = s"${loc.declaringType().name()}.${loc.method().name()}",
              locals     = vars,
              allFrames  = frames.map(fr => s"${fr.location().declaringType().name()}.${fr.location().method().name()} (${Option(fr.location().sourceName()).getOrElse("?")}:${fr.location().lineNumber()})"),
            ))
        catch
          case t: Throwable =>
            System.err.println(s"[debug-mcp] snapshot failed: ${t.getMessage}")
            None
      case _ => None

  /** Drain the accumulated trace log. */
  def drainTrace(): List[TraceCapture] = synchronized:
    val xs = trace.toList
    xs

  def traceSize: Int = synchronized(trace.size)

  def terminate(): Unit =
    try vm.exit(0)
    catch case _: Throwable => ()
    finally
      try vm.dispose() catch case _: Throwable => ()

  // --- internals ----------------------------------------------------------

  private def addPending(p: Pending): Unit =
    val simpleFile = simpleNameOf(p.file)
    pendingByFile.getOrElseUpdate(simpleFile, mutable.Buffer.empty) += p
    ensureClassPrepareEnabled()
    // Try to bind immediately for any already-loaded classes.
    tryBindForLoadedClasses(simpleFile, p)

  private def ensureClassPrepareEnabled(): Unit =
    if classPrepareReq.isEmpty then
      val req = erm.createClassPrepareRequest()
      // SUSPEND_ALL is essential: our handler must finish binding the
      // BreakpointRequest before the loaded class starts executing. With
      // SUSPEND_NONE, the VM races ahead and we miss early iterations.
      // The event loop explicitly resumes after binding.
      req.setSuspendPolicy(EventRequest.SUSPEND_ALL)
      req.enable()
      classPrepareReq = Some(req)

  private def tryBindForLoadedClasses(simpleFile: String, p: Pending): Unit =
    for cls <- vm.allClasses().asScala.toList if cls.isPrepared do
      tryBindInClass(cls, simpleFile, p)

  private def tryBindInClass(cls: ReferenceType, simpleFile: String, p: Pending): Unit =
    try
      val sn = cls.sourceName()
      if sn == simpleFile then
        // locationsOfLine can return multiple bytecode locations for one
        // source line (string concatenation, lambda lifting, etc.). Binding
        // to all of them produces N hits per line execution. We want one hit
        // per source-line execution, so bind only to the first location.
        val locs = cls.locationsOfLine(p.line).asScala.toList
        locs.headOption.foreach: loc =>
          val req = erm.createBreakpointRequest(loc)
          // Tracepoints + real breakpoints both use SUSPEND_ALL; the event
          // handler decides whether to auto-resume.
          req.setSuspendPolicy(EventRequest.SUSPEND_ALL)
          req.enable()
          bound(req) = p
    catch
      case _: AbsentInformationException => () // no source info in classfile
      case _: ClassNotPreparedException  => () // class loaded but not prepared

  private def handleClassPrepare(event: ClassPrepareEvent): Unit = synchronized:
    val cls = event.referenceType()
    try
      val sn = cls.sourceName()
      pendingByFile.get(sn) match
        case Some(items) =>
          for p <- items.toList do
            tryBindInClass(cls, sn, p)
        case None => ()
    catch
      case _: AbsentInformationException => ()

  private def eventLoop(): Unit =
    val queue = vm.eventQueue()
    var running = true
    while running do
      try
        val events = queue.remove() // blocks
        handleEventSet(events)
      catch
        case _: InterruptedException => running = false
        case _: VMDisconnectedException =>
          synchronized:
            stopState = StopState.Terminated
            pendingStopFuture.foreach(_.complete(stopState))
            pendingStopFuture = None
          running = false
        case t: Throwable =>
          System.err.println(s"[debug-mcp] event loop error: ${t.getMessage}")
          t.printStackTrace(System.err)

  private def handleEventSet(events: EventSet): Unit =
    var hasRealBreakpoint = false
    var stopInfoOpt: Option[StopInfo]            = None

    for event <- events.asScala do
      event match
        case bp: BreakpointEvent =>
          val req = bp.request().asInstanceOf[BreakpointRequest]
          bound.get(req) match
            case Some(Pending.Tracepoint(_, _, vars)) =>
              captureTrace(bp, vars)
            case Some(Pending.Breakpoint(_, _, _)) =>
              hasRealBreakpoint = true
              if stopInfoOpt.isEmpty then
                stopInfoOpt = Some(StopInfo("breakpoint", bp.thread(), events))
            case None => () // unknown breakpoint — odd

        case cp: ClassPrepareEvent =>
          handleClassPrepare(cp)

        case _: VMDeathEvent | _: VMDisconnectEvent =>
          synchronized:
            stopState = StopState.Terminated
            pendingStopFuture.foreach(_.complete(stopState))
            pendingStopFuture = None

        case _ => () // ignore stepping, threadstart, etc. for now

    if hasRealBreakpoint then
      synchronized:
        stopState = StopState.Stopped(stopInfoOpt.get)
        pendingStopFuture.foreach(_.complete(stopState))
        pendingStopFuture = None
      // Do NOT resume — leave VM stopped until continueExec is called.
    else
      // Tracepoints / class-prepares / unknowns — resume to keep running.
      try events.resume()
      catch case _: Throwable => () // VM may be terminating

  private def captureTrace(bp: BreakpointEvent, varNames: List[String]): Unit = synchronized:
    val loc    = bp.location()
    val thread = bp.thread()

    // Two-phase capture, because invokeMethod (used by stringifyValue to
    // call .toString on an ObjectReference) temporarily resumes the
    // thread and INVALIDATES outstanding StackFrame references. If we
    // mix getValue calls with toString calls, the second variable's
    // getValue throws "Thread has been resumed".
    //
    // Phase 1: collect raw Values from the still-fresh frame.
    val rawValues: List[(String, Option[Value])] =
      try
        val frame   = thread.frame(0)
        val visible = frame.visibleVariables().asScala.toList
        val thisRef = Option(frame.thisObject())
        varNames.map { name =>
          val asLocal = visible.find(_.name() == name).map(v => frame.getValue(v))
          val asField = thisRef.flatMap { obj =>
            Option(obj.referenceType().fieldByName(name)).map(f => obj.getValue(f))
          }
          name -> asLocal.orElse(asField)
        }
      catch
        case t: Throwable =>
          System.err.println(s"[debug-mcp] trace value collection failed at $loc: ${t.getMessage}")
          varNames.map(n => n -> None)

    // Phase 2: stringify. invokeMethod may invalidate frame refs, but
    // we've already pulled the raw Values out, so we don't care.
    val values: Map[String, String] = rawValues.map { case (name, vOpt) =>
      name -> vOpt.map(v => stringifyValue(v, thread)).getOrElse("[not visible]")
    }.toMap

    hitOrdinal += 1
    trace += TraceCapture(
      file        = Option(loc.sourceName()).getOrElse("?"),
      line        = loc.lineNumber(),
      hitOrdinal  = hitOrdinal,
      values      = values,
      timestampMs = System.currentTimeMillis(),
    )

  private def readVisibleVariables(frame: StackFrame, thread: ThreadReference): Map[String, String] =
    try
      val visible = frame.visibleVariables().asScala.toList
      visible.map(v => v.name() -> stringifyValue(frame.getValue(v), thread)).toMap
    catch
      case _: AbsentInformationException => Map("_error" -> "no local variable info (compile with -g)")
      case t: Throwable                  => Map("_error" -> t.getMessage)

  /** Render a JDI Value to a string. For object references, invokes toString()
    * on the target VM (so Scala case-class toStrings work). */
  private def stringifyValue(value: Value | Null, thread: ThreadReference): String =
    value match
      case null                  => "null"
      case s: StringReference    => s.value()
      case p: PrimitiveValue     => p.toString
      case a: ArrayReference     =>
        // Render arrays as [v1, v2, ...] up to length cap.
        val n   = a.length().min(20)
        val xs  = (0 until n).map(i => stringifyValue(a.getValue(i), thread))
        val tail = if a.length() > 20 then s", ...(+${a.length() - 20})" else ""
        s"[${xs.mkString(", ")}$tail]"
      case ref: ObjectReference  =>
        invokeToStringWithTimeout(ref, thread, 2000)
      case other                 => other.toString

  /** Run invokeMethod with a watchdog. If toString takes > timeoutMs, give up
    * and return a placeholder.
    *
    * IMPORTANT: passes `0` as invokeOptions (NOT `INVOKE_SINGLE_THREADED`).
    *
    * INVOKE_SINGLE_THREADED keeps other debuggee threads suspended during the
    * invocation, which sounds safe but causes class-initialization deadlocks:
    * if the toString needs a class that hasn't been class-loaded yet, JDK's
    * <clinit> wants the class init lock, which another (now-suspended) thread
    * might hold. With option=0, all threads can run during the invocation —
    * minor side effect risk, big robustness win. Even a 3-field case class
    * (KeyChange) timed out at 2s with INVOKE_SINGLE_THREADED because its
    * toString touched NoteType/Scale enums whose classes hadn't been
    * referenced yet. */
  private def invokeToStringWithTimeout(
      ref: ObjectReference,
      thread: ThreadReference,
      timeoutMs: Long,
  ): String =
    val fut = JdiClient.invokeExecutor.submit[String](() =>
      try
        val toStringM = ref
          .referenceType()
          .methodsByName("toString", "()Ljava/lang/String;")
          .asScala
          .headOption
        toStringM match
          case Some(m) =>
            val result = ref.invokeMethod(
              thread,
              m,
              java.util.Collections.emptyList[Value](),
              0, // see method docstring — NOT INVOKE_SINGLE_THREADED
            )
            result match
              case s: StringReference => s.value()
              case null               => "null"
              case other              => other.toString
          case None => ref.toString
      catch case t: Throwable => s"[toString failed: ${t.getClass.getSimpleName}]"
    )
    try fut.get(timeoutMs, TimeUnit.MILLISECONDS)
    catch
      case _: TimeoutException =>
        s"[toString timed out > ${timeoutMs}ms — type=${ref.referenceType().name()}]"
      case t: Throwable =>
        s"[toString errored: ${t.getClass.getSimpleName}: ${t.getMessage}]"

  private def simpleNameOf(file: String): String =
    file.split('/').last.split('\\').last

object JdiClient:

  /** Daemon executor used for time-bounded invokeMethod calls. */
  private val invokeExecutor: java.util.concurrent.ExecutorService =
    Executors.newCachedThreadPool { r =>
      val t = new Thread(r, "jdi-invoke-watchdog")
      t.setDaemon(true)
      t
    }

  /** Attach to a JVM that was launched with `-agentlib:jdwp=...,server=y` on
    * the given host/port. */
  def attachSocket(host: String, port: Int): JdiClient =
    val vmm = Bootstrap.virtualMachineManager()
    val conn = vmm.attachingConnectors().asScala
      .find(_.name() == "com.sun.jdi.SocketAttach")
      .getOrElse(throw new IllegalStateException("SocketAttach connector not found in this JDK"))
    val args = conn.defaultArguments()
    args.get("hostname").setValue(host)
    args.get("port").setValue(port.toString)
    args.get("timeout").setValue("10000")
    val vm = conn.attach(args)
    val c  = new JdiClient(vm)
    c.start()
    c

  /** Internal record of a pending or bound breakpoint/tracepoint. */
  sealed trait Pending:
    def file: String
    def line: Int

  object Pending:
    case class Breakpoint(file: String, line: Int, condition: Option[String]) extends Pending
    case class Tracepoint(file: String, line: Int, logVariables: List[String]) extends Pending

  sealed trait StopState
  object StopState:
    case object Running                  extends StopState
    case object Terminated               extends StopState
    case object TimedOut                 extends StopState
    case class  Stopped(info: StopInfo)  extends StopState

  case class StopInfo(reason: String, thread: ThreadReference, eventSet: EventSet)

  case class FrameSnapshot(
    file:      String,
    line:      Int,
    method:    String,
    locals:    Map[String, String],
    allFrames: List[String],
  )

  case class TraceCapture(
    file:        String,
    line:        Int,
    hitOrdinal:  Int,
    values:      Map[String, String],
    timestampMs: Long,
  )
