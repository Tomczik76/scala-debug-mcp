ThisBuild / scalaVersion := "3.6.4"
ThisBuild / organization := "io.github.tomczik76"
ThisBuild / version      := "0.1.0-SNAPSHOT"

lazy val root = (project in file("."))
  .settings(
    name := "contrapunctus-debug-mcp",
    Compile / mainClass := Some("contrapunctus.debugmcp.Main"),
    // Required for stdio servers: fork a JVM and connect stdin so the
    // MCP client's messages reach the running server. Without these, sbt
    // captures stdin for its own command loop.
    Compile / run / fork := true,
    Compile / run / connectInput := true,
    outputStrategy := Some(StdoutOutput),
    libraryDependencies ++= Seq(
      "com.lihaoyi"   %% "upickle" % "4.0.2",
      "org.scalameta" %% "munit"   % "1.0.4" % Test,
      // TODO: when wiring up DAP, add:
      //   ("ch.epfl.scala" %% "scala-debug-adapter-core" % "4.2.3").cross(CrossVersion.for3Use2_13)
      // and the JDI/JDWP machinery scala-debug-adapter sits on top of.
    ),
    scalacOptions ++= Seq(
      "-Wunused:all",
      "-deprecation",
      "-feature",
    ),
  )
