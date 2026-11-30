package me.proton.jobforandroid.compositionofnumbers.audit

import java.io.File
import java.security.MessageDigest
import java.util.Locale

/** Test-only baseline reader and comparison writer. Never generates questions or changes quotas. */
internal class AuditAfterComparison(root: File) {
    private val baselineDirectory = File(root, "diagnostics/audit_baseline").canonicalFile
    private val baselineJson = File(baselineDirectory, "audit_baseline.json")
    private val baselineReport = File(baselineDirectory, "audit_report.md")
    private val inputs = listOf(baselineJson, baselineReport)
    private val hashes = inputs.associate { it.name to sha256(it) }
    private val before = AuditJsonReader(baselineJson.readText()).read().obj()

    init {
        require(before["schemaVersion"] == 1L) { "Expected original baseline schema 1" }
        require(baselineReport.readText().contains("windows of 30")) { "Unexpected baseline methodology" }
        val groups = before["groups"].array().map { it.obj() }
        require(groups.size == 56 && groups.sumOf { it.long("observedQuestions") } == 1_840_000L)
        require(groups.all { it.long("run") in 1L..2L })
        groups.forEach { group ->
            val run = group.long("run")
            if (group["trainer"] != "arithmetic") require(group["seedRange"].array().map { (it as Number).toLong() } ==
                listOf(1L + (run - 1) * 2000, run * 2000))
        }
    }

    fun requireSafeOutput(directory: File) {
        require(directory != baselineDirectory && !directory.toPath().startsWith(baselineDirectory.toPath())) {
            "AUDIT_OUT must not point inside the read-only baseline directory"
        }
        for (name in listOf("audit_after.json", "audit_report_after.md", "audit_diff.md")) {
            require(inputs.none { it.canonicalFile == File(directory, name).canonicalFile })
        }
    }

    fun inputMetadata(): Map<String, Any?> = linkedMapOf("baselineDirectory" to baselineDirectory.path,
        "sha256" to hashes, "requirements" to "PROJECT_LOG.md stages 05.1–07; targets apply to presented questions")

    fun verifyInputsUnchanged() = inputs.forEach { check(sha256(it) == hashes.getValue(it.name)) { "Baseline changed: ${it.name}" } }

    data class Result(val passed: Boolean, val json: Map<String, Any?>)
    internal data class Target(val low: Double, val high: Double = low, val percent: Boolean = false,
                              val statistical: Boolean = false, val label: String = if (percent) "$low..$high %" else "$low..$high")
    internal data class Row(val group: String, val metric: String, val bin: String, val before: Double?, val after: Double?,
                           val beforeN: Long? = null, val afterN: Long? = null, val target: Target? = null,
                           val regression: Boolean = false, val rawPercent: Boolean = false) {
        private fun proportion(value: Double?, n: Long?) = if (value == null || n == null || n == 0L) null else 100 * value / n
        val beforePercent get() = if (rawPercent) before else proportion(before, beforeN)
        val afterPercent get() = if (rawPercent) after else proportion(after, afterN)
        val status: String get() {
            if (target != null) {
                val value = if (target.percent) afterPercent else after
                return if (value != null && value >= target.low - 1e-9 && value <= target.high + 1e-9) "PASS" else "FAIL"
            }
            if (regression) return if (before != null && after == before && beforeN == afterN) "PASS" else "FAIL"
            return "NOT_APPLICABLE"
        }
        fun reference() = "$group / $metric / $bin"
    }

