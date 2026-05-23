package io.github.tomczik76.scaladbg.session

import io.github.tomczik76.scaladbg.jdi.{JdiClient, JvmLauncher}

/** Single-session debug state. The MCP server is single-session by design:
  * a Claude turn debugging a corpus piece doesn't need parallel sessions, and
  * the simplification (no session IDs in every tool call) is significant.
  *
  * Source of truth: the JdiClient owns breakpoints/tracepoints/trace log.
  * Session just tracks the active client + spawned process.
  */
object Session:

  @volatile private var clientRef:  Option[JdiClient]          = None
  @volatile private var processRef: Option[JvmLauncher.Launched] = None

  def client:  Option[JdiClient]            = clientRef
  def process: Option[JvmLauncher.Launched] = processRef

  def setClient(c: JdiClient): Unit              = clientRef = Some(c)
  def setProcess(p: JvmLauncher.Launched): Unit  = processRef = Some(p)

  def isActive: Boolean = clientRef.isDefined

  /** Tear down. Best-effort; swallows errors so one failure doesn't block the
    * other. */
  def reset(): Unit = synchronized:
    clientRef.foreach: c =>
      try c.terminate()
      catch case _: Throwable => ()
    processRef.foreach: p =>
      try p.kill()
      catch case _: Throwable => ()
    clientRef  = None
    processRef = None
