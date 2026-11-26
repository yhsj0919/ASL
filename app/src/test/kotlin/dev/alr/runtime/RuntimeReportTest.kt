package dev.alr.runtime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeReportTest {
    @Test fun emptyReportDoesNotAllowVmTest() {
        assertFalse(RuntimeReport(emptyList()).prerequisitesMet)
    }

    @Test fun unknownSystemApiDoesNotCountAsSuccess() {
        val report = RuntimeReport(listOf(
            RuntimeCheck("permission", CheckStatus.PASSED, "granted"),
            RuntimeCheck("system API", CheckStatus.UNKNOWN, "not available"),
        ))
        assertFalse(report.prerequisitesMet)
    }

    @Test fun missingPermissionBlocksVmTest() {
        val report = RuntimeReport(listOf(
            RuntimeCheck("feature", CheckStatus.PASSED, "present"),
            RuntimeCheck("permission", CheckStatus.FAILED, "denied"),
        ))
        assertFalse(report.prerequisitesMet)
    }

    @Test fun allChecksMustPass() {
        val report = RuntimeReport(listOf(
            RuntimeCheck("permission", CheckStatus.PASSED, "granted"),
            RuntimeCheck("system API", CheckStatus.PASSED, "available"),
        ))
        assertTrue(report.prerequisitesMet)
    }
}
