package com.samyaktechlabs.mat.mcp

import java.nio.file.Files
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class BoundedCommandRunnerTest {
    @Test fun run_success_preservesArgumentsAndExitCode() = runBlocking {
        val result = BoundedCommandRunner().run(listOf("/bin/sh", "-c", "printf '%s' \"\$1\"; exit 4", "test", "literal ; value"))
        assertEquals(4, result.exitCode)
        assertEquals("literal ; value", result.output)
    }
    @Test fun run_outputFlood_failsWithinBound() = runBlocking {
        try {
            BoundedCommandRunner(maxOutputBytes = 1024).run(listOf("/bin/sh", "-c", "while :; do printf '0123456789'; done"))
            fail("Expected output bound")
        } catch (e: RuntimeBridgeException) { assertTrue(e.message!!.contains("output")) }
    }
    @Test fun run_stalledProcess_timesOut() = runBlocking {
        try {
            BoundedCommandRunner(timeoutMillis = 100).run(listOf("/bin/sh", "-c", "exec sleep 10"))
            fail("Expected timeout")
        } catch (e: RuntimeBridgeException) { assertTrue(e.message!!.contains("timed out")) }
    }
    @Test fun run_cancelledProcess_terminatesChild() = runBlocking {
        val pidFile = Files.createTempFile("mat-command", ".pid").toFile()
        try {
            val job = launch(Dispatchers.Default) {
                BoundedCommandRunner().run(listOf("/bin/sh", "-c", "echo \$\$ > \"\$1\"; exec sleep 30", "test", pidFile.path))
            }
            withTimeout(5000) { while (pidFile.readText().trim().isEmpty()) delay(10) }
            val pid = pidFile.readText().trim().toLong()
            job.cancelAndJoin()
            assertFalse("Child must terminate on cancellation", ProcessHandle.of(pid).map { it.isAlive }.orElse(false))
        } finally { pidFile.delete() }
    }
}