    fun writeDiff(after: Map<String, Any?>, directory: File): Result {
        val rows = rows(after).toList()
        val failed = rows.filter { it.status == "FAIL" }
        val strict = failed.filter { it.target?.statistical != true }
        val statistical = failed.filter { it.target?.statistical == true }
        val added = rows.filter { it.before == null }.map { it.reference() }
        val trainers = listOf("arithmetic", "comparison", "fractions", "equations").associateWith { trainer ->
            val relevant = rows.filter { it.group.startsWith("$trainer/") }
            if (relevant.any { it.status == "FAIL" }) "FAIL" else if (relevant.any { it.status == "PASS" }) "PASS" else "NOT_APPLICABLE"
        }
        val allIssues = after["groups"].array().map { it.obj() }.filter { it["issues"].obj().isNotEmpty() }
        File(directory, "audit_diff.md").bufferedWriter(Charsets.UTF_8).use { out ->
            out.append("# AS-IS / TO-BE: сравнительный аудит\n\n")
            out.append("BEFORE: `${baselineJson.path}`; SHA-256: ${hashes[baselineJson.name]}.\n\n")
            out.append("AFTER: ${after["createdAtUtc"]}. План: 1 840 000 заданий; фактически: ${after["observedTotalQuestions"]}.\n\n")
            out.append("## Заключение по тренажёрам\n\n| Тренажёр | Статус | Основание |\n|---|---|---|\n")
            trainers.forEach { (trainer, status) ->
                out.append("| $trainer | $status | FAIL-строки строгих проверок/регрессии=${strict.count { it.group.startsWith("$trainer/") }}; FAIL-строки целей=${statistical.count { it.group.startsWith("$trainer/") }} |\n")
            }
            out.append("\nPASS означает соблюдение проверенных инвариантов/целей этой выборки; NOT_APPLICABLE — утверждённой цели нет. Для дробей дополнительно требуется точное совпадение исходных нетайминговых показателей по тем же seed.\n\n")
            out.append("## Все строгие нарушения и регрессии\n\n")
            if (strict.isEmpty() && allIssues.isEmpty()) out.append("Не обнаружены.\n")
            strict.forEach { out.append("- ${md(it.reference())}: AFTER=${it.after}, цель=${it.target?.label ?: "без регрессии BEFORE"}.\n") }
            allIssues.forEach { group ->
                out.append("- ${md(key(group))}: ${md(group["issues"].toString())}.\n")
                group["issueExamples"].array().forEach { out.append("  - ${md(it.toString())}\n") }
            }
            out.append("\nСчётчики нарушений полные; текстовые примеры ограничены первыми 20 событиями группы, как в baseline.\n\n")
            out.append("Число FAIL-строк не равно числу вопросов или событий: одно нарушение может отражаться в нескольких проверках.\n\n")
            out.append("## Все отклонения статистических целей ±2 п. п.\n\n")
            if (statistical.isEmpty()) out.append("Не обнаружены.\n")
            statistical.forEach { out.append("- ${md(it.reference())}: ${number(it.afterPercent)}%; цель ${it.target?.label}.\n") }
            out.append("\n## Новые показатели без аналогов BEFORE\n\n")
            if (added.isEmpty()) out.append("Нет.\n") else added.forEach { out.append("- ${md(it)}\n") }
            out.append("\n## Дроби: отдельное распределение знаменателей\n\n")
            out.append("Знаменатель доли — число исходных дробей, а не вопросов. Все типовые и отображаемые знаменатели также сохранены в полной таблице.\n\n")
            out.append("| Группа / прогон | Знаменатель | BEFORE, число (%) | AFTER, число (%) | Δ число | Δ п. п. | Статус |\n|---|---:|---:|---:|---:|---:|---|\n")
            rows.filter { it.group.startsWith("fractions/") && it.metric == "source.denominator" && it.bin != "observations" }.forEach { row ->
                out.append("| ${md(row.group)} | ${md(row.bin)} | ${number(row.before)} (${number(row.beforePercent)}%) | ${number(row.after)} (${number(row.afterPercent)}%) | ")
                out.append("${if (row.before == null || row.after == null) "N/A" else number(row.after - row.before)} | ")
                out.append("${if (row.beforePercent == null || row.afterPercent == null) "N/A" else number(row.afterPercent!! - row.beforePercent!!)} | ${row.status} |\n")
            }
            out.append("\n## Методические ограничения\n\n")
            limitations.forEach { out.append("- $it\n") }
            out.append("\n## Все показатели BEFORE / AFTER\n\n")
            out.append("Значения гистограмм: абсолютное число / собственный знаменатель (%). Изменение — AFTER минус BEFORE. Отсутствующая корзина существующей метрики равна 0; отсутствующая метрика не подменяется нулём.\n\n")
            out.append("| Группа / прогон | Показатель / корзина | BEFORE | AFTER | Абсолютное изменение | Δ п. п. | Цель | Статус |\n|---|---|---:|---:|---:|---:|---|---|\n")
            rows.forEach { row ->
                fun value(v: Double?, n: Long?, p: Double?) = if (v == null) "не найдено" else
                    number(v) + if (n == null) "" else " / $n (${number(p)}%)"
                out.append("| ${md(row.group)} | ${md(row.metric + "/" + row.bin)} | ${value(row.before, row.beforeN, row.beforePercent)} | ${value(row.after, row.afterN, row.afterPercent)} | ")
                out.append("${if (row.before == null || row.after == null) "N/A" else number(row.after - row.before)} | ")
                out.append("${if (row.beforePercent == null || row.afterPercent == null) "N/A" else number(row.afterPercent!! - row.beforePercent!!)} | ")
                out.append("${md(row.target?.label ?: if (row.regression) "точное совпадение BEFORE" else "не утверждена")} | ${row.status} |\n")
            }
        }
        return Result(failed.isEmpty() && allIssues.isEmpty(), linkedMapOf(
            "passed" to (failed.isEmpty() && allIssues.isEmpty()), "trainerConclusions" to trainers,
            "strictOrRegressionFailures" to strict.map { it.reference() }, "statisticalFailures" to statistical.map { it.reference() },
            "newMetricsWithoutBaseline" to added, "methodologicalLimitations" to limitations,
            "statusCounts" to rows.groupingBy { it.status }.eachCount()))
    }

