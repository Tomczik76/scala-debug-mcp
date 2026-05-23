package io.github.tomczik76.scaladbg.jdi

import java.io.{BufferedReader, InputStreamReader}
import java.net.ServerSocket

/** Launch a JVM with JDWP enabled, return the process + JDWP port.
  *
  * Caller is responsible for attaching via JdiClient.attachSocket(port) and
  * for calling proc.destroy() when done.
  */
object JvmLauncher:

  case class Launched(
    process: Process,
    jdwpPort: Int,
    stdoutDrainer: Thread,
    stderrDrainer: Thread,
  ):
    def waitForExit(timeoutMs: Long): Boolean =
      process.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
    def kill(): Unit =
      if process.isAlive then process.destroyForcibly()

  /** Allocate a free TCP port. Race-y in theory; fine in practice. */
  def freePort(): Int =
    val s = new ServerSocket(0)
    val p = s.getLocalPort
    s.close()
    p

  /** Launch the given main class with JDWP enabled.
    *
    * The debuggee suspends at startup; the caller MUST attach and resume to
    * unblock execution.
    *
    * Stdout/stderr of the debuggee are piped to OUR stderr (with a prefix) so
    * the user can see what the test JVM is doing. stdin is closed.
    */
  def launch(
    mainClass: String,
    classpath: List[String],
    args:      List[String]   = Nil,
    jvmArgs:   List[String]   = Nil,
    cwd:       Option[String] = None,
  ): Launched =
    val port      = freePort()
    val jdwpArg   = s"-agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=*:$port"
    val javaHome  = sys.props.getOrElse("java.home", throw new IllegalStateException("java.home not set"))
    val javaBin   = s"$javaHome/bin/java"
    val cpString  = classpath.mkString(System.getProperty("path.separator"))
    val cmd = List(javaBin, jdwpArg) ++ jvmArgs ++ List("-cp", cpString, mainClass) ++ args
    val pb = new ProcessBuilder(cmd*)
    cwd.foreach(d => pb.directory(new java.io.File(d)))
    pb.redirectErrorStream(false)
    val proc = pb.start()

    val outDrain = drainStream(proc.getInputStream, "[debuggee out]")
    val errDrain = drainStream(proc.getErrorStream, "[debuggee err]")
    proc.getOutputStream.close()

    // Wait briefly for the JVM to print its "Listening for transport..." banner
    // so attach doesn't race ahead of dt_socket setup. JDWP server prints to
    // stderr; the drainer above will surface it. 500ms is enough on most boxes.
    Thread.sleep(500)

    Launched(proc, port, outDrain, errDrain)

  private def drainStream(in: java.io.InputStream, prefix: String): Thread =
    val t = new Thread(
      () =>
        val r = new BufferedReader(new InputStreamReader(in))
        var line: String | Null = r.readLine()
        while line != null do
          System.err.println(s"$prefix ${line.nn}")
          line = r.readLine(),
      s"drain-${prefix.replaceAll("[\\[\\] ]", "")}",
    )
    t.setDaemon(true)
    t.start()
    t
