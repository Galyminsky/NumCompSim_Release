package me.proton.jobforandroid.compositionofnumbers.audit

import org.junit.Assert.*
import org.junit.Test

/** Pure checks for reporting semantics; no generation, disk output or baseline rewriting. */
class AuditAfterComparisonTest {
    @Test fun readerHandlesNestedBaselineShapeEscapesAndNumericKinds() {
        val value = AuditJsonReader("""{"groups":[{"histograms":{"value":{"bins":{"x":{"count":2,"percent":12.5}}}}}],"empty":{},"values":[[],null,true,false,-3,1e2],"text":"a\n\u0431"}""").read() as Map<*, *>
        assertEquals("a\nб", value["text"])
        assertEquals(emptyMap<String, Any?>(), value["empty"])
        assertEquals(listOf(emptyList<Any?>(), null, true, false, -3L, 100.0), value["values"])
        val groups = value["groups"] as List<*>
        assertEquals(1, groups.size)
    }

    @Test fun readerRejectsTrailingDataDuplicateKeysAndMalformedNumbers() {
        for (source in listOf("{}{}", "{\"a\":1,\"a\":2}", "[1,]", "{\"a\":1,}", "01", "+2", "1e", "NaN")) {
            assertThrows("source=$source", IllegalArgumentException::class.java) { AuditJsonReader(source).read() }
        }
    }

    @Test fun finalPresentedCategoryCanFailEvenWhenItsPrimaryDrawMeetsTheQuota() {
        val group = mapOf<String, Any?>("trainer" to "arithmetic", "level" to "TEST", "operation" to "MULTIPLICATION")
        val target = AuditAfterComparison.target(group, "category.presented", "ONE")
        val row = AuditAfterComparison.Row("arithmetic/TEST/MULTIPLICATION/run1", "category.presented", "ONE",
            null, 7400.0, null, 20000, target)
        assertEquals("FAIL", row.status) // 37% is outside 40% +/-2 pp.
        assertNull(AuditAfterComparison.target(group, "category.initial_per_presented", "ONE"))
        assertEquals("NOT_APPLICABLE", row.copy(metric = "category.initial_per_presented", after = 8000.0, target = null).status)
        assertEquals("PASS", row.copy(after = 7600.0).status)
    }

    @Test fun missingAfterOrZeroDenominatorCannotPassATarget() {
        val target = AuditAfterComparison.Target(28.0, 32.0, percent = true, statistical = true)
        val row = AuditAfterComparison.Row("group", "metric", "bin", null, 30.0, null, 100, target)
        assertEquals("PASS", row.status)
        assertEquals("FAIL", row.copy(after = null).status)
        assertEquals("FAIL", row.copy(afterN = 0).status)
        assertNull(row.beforePercent) // A new metric must not invent a BEFORE zero.
    }

    @Test fun strictViolationIsNotHiddenByALargeDenominator() {
        val group = mapOf<String, Any?>("trainer" to "equations", "level" to "HARD", "operation" to "ALL")
        val target = AuditAfterComparison.target(group, "validation.equation_history", "false")
        val row = AuditAfterComparison.Row("equations/HARD/ALL/run1", "validation.equation_history", "false",
            null, 1.0, null, 60000, target)
        assertEquals("FAIL", row.status)
        assertEquals("PASS", row.copy(after = 0.0).status)
    }

    @Test fun fractionRegressionChecksCountsAndObservationDenominators() {
        val row = AuditAfterComparison.Row("fractions/EASY/ALL/run1", "source.denominator", "4", 500.0, 500.0,
            1000, 1000, regression = true)
        assertEquals("PASS", row.status)
        assertEquals("FAIL", row.copy(after = 501.0).status)
        assertEquals("FAIL", row.copy(afterN = 1001).status)
    }

    @Test fun equationTargetsUseTwelveEasyTemplatesAndEightNormalHardTemplates() {
        val easy = mapOf<String, Any?>("trainer" to "equations", "level" to "EASY", "operation" to "ALL")
        val arithmetic = requireNotNull(AuditAfterComparison.target(easy, "template", "ADD_RESULT"))
        assertEquals(70.0 / 6 - 2, arithmetic.low, 1e-9)
        assertEquals(7.0, requireNotNull(AuditAfterComparison.target(easy, "template", "X_DIV_A")).high, 1e-9)
        for (level in listOf("NORMAL", "HARD")) {
            val target = requireNotNull(AuditAfterComparison.target(easy + ("level" to level), "template", "${level}_1"))
            assertEquals(10.5, target.low, 1e-9)
            assertEquals(14.5, target.high, 1e-9)
        }
        assertNull(AuditAfterComparison.target(easy + ("level" to "TEST"), "template", "X_PLUS_A"))
        assertNull(AuditAfterComparison.target(easy, "timing.question_ns", "p95_ns"))
    }
}