    private fun rows(after: Map<String, Any?>): Sequence<Row> = sequence {
        val old = before["groups"].array().map { it.obj() }.associateBy(::key)
        val new = after["groups"].array().map { it.obj() }.associateBy(::key)
        for (groupKey in (old.keys + new.keys).sorted()) {
            val a = old[groupKey].orEmpty(); val b = new[groupKey].orEmpty()
            for (field in listOf("requested", "sessionAttempts", "completedProductionSetsOrEquationWindows", "attemptedQuestions", "observedQuestions")) {
                val av = (a[field] as? Number)?.toDouble(); val bv = (b[field] as? Number)?.toDouble()
                yield(Row(groupKey, field, "value", av, bv, target = av?.let { Target(it, label = "равно BEFORE (объём/полнота)") }))
            }
            if (b["trainer"] != "arithmetic") for ((index, field) in listOf("seed_start", "seed_end").withIndex()) {
                val av = (a["seedRange"].array().getOrNull(index) as? Number)?.toDouble()
                yield(Row(groupKey, "metadata", field, av, (b["seedRange"].array().getOrNull(index) as? Number)?.toDouble(),
                    target = av?.let { Target(it, label = "seed как в BEFORE") }))
            }
            yield(Row(groupKey, "metadata", "boundary_matches", 1.0, if (a["boundary"] == b["boundary"]) 1.0 else 0.0,
                target = Target(1.0, label = "граница ${a["boundary"]}")))
            val ah = a["histograms"].obj(); val bh = b["histograms"].obj()
            for (metric in (ah.keys + bh.keys).sorted()) {
                val am = ah[metric].obj(); val bm = bh[metric].obj()
                val an = (am["observations"] as? Number)?.toLong(); val bn = (bm["observations"] as? Number)?.toLong()
                val ab = am["bins"].obj(); val bb = bm["bins"].obj()
                val regression = b["trainer"] == "fractions" && metric in ah
                yield(Row(groupKey, metric, "observations", an?.toDouble(), bn?.toDouble(), regression = regression))
                for (bin in (ab.keys + bb.keys).sorted()) {
                    val ac = if (metric in ah) (ab[bin].obj()["count"] as? Number)?.toDouble() ?: 0.0 else null
                    val bc = if (metric in bh) (bb[bin].obj()["count"] as? Number)?.toDouble() ?: 0.0 else null
                    yield(Row(groupKey, metric, bin, ac, bc, an, bn, target(b, metric, bin), regression))
                }
            }
            for (metric in (a["timings"].obj().keys + b["timings"].obj().keys).sorted()) {
                val am = a["timings"].obj()[metric].obj(); val bm = b["timings"].obj()[metric].obj()
                for (stat in listOf("count", "p50_ns", "p95_ns", "max_ns")) yield(Row(groupKey, "timing.$metric", stat,
                    (am[stat] as? Number)?.toDouble(), (bm[stat] as? Number)?.toDouble()))
            }
            for (issue in (a["issues"].obj().keys + b["issues"].obj().keys).sorted()) yield(Row(groupKey, "issues", issue,
                (a["issues"].obj()[issue] as? Number)?.toDouble() ?: 0.0,
                (b["issues"].obj()[issue] as? Number)?.toDouble() ?: 0.0, target = Target(0.0, label = "0 нарушений")))
        }
        yield(Row("ALL", "observedQuestions", "total", before["groups"].array().sumOf { it.obj().long("observedQuestions") }.toDouble(),
            (after["observedTotalQuestions"] as? Number)?.toDouble(), target = Target(1_840_000.0)))
        val ar = flattenDifferences(before); val br = flattenDifferences(after)
        for (name in (ar.keys + br.keys).sorted()) yield(Row("independent_run_differences", name, "value", ar[name], br[name],
            rawPercent = name.substringAfterLast('/') in listOf("percent1", "percent2", "deltaPercentagePoints")))
    }

