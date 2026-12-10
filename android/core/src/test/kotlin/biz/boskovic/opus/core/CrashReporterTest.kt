package biz.boskovic.opus.core

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CrashReporterTest {
    @Test
    fun aTakenOrRefusedForGoodReportIsDropped() {
        listOf(200, 204, 400, 404, 413, 422).forEach { assertTrue(CrashReporter.spent(it), "$it") }
    }

    @Test
    fun aReportWaitsOutAMissingCredentialAFullMinuteAndAServerFault() {
        listOf(401, 429, 500, 502, 503).forEach { assertFalse(CrashReporter.spent(it), "$it") }
    }
}
