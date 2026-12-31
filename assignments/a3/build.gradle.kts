plugins {
    java
}

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

sourceSets {
    main {
        java.setSrcDirs(listOf("src"))
        java.destinationDirectory.set(layout.projectDirectory.dir("bin"))
        resources {
            setSrcDirs(listOf("src"))
            exclude("**/*.java")
        }
        output.setResourcesDir(file("bin"))
    }
}

// Every jar under lib/ except the Jetty uber jar, which clashes with the individual Jetty jars
val libJars = fileTree("lib") {
    include("**/*.jar")
    exclude("jetty-all-*-uber.jar")
}

dependencies {
    implementation(libJars)
}

val port = (findProperty("port") ?: "8081").toString()
val localTest = (findProperty("localtest") ?: "true").toString()
val singleLock = (findProperty("singlelock") ?: "true").toString()
val remote = localTest == "false"

defaultTasks("build")

// ---- build and clean ----

// Ant's "build" only compiles and copies resources: no jar, no tests
tasks.build {
    setDependsOn(listOf(tasks.classes))
    doLast { println("${project.name}: $buildFile") }
}

tasks.clean {
    setDelete(listOf("bin"))
}

tasks.register("cleanall") {
    dependsOn(tasks.clean)
}

// ---- server handling ----

var serverProcess: Process? = null

// Kills the server if Gradle's JVM exits
Runtime.getRuntime().addShutdownHook(Thread { serverProcess?.destroy() })

// Stop the server once the client has finished, even if the client failed
val stopServer = tasks.register("stopServer") {
    onlyIf { serverProcess != null }
    doLast {
        val server = serverProcess!!
        // A server that already died with an error still fails the build
        val crashExit = if (server.isAlive) 0 else server.exitValue()
        server.destroy()
        server.waitFor()
        if (crashExit != 0) throw GradleException("Server exited with code $crashExit")
    }
}

fun Task.withServer() {
    dependsOn(tasks.classes)
    mustRunAfter(tasks.clean)
    notCompatibleWithConfigurationCache("manages a server process")
    if (remote) finalizedBy(stopServer)
    doFirst {
        if (remote) {
            serverProcess = ProcessBuilder(
                "${System.getProperty("java.home")}/bin/java",
                "-Dport=$port",
                "-cp", sourceSets.main.get().runtimeClasspath.asPath,
                "com.acertainbookstore.server.BookStoreHTTPServer"
            ).directory(projectDir).inheritIO().start()
        }
        Thread.sleep(2000) // Ant sleeps even for local runs
    }
}

// ---- run targets ----

tasks.register<JavaExec>("server") {
    group = "application"
    mustRunAfter(tasks.clean)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.acertainbookstore.server.BookStoreHTTPServer")
    jvmArgs("-Dport=$port")
}

tasks.test {
    testClassesDirs = sourceSets.main.get().output.classesDirs
    classpath = sourceSets.main.get().runtimeClasspath
    useJUnit()
    filter {
        includeTestsMatching("com.acertainbookstore.client.tests.BookStoreTest")
        includeTestsMatching("com.acertainbookstore.client.tests.StockManagerTest")
    }
    systemProperty("localtest", localTest)
    systemProperty("singlelock", singleLock)
    // Ant's <junit> also hands -D properties on to the tests
    systemProperty("port", port)
    forkEvery = 1                      // one JVM per test class
    ignoreFailures = true              // haltonfailure="no"
    outputs.upToDateWhen { false }     // always rerun
    testLogging {
        showStandardStreams = true
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    addTestListener(object : TestListener {
        override fun beforeSuite(suite: TestDescriptor) {}
        override fun beforeTest(test: TestDescriptor) {}
        override fun afterTest(test: TestDescriptor, result: TestResult) {}
        override fun afterSuite(suite: TestDescriptor, result: TestResult) {
            val name = suite.className ?: return
            println("$name: ${result.testCount} run, ${result.failedTestCount} failed, ${result.skippedTestCount} skipped")
        }
    })
    withServer()
}

tasks.register<JavaExec>("workload") {
    group = "application"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.acertainbookstore.client.workloads.CertainWorkload")
    jvmArgs("-Dlocaltest=$localTest")
    withServer()
}