    companion object {
    internal fun target(group: Map<String, Any?>, metric: String, bin: String): Target? {
        val trainer = group["trainer"]; val level = group["level"].toString(); val operation = group["operation"].toString()
        if ((metric.startsWith("validation.") || metric == "generation.call_succeeded") && bin == "false") return Target(0.0, label = "0 нарушений")
        fun percent(value: Double, tolerance: Double = 0.0) = Target(value - tolerance, value + tolerance,
            percent = true, statistical = tolerance != 0.0, label = "$value%" + if (tolerance == 0.0) " (строго)" else " ±$tolerance п. п.")
        if (trainer == "arithmetic") {
            if (metric == "history.depth") {
                val depth = when (level) { "TEST" -> 2; "EASY" -> 3; else -> 4 }
                return if (bin == depth.toString()) percent(100.0) else Target(0.0)
            }
            if (metric == "category.presented") {
                val weights = if (operation == "ADDITION" || operation == "SUBTRACTION") when (level) {
                    "TEST" -> mapOf("ZERO" to 30, "ONE" to 30, "BASIC" to 40)
                    "EASY" -> mapOf("ZERO" to 15, "ONE" to 20, "BASIC" to 65)
                    "NORMAL" -> mapOf("ZERO" to 10, "ONE" to 15, "BASIC" to 75)
                    else -> mapOf("ZERO" to 5, "ONE" to 10, "BASIC" to 85)
                } else {
                    val one = when (level) { "TEST" -> 40; "EASY" -> 25; "NORMAL" -> 15; else -> 10 }
                    mapOf("ONE" to one, "BASIC" to 100 - one)
                }
                return weights[bin]?.let { percent(it.toDouble(), 2.0) } ?: Target(0.0)
            }
            if (metric == "unknown.position") return percent(if (operation == "ADDITION") {
                if (bin == "SECOND_OPERAND") 100.0 else 0.0
            } else 50.0, if (operation == "ADDITION") 0.0 else 2.0)
        }
        if (metric == "streak.maximal_run_length" || metric == "streak.maximum_per_set_or_window") {
            val maximum = if (trainer == "arithmetic") 2 else if (trainer == "comparison") 3 else null
            if (maximum != null && (bin.toIntOrNull() ?: 0) > maximum) return Target(0.0, label = "0 серий длиннее $maximum")
        }
        if (trainer == "comparison") {
            val size = when (level) { "TEST" -> 24.0; "EASY" -> 45.0; "NORMAL" -> 36.0; else -> 30.0 }
            if (metric == "sign") return if (level == "TEST" && bin != "EQUAL") Target(1000.0 / size, 1100.0 / size, true,
                label = "10 или 11 на набор (проверяется отдельно)") else percent(100 * when (level) {
                "TEST" -> 3.0; "EASY" -> if (bin == "EQUAL") 5.0 else 20.0; "NORMAL" -> 12.0; else -> 10.0
            } / size)
            if (metric == "distance.production_classifier" && level != "TEST") {
                val count = when (level) {
                    "EASY" -> when (bin) { "CLOSE" -> 12.0; "MEDIUM", "FAR" -> 14.0; else -> 5.0 }
                    "NORMAL" -> when (bin) { "CLOSE" -> 7.0; "MEDIUM", "FAR" -> return Target(800.0 / size, 900.0 / size, true,
                        label = "8 или 9 на набор (проверяется отдельно)"); else -> 12.0 }
                    else -> when (bin) { "CLOSE" -> 6.0; "MEDIUM", "FAR" -> 7.0; else -> 10.0 }
                }
                return percent(100 * count / size)
            }
            if (metric == "expression.production_difficulty") return percent(100 * (if (level == "NORMAL") {
                if (bin == "COMPLEX") 22.0 / 36 else 14.0 / 36
            } else if (bin == "COMPLEX") 42.0 / 60 else 18.0 / 60))
            if ((metric == "hard.identical_expressions" || metric == "equality.identical_records" && level == "HARD") && bin == "true") return Target(0.0)
        }
        if (trainer == "equations" && level != "TEST") {
            if (metric == "template.group") return percent(if (bin == "ARITHMETIC") 70.0 else 30.0, 2.0)
            if (metric.startsWith("template.within_")) return percent(100.0 / 6, 2.0)
            if (metric == "template") {
                if (level == "EASY") return when (bin) {
                    "X_PLUS_A", "A_PLUS_X", "X_MINUS_A", "A_MINUS_X", "ADD_RESULT", "SUBTRACT_RESULT" -> percent(70.0 / 6, 2.0)
                    "X_TIMES_A", "A_TIMES_X", "MULTIPLY_RESULT", "X_DIV_A", "A_DIV_X", "DIVIDE_RESULT" -> percent(5.0, 2.0)
                    else -> Target(0.0)
                }
                return if (bin.startsWith(level + "_")) percent(12.5, 2.0) else Target(0.0)
            }
        }
        return null
    }
    }

    private fun flattenDifferences(value: Map<String, Any?>): Map<String, Double> = buildMap {
        fun visit(prefix: String, item: Any?) {
            when (item) {
                is Number -> put(prefix, item.toDouble())
                is Map<*, *> -> item.forEach { (key, child) -> visit("$prefix/$key", child) }
                is List<*> -> item.forEachIndexed { i, child -> visit("$prefix/$i", child) }
            }
        }
        value["runDifferences"].array().forEach { item -> val group = item.obj(); visit(group["group"].toString(), group) }
    }

    private fun key(group: Map<String, Any?>) = "${group["trainer"]}/${group["level"]}/${group["operation"]}/run${group["run"]}"
    private fun sha256(file: File): String = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun number(value: Double?) = if (value == null) "N/A" else if (value == value.toLong().toDouble()) value.toLong().toString() else String.format(Locale.ROOT, "%.6f", value)
    private fun md(value: String) = value.replace("|", "\\|").replace("\n", " ").replace("\r", " ")

    private val limitations = listOf(
        "Аудит выполняется только при AUDIT_RUN=1. Отчёт содержит реальные результаты только того запуска, который его записал.",
        "Исходные объёмы: арифметика 640000, сравнение 540000, дроби 180000, уравнения 480000; итого 1840000. Недобор — FAIL, а не успешный аудит уменьшенной выборки.",
        "Арифметика использует Random.Default без seed: сравнение распределений непарное. Порядок вызовов/JIT/GC/окружение влияют на время. Инструментирование первичного выбора имеет дополнительную стоимость.",
        "Окна арифметики 30/последнее 20 и уравнений 30 — статистические окна, не реальные timed-сессии. Арифметическая история очищается на границе окна; это условие наблюдения, не новая граница игровой сессии.",
        "Генерационный аудит не проверяет Android lifecycle, миграцию сохранённых снимков, достижения и UX. Для них существуют отдельные unit-проверки; этот отчёт не заменяет их запуск.",
        "Сравнение и дроби: полные production-наборы, seed 1..2000 и 2001..4000. Изменение алгоритма сравнения/уравнений меняет потребление Random: одинаковый seed не означает парное соответствие отдельных вопросов BEFORE/AFTER.",
        "Исходные метрики и их собственные знаменатели сохранены. Пересекающиеся признаки нуля/единицы/двузначности не суммируются. Исходный arithmetic canonical_or_mirror включает позицию неизвестного; новый факт истории её игнорирует.",
        "Первичные и предъявленные категории арифметики раздельны. Цель ±2 п. п. применяется к предъявленным; объяснение fallback не превращает отклонение в PASS.",
        "Строгие квоты сравнения проверяются на каждом наборе, не только в сумме. Статистические цели уравнений учитывают действующий запрет третьей одинаковой структуры. Для TEST новые цели шаблонов не вводились.",
        "Baseline не содержит значений первичной категории/глубины истории и отдельных seed-fingerprints: новые показатели BEFORE не найдены; точное равенство траекторий дробей доказать по агрегатам нельзя.",
        "Регрессия дробей оценивается по всем исходным нетайминговым метрикам с теми же seed, включая знаменатели отдельно. Новые проверки инвариантов не считаются регрессией только из-за отсутствия BEFORE.",
        "Нет утверждённых целей для большинства описательных распределений и времени: статус NOT_APPLICABLE не означает PASS. Сводки двух независимых прогонов сохранены, но без выдуманных порогов значимости."
    )
}

@Suppress("UNCHECKED_CAST")
private fun Any?.obj(): Map<String, Any?> = this as? Map<String, Any?> ?: emptyMap()
private fun Any?.array(): List<Any?> = this as? List<Any?> ?: emptyList()
private fun Map<String, Any?>.long(key: String) = (get(key) as Number).toLong()

/** Minimal strict JSON reader for the existing primitive schema; no Android stub org.json. */
internal class AuditJsonReader(private val source: String) {
    private companion object { val numberPattern = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?") }
    private var index = 0
    fun read(): Any? = value().also { whitespace(); require(index == source.length) }
    private fun whitespace() { while (index < source.length && source[index].isWhitespace()) index++ }
    private fun take(c: Char): Boolean { whitespace(); return if (source.getOrNull(index) == c) { index++; true } else false }
    private fun value(): Any? {
        whitespace()
        return when (source.getOrNull(index)) {
            '{' -> {
                index++; val result = linkedMapOf<String, Any?>()
                if (!take('}')) {
                    do { whitespace(); val key = string(); require(take(':')); require(!result.containsKey(key)); result[key] = value() } while (take(','))
                    require(take('}'))
                }
                result
            }
            '[' -> {
                index++; val result = mutableListOf<Any?>()
                if (!take(']')) { do { result.add(value()) } while (take(',')); require(take(']')) }
                result
            }
            '"' -> string()
            't' -> literal("true", true)
            'f' -> literal("false", false)
            'n' -> literal("null", null)
            else -> { val start = index; while (index < source.length && source[index] in "-+0123456789.eE") index++
                require(index > start); val token = source.substring(start, index)
                require(token.matches(numberPattern))
                token.toLongOrNull() ?: token.toDouble().also { require(it.isFinite()) } }
        }
    }
    private fun literal(text: String, result: Any?): Any? { require(source.startsWith(text, index)); index += text.length; return result }
    private fun string(): String {
        require(source[index++] == '"')
        val result = StringBuilder()
        while (index < source.length) {
            val c = source[index++]
            if (c == '"') return result.toString()
            if (c != '\\') { require(c.code >= 32); result.append(c); continue }
            when (val escaped = source[index++]) {
                '"', '\\', '/' -> result.append(escaped)
                'b' -> result.append('\b'); 'f' -> result.append('\u000C'); 'n' -> result.append('\n')
                'r' -> result.append('\r'); 't' -> result.append('\t')
                'u' -> { result.append(source.substring(index, index + 4).toInt(16).toChar()); index += 4 }
                else -> error("Invalid JSON escape")
            }
        }
        error("Unterminated JSON string")
    }
}
