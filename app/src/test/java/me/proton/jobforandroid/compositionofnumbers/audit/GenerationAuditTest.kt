package me.proton.jobforandroid.compositionofnumbers.audit

import me.proton.jobforandroid.compositionofnumbers.data.ComparisonSessionDataSource
import me.proton.jobforandroid.compositionofnumbers.data.GameRepositoryImpl
import me.proton.jobforandroid.compositionofnumbers.domain.entity.*
import me.proton.jobforandroid.compositionofnumbers.domain.usecases.*
import me.proton.jobforandroid.compositionofnumbers.domain.repository.GameRepository
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.security.MessageDigest
import java.time.Instant
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.random.Random

/** Opt-in AFTER audit. Baseline is read-only; no production changes or new dependencies. */
class GenerationAuditTest {
    @Test
    fun auditExistingGenerationScenarios() {
        // Must precede allocation, generation, directory creation and all file writes.
        assumeTrue("Generation audit requires AUDIT_RUN=1", System.getenv("AUDIT_RUN") == "1")
        val audit = GenerationAudit()
        audit.collect()
        audit.writeReports()
        check(audit.passed()) {
            "Generation audit found ${audit.issueCount()} invariant/failure events or failed comparison targets; see ${audit.outputDirectory}"
        }
    }
}

private const val ARITHMETIC_COUNT = 20_000
private const val SESSION_COUNT = 2_000
private const val WINDOW = 30

private val methodology = listOf(
    "Only AUDIT_RUN=1 enables this test. AUDIT_OUT overrides the output directory; relative paths resolve from the Gradle test working directory.",
    "Default output is diagnostics/audit_after. audit_baseline.json and audit_report.md are read-only inputs; output inside audit_baseline is rejected.",
    "Arithmetic: 20,000 generation attempts for each operation/level/run, two independent Random.Default runs. Production does not accept a seed: exact reproduction is unavailable.",
    "Comparison/fractions/equations: 2,000 session attempts per level/run. Run 1 seeds 1..2000; independent run 2 seeds 2001..4000. No seed or quota is injected into production internals.",
    "Arithmetic uses GenerateQuestionUseCase, real repository overloads and session-owned ArithmeticHistory. The history resets per statistical window, NOT per reproduced timed game: windows of 30 attempts, final window 20. Only observed questions are recorded as presented. Failed attempts reduce window size.",
    "A test-only repository delegate observes the first nextInt(100) through a Random.Default-delegating wrapper; it does not force draws or clone generation. Primary category per attempt and per presented question are separate from final presented category. Approved quotas are assessed against presented categories (+/-2 percentage points), even if category exhaustion explains a deviation.",
    "Arithmetic instrumentation and history change timing costs versus BEFORE; timing deltas are descriptive, not performance PASS/FAIL gates. Internal Random overloads already exist; no seed is introduced for arithmetic or options.",
    "Equations use EquationGameSession.start/answer/nextQuestion (real six-question history), in 30-question windows. They are NOT actual timed sessions; no human response-time model is invented.",
    "Comparison uses ComparisonSessionDataSource and consumes the entire real finite ComparisonGameSession. Fractions use FractionSessionGenerator and FractionGameSession with correct answers and synthetic 500ms feedback. These are complete generated sets, not observed human timed trajectories.",
    "Timing is System.nanoTime wall time around production generation only, excluding audit metrics, mathematical oracles and file IO. Arithmetic: one call. Comparison/fractions: full set. Equations: each start/next call plus sum per window. No warm-up is discarded; percentiles use nearest rank; environment/JIT/GC/order affect results.",
    "Every histogram has its own observation denominator. Percentages in different metrics must not be added: zero, one, two-digit operands and other predicates overlap. Source-fraction and distractor metrics count components/options, not questions.",
    "Positions are one-based. Duplicate occurrences mean n minus distinct keys, not the number of equal pairs. Exact arithmetic keys exclude distractor order; mirror equivalence sorts operands only for addition/multiplication, and uses ordered divisor/quotient pairs for division. Structures erase numeric literals but retain operations and unknown position.",
    "Canonical comparison/fraction identities use existing production CanonicalKey APIs. Their repeat counts may overlap exact/structural repeats and are reported separately. Whole-run repeats are distinct from within-session/window repeats.",
    "Streak histograms count maximal runs, including singleton runs, reset at each set/window. Sign streaks and answer streaks are not global cross-session runs.",
    "Arithmetic carry/borrow is the units-digit condition for crossing a ten boundary: a%10+b%10>=10 / a%10<b%10. Tabular facts are raw first-factor/second-factor and divisor/quotient matrices, with explicit row denominators.",
    "Fraction simple-construction observations are raw predicates (numerator=1, denominator=2, value=1/2, reducible, equal operands); no new pedagogical classifier is introduced. Distractor distance is exact rational absolute distance; signs are categorical, distance not applicable.",
    "Equation structures are serialized ASTs with literals replaced by n. Unknown position is an AST path. Solution-step count is only the number of binary ancestors of x (structural inverse-operation count), NOT measured learner actions or a new difficulty classifier. Production exposes no pedagogical step trace.",
    "Equation mathematical solutions are independently enumerated over production's allowed x domain with exact integer division, nonnegative bounded intermediates; production EquationValidator is also checked. Arithmetic/fraction correctness uses independent exact arithmetic, not cloned generation logic.",
    "Equation/arithmetic intersection means a solved single-operation equation fact appears in the OBSERVED arithmetic sample at the SAME level (both arithmetic runs pooled). Options/unknown-position are ignored. It is not theoretical domain coverage; complex equations are explicitly not applicable.",
    "Run differences include absolute bin counts, percentages, percentage-point changes and total variation (half the L1 distance). They are descriptive, with no invented acceptance thresholds, statistical significance claims or corrective quotas.",
    "Generation exceptions, mathematical violations and session-flow violations are separate. Exceptions are not automatically called invalid mathematics. Validation percentages use check counts (several checks may concern one question), not question prevalence. Samples are capped at 20 per group; counts are not capped. Reports are written before the test fails on any recorded violation/failure.",
    "No generation has been executed merely by adding this test. This report describes only the run that produced it."
)

private class GenerationAudit {
    private val groups = mutableListOf<AuditGroup>()
    private val arithmeticFacts = mutableMapOf<String, MutableSet<String>>()
    private val comparison = AuditAfterComparison(projectRoot())
    private var comparisonPassed = false
    val outputDirectory: File = (System.getenv("AUDIT_OUT")?.takeIf { it.isNotBlank() }?.let(::File)
        ?: File(projectRoot(), "diagnostics/audit_after")).canonicalFile.also { comparison.requireSafeOutput(it) }
    fun passed() = issueCount() == 0L && comparisonPassed

    fun collect() {
        for (run in 1..2) for (level in Level.values()) for (operation in Question.Operation.values()) {
            arithmetic(run, level, operation)
        }
        for (run in 1..2) {
            for (level in ComparisonLevel.values()) comparisons(run, level)
            for (level in FractionSessionGenerator.Level.values()) fractions(run, level)
            for (level in EquationLevel.values()) equations(run, level)
        }
    }

    fun issueCount(): Long = groups.sumOf { it.issues.values.sum() }

    private fun group(kind: String, level: String, operation: String, run: Int, requested: Int,
                      boundary: String): AuditGroup = AuditGroup(kind, level, operation, run, requested, boundary)
        .also { groups.add(it) }

    private fun arithmetic(run: Int, level: Level, operation: Question.Operation) {
        val g = group("arithmetic", level.name, operation.name, run, ARITHMETIC_COUNT, "window_30_last_20")
        val random = AuditArithmeticRandom()
        val generator = GenerateQuestionUseCase(AuditArithmeticRepository(random))
        var history = ArithmeticHistory(level, operation)
        val expectedDepth = when (level) { Level.TEST -> 2; Level.EASY -> 3; Level.NORMAL, Level.HARD -> 4 }
        val presented = ArrayList<Question>()
        val pool = arithmeticFacts.getOrPut(level.name) { HashSet() }
        val categories = if (operation == Question.Operation.ADDITION || operation == Question.Operation.SUBTRACTION)
            listOf("ZERO", "ONE", "BASIC") else listOf("ONE", "BASIC")
        categories.forEach { category ->
            listOf("category.initial_per_attempt", "category.initial_per_presented", "category.presented").forEach { g.zero(it, category) }
        }
        (1..6).forEach { g.zero("options.correct_position", it.toString()) }
        if (operation == Question.Operation.MULTIPLICATION || operation == Question.Operation.DIVISION) {
            for (row in 1..level.maxFactor) for (column in 1..level.maxFactor) {
                g.zero(if (operation == Question.Operation.MULTIPLICATION) "fact_matrix.row_factor_$row"
                    else "fact_matrix.row_divisor_$row", column.toString())
            }
        }
        repeat(ARITHMETIC_COUNT) { index ->
            if (index % WINDOW == 0) {
                g.startSession()
                history = ArithmeticHistory(level, operation)
                presented.clear()
            }
            random.initialRoll = null
            g.attemptedQuestions++
            val q = g.generate("question_ns", "attempt=${index + 1}") {
                when (operation) {
                    Question.Operation.ADDITION -> generator(level, history)
                    Question.Operation.SUBTRACTION -> generator.generateSubtraction(level, history)
                    Question.Operation.MULTIPLICATION -> generator.generateMultiplication(level, history)
                    Question.Operation.DIVISION -> generator.generateDivision(level, history)
                }
            }
            val primary = random.initialRoll?.let { auditPrimaryCategory(level, operation, it) }
            g.hist("category.primary_draw_observed_per_attempt", primary != null)
            if (primary != null) g.hist("category.initial_per_attempt", primary)
            if (q != null) g.observe("attempt=${index + 1}") {
                val actual = auditArithmeticCategory(operation, q.firstOperand, q.secondOperand, q.result)
                g.verify(primary != null, "category_instrumentation", "primary draw was not observed")
                if (primary != null) {
                    g.hist("category.initial_per_presented", primary)
                    g.hist("category.switched", primary != actual)
                    g.hist("category.transition.$primary", actual)
                    if (primary != actual) g.verify(!auditHasAllowedCategory(level, operation, primary, q.unknownPosition, history),
                        "category_fallback", "switched from a non-exhausted category $primary")
                }
                g.hist("category.presented", actual)
                g.hist("history.depth", history.depth)
                g.verify(history.depth == expectedDepth, "history_depth_configuration", "depth=${history.depth}, expected=$expectedDepth")
                g.verify(history.size == minOf(presented.size, expectedDepth), "history_registration", "history size before presentation")
                val permitted = history.permits(q)
                g.verify(permitted, "arithmetic_history", "production history rejected presented question")
                g.verify(presented.takeLast(expectedDepth).none { auditArithmeticFact(it) == auditArithmeticFact(q) },
                    "arithmetic_fact_history", "repeated mathematical fact")
                g.verify(presented.size < 2 || !presented.takeLast(2).all { it.rightAnswer == q.rightAnswer },
                    "arithmetic_answer_series", "third identical answer")
                if (permitted) history.recordPresented(q)
                presented.add(q)
                val a = q.firstOperand.toLong()
                val b = q.secondOperand.toLong()
                val result = q.result.toLong()
                g.questions++
                g.hist("operand.first", a); g.hist("operand.second", b); g.hist("result", result)
                g.hist("unknown.position", q.unknownPosition)
                g.hist("answer.value", q.rightAnswer)
                g.hist("zero.first_operand", a == 0L); g.hist("zero.second_operand", b == 0L)
                g.hist("zero.result", result == 0L); g.hist("zero.unknown", q.rightAnswer == 0)
                g.hist("trivial.zero_operand", a == 0L || b == 0L)
                g.hist("trivial.one_operand", a == 1L || b == 1L)
                g.hist("trivial.zero_or_one_operand", a in 0L..1L || b in 0L..1L)
                g.hist("simple.result_one", result == 1L)
                g.hist("simple.unknown_one", q.rightAnswer == 1)
                g.hist("simple.equal_operands", a == b)
                g.hist("simple.result_equals_first_operand", result == a)
                g.hist("simple.result_equals_second_operand", result == b)
                g.hist("two_digit.first_operand", a in 10L..99L)
                g.hist("two_digit.second_operand", b in 10L..99L)
                g.hist("two_digit.any_operand", a in 10L..99L || b in 10L..99L)
                if (operation == Question.Operation.ADDITION) g.hist("addition.units_carry", a % 10 + b % 10 >= 10)
                if (operation == Question.Operation.SUBTRACTION) g.hist("subtraction.units_borrow", a % 10 < b % 10)
                if (operation == Question.Operation.MULTIPLICATION) g.hist("fact_matrix.row_factor_$a", b)
                if (operation == Question.Operation.DIVISION) g.hist("fact_matrix.row_divisor_$b", result)
                val exact = "$operation:$a:$b:$result:${q.unknownPosition}"
                val mirror = when (operation) {
                    Question.Operation.ADDITION, Question.Operation.MULTIPLICATION ->
                        "$operation:${minOf(a, b)}:${maxOf(a, b)}:$result:${q.unknownPosition}"
                    Question.Operation.DIVISION -> "$operation:$b:$result:${q.unknownPosition}"
                    else -> exact
                }
                g.keys(exact, mirror, "$operation:${q.unknownPosition}")
                g.streak(q.rightAnswer.toString())
                val expected = integerOperation(operation.name, a, b)
                g.verify(expected == result, "mathematics", "invalid equality $exact")
                val unknown = if (q.unknownPosition == Question.UnknownPosition.RESULT) result else b
                g.verify(q.rightAnswer.toLong() == unknown, "mathematics", "invalid unknown $exact")
                g.verify(q.options.size == 6 && q.options.toSet().size == q.options.size,
                    "mathematics", "option count/duplicates $exact")
                val matching = q.options.count { it == q.rightAnswer }
                g.hist("options.correct_count", matching)
                g.hist("options.duplicate_count", q.options.size - q.options.toSet().size)
                g.verify(matching == 1, "mathematics", "correct option count=$matching $exact")
                q.options.forEachIndexed { position, option ->
                    if (option == q.rightAnswer) g.hist("options.correct_position", position + 1)
                    else {
                        val distance = abs(option.toLong() - q.rightAnswer.toLong())
                        g.hist("distractor.absolute_distance", distance)
                        g.hist("distractor.signed_distance", option.toLong() - q.rightAnswer.toLong())
                    }
                }
                q.options.filter { it != q.rightAnswer }.minOfOrNull { abs(it.toLong() - q.rightAnswer) }
                    ?.let { g.hist("distractor.nearest_distance_per_question", it) }
                pool.add(factKey(operation.name, a, b, result))
            }
            if (index % WINDOW == WINDOW - 1 || index == ARITHMETIC_COUNT - 1) {
                g.completeWindowIfSize(if (index == ARITHMETIC_COUNT - 1) ARITHMETIC_COUNT % WINDOW else WINDOW)
                g.endSession()
            }
        }
    }

    private fun comparisons(run: Int, level: ComparisonLevel) {
        val g = group("comparison", level.name, "ALL", run, SESSION_COUNT, "complete_production_set")
        ComparisonSign.values().forEach { g.zero("sign", it.name) }
        repeat(SESSION_COUNT) { index ->
            val seed = index + 1 + (run - 1) * SESSION_COUNT
            g.startSession()
            val questions = g.generate("session_ns", "seed=$seed") {
                ComparisonSessionDataSource().generateQuestions(level, Random(seed))
            }
            if (questions != null) g.observe("seed=$seed") {
                auditComparisonSet(g, level, questions)
                val session = ComparisonGameSession(questions)
                while (session.state != ComparisonGameSession.State.FINISHED) {
                    val q = requireNotNull(session.currentQuestion)
                    g.questions++; g.attemptedQuestions++
                    g.hist("sign", q.correctSign)
                    g.hist("distance.absolute", abs(q.leftValue.toLong() - q.rightValue.toLong()))
                    g.hist("distance.production_classifier", ComparisonDistanceClassifier.classify(q) ?: "NOT_APPLICABLE_OR_OUTSIDE")
                    g.hist("structure.sides", "${sideStructure(q.left)}|${sideStructure(q.right)}")
                    g.hist("distance.by_structure.${sideStructure(q.left)}_${sideStructure(q.right)}",
                        abs(q.leftValue.toLong() - q.rightValue.toLong()))
                    if (q.correctSign == ComparisonSign.EQUAL) {
                        g.hist("equality.structure", "${sideStructure(q.left)}|${sideStructure(q.right)}")
                        g.hist("equality.identical_records", q.left == q.right)
                        val left = q.left as? ComparisonSide.Expression
                        val right = q.right as? ComparisonSide.Expression
                        if (left != null && right != null) {
                            g.hist("equality.same_operation", left.operation == right.operation)
                            g.hist("equality.swapped_operand_records", left.operation == right.operation &&
                                left.firstOperand == right.secondOperand && left.secondOperand == right.firstOperand)
                        }
                    }
                    listOf(q.left, q.right).forEach { side ->
                        if (side is ComparisonSide.Expression) {
                            g.hist("expression.operation", side.operation)
                            if (level == ComparisonLevel.NORMAL || level == ComparisonLevel.HARD) {
                                g.hist("expression.production_difficulty", ComparisonDifficultyClassifier.classify(level, side))
                                g.hist("expression.difficulty_by_operation.${side.operation}", ComparisonDifficultyClassifier.classify(level, side))
                            }
                            g.verify(integerOperation(side.operation.name, side.firstOperand.toLong(), side.secondOperand.toLong()) == side.value.toLong(),
                                "mathematics", "expression=$side")
                        }
                    }
                    val exact = "${sideRecord(q.left)}|${sideRecord(q.right)}"
                    g.keys(exact, ComparisonCanonicalKey.of(q), "${sideStructure(q.left)}|${sideStructure(q.right)}")
                    g.streak(q.correctSign.name)
                    g.verify(ComparisonQuestionValidator.isValid(q), "mathematics", "production validator rejected $exact")
                    val expectedSign = q.leftValue.compareTo(q.rightValue)
                    g.verify((expectedSign < 0 && q.correctSign == ComparisonSign.LESS) ||
                        (expectedSign == 0 && q.correctSign == ComparisonSign.EQUAL) ||
                        (expectedSign > 0 && q.correctSign == ComparisonSign.GREATER), "mathematics", "sign $exact")
                    session.answer(q.correctSign)
                    session.finishFeedback()
                }
                g.verify(session.answeredCount == questions.size && session.correctCount == questions.size,
                    "session_flow", "comparison counters")
                g.completedSessions++
            }
            g.endSession()
        }
    }

    private fun fractions(run: Int, level: FractionSessionGenerator.Level) {
        val g = group("fractions", level.name, "ALL", run, SESSION_COUNT, "complete_production_set")
        (1..4).forEach { g.zero("options.correct_position", it.toString()) }
        repeat(SESSION_COUNT) { index ->
            val seed = index + 1 + (run - 1) * SESSION_COUNT
            g.startSession()
            val questions = g.generate("session_ns", "seed=$seed") { FractionSessionGenerator.generate(level, Random(seed)) }
            if (questions != null) g.observe("seed=$seed") {
                val session = FractionGameSession.start(level, questions, 0L)
                var now = 0L
                while (session.state != FractionGameSession.State.FINISHED) {
                    val q = requireNotNull(session.currentQuestion)
                    val e = q.exercise
                    g.questions++; g.attemptedQuestions++
                    val type = e.javaClass.simpleName
                    g.hist("exercise.type", type)
                    val sources = sourceFractions(e)
                    sources.forEach { source ->
                        g.hist("source.numerator", source.numerator)
                        g.hist("source.denominator", source.denominator)
                        g.hist("source.gcd", gcd(source.numerator.toLong(), source.denominator.toLong()))
                        g.hist("source.numerator.$type", source.numerator)
                        g.hist("source.denominator.$type", source.denominator)
                        g.hist("source.gcd.$type", gcd(source.numerator.toLong(), source.denominator.toLong()))
                        g.hist("simple.numerator_one", source.numerator == 1)
                        g.hist("simple.denominator_two", source.denominator == 2)
                        g.hist("simple.value_half", Rational.of(source) == Rational.of(1, 2))
                        g.hist("simple.reducible", gcd(source.numerator.toLong(), source.denominator.toLong()) > 1)
                    }
                    if (sources.size == 2) {
                        val a = sources[0].denominator.toLong(); val b = sources[1].denominator.toLong()
                        g.hist("pair.denominator_gcd", gcd(a, b))
                        g.hist("pair.denominator_lcm", a / gcd(a, b) * b)
                        g.hist("pair.same_denominator", a == b)
                        g.hist("pair.denominator_lcm.$type", a / gcd(a, b) * b)
                        g.hist("pair.same_denominator.$type", a == b)
                        g.hist("simple.equal_operands", Rational.of(sources[0]) == Rational.of(sources[1]))
                    }
                    if (e is FractionExercise.ToMixedNumber) {
                        g.hist("mixed.whole", e.source.numerator / e.source.denominator)
                        g.hist("mixed.source_remainder", e.source.numerator % e.source.denominator)
                        val answer = e.correctAnswer
                        g.hist("mixed.reduced_remainder_numerator", answer.fractionalPart.numerator)
                        g.hist("mixed.reduced_remainder_denominator", answer.fractionalPart.denominator)
                    }
                    val correct = fractionExpected(e)
                    val optionValues = q.options.map(::answerValue)
                    val matching = optionValues.indices.filter { optionValues[it] == correct }
                    g.hist("options.correct_count", matching.size)
                    g.hist("options.duplicate_count", optionValues.size - optionValues.toSet().size)
                    g.verify(matching.size == 1, "mathematics", "$type correct option count=${matching.size}")
                    g.verify(optionValues.toSet().size == optionValues.size, "mathematics", "$type equivalent distractors")
                    g.verify(answerValue(q.correctAnswer) == correct, "mathematics", "$type wrong derived answer")
                    matching.forEach { g.hist("options.correct_position", it + 1); g.hist("options.correct_position.$type", it + 1) }
                    optionValues.forEachIndexed { position, value ->
                        if (position !in matching) {
                            if (e is FractionExercise.Compare) g.hist("distractor.categorical_sign", q.options[position])
                            else {
                                g.hist("distractor.absolute_rational_distance", (value - correct).absolute())
                                g.hist("distractor.absolute_rational_distance.$type", (value - correct).absolute())
                            }
                        }
                    }
                    q.options.filterIsInstance<FractionAnswer.FractionValue>().forEach {
                        g.hist("displayed_option.numerator", it.value.numerator)
                        g.hist("displayed_option.denominator", it.value.denominator)
                    }
                    val exact = "$type:${sources.joinToString { "${it.numerator}/${it.denominator}" }}"
                    g.keys(exact, FractionCanonicalKey.of(e), type)
                    g.streak(correct.toString())
                    val selected = matching.firstOrNull() ?: 0
                    g.verify(session.answer(q, selected, now), "session_flow", "fraction answer rejected")
                    now += FractionGameSession.FEEDBACK_MS
                    session.advance(now)
                }
                g.verify(session.answeredCount == questions.size, "session_flow", "fraction counter")
                g.verify(session.correctCount == questions.size, "session_flow", "fraction correct counter")
                g.completedSessions++
            }
            g.endSession()
        }
    }

    private fun equations(run: Int, level: EquationLevel) {
        val g = group("equations", level.name, "ALL", run, SESSION_COUNT, "window_30")
        EquationTemplate.values().forEach { g.zero("template", it.name) }
        repeat(SESSION_COUNT) { index ->
            val seed = index + 1 + (run - 1) * SESSION_COUNT
            g.startSession()
            val timingStart = g.timings["question_ns"]?.size ?: 0
            val session = g.generate("question_ns", "seed=$seed start") {
                EquationGameSession.start(level, Random(seed)).getOrThrow()
            }
            if (session != null) g.observe("seed=$seed") {
                val history = ArrayList<Equation>(6)
                for (position in 0 until WINDOW) {
                    val q = requireNotNull(session.currentQuestion)
                    g.attemptedQuestions++; g.questions++
                    val productionSolutions = EquationValidator.solutions(q)
                    val maximum = if (level == EquationLevel.TEST) 20 else 100
                    val intermediateMaximum = if (level == EquationLevel.TEST) 20 else if (level == EquationLevel.EASY) 100 else 1000
                    val independentSolutions = (0..maximum).filter { x ->
                        val left = evaluate(q.left, x, intermediateMaximum)
                        left != null && left == evaluate(q.right, x, intermediateMaximum)
                    }
                    g.verify(independentSolutions.size == 1, "mathematics", "${q.template} solutions=$independentSolutions")
                    g.verify(productionSolutions == independentSolutions, "mathematics", "${q.template} oracle disagreement")
                    g.verify(EquationValidator.isValid(q), "mathematics", "${q.template} invalid equation")
                    g.verify(EquationValidator.isValid(q, history), "equation_history", "${q.template} violates production history")
                    val canonical = auditEquationCanonical(q)
                    g.verify(history.none { auditEquationCanonical(it) == canonical }, "equation_exact_history", "canonical repeat in last six")
                    val currentShape = "${ast(q.left, true)}=${ast(q.right, true)}"
                    g.verify(history.size < 2 || !history.takeLast(2).all {
                        "${ast(it.left, true)}=${ast(it.right, true)}" == currentShape
                    }, "equation_structure_series", "third identical structure")
                    history.add(q)
                    if (history.size > 6) history.removeAt(0)
                    val x = independentSolutions.singleOrNull() ?: productionSolutions.singleOrNull()
                    val exact = "${ast(q.left, false)}=${ast(q.right, false)}"
                    val structure = "${ast(q.left, true)}=${ast(q.right, true)}"
                    g.hist("template", q.template)
                    if (level == EquationLevel.EASY) {
                        val group = if (q.template in EquationTemplate.X_PLUS_A..EquationTemplate.SUBTRACT_RESULT) "ARITHMETIC" else "TABULAR"
                        g.hist("template.group", group)
                        g.hist("template.within_$group", q.template)
                    }
                    g.hist("structure", structure)
                    val paths = unknownPaths(q.left, "left") + unknownPaths(q.right, "right")
                    g.hist("unknown.paths", paths.joinToString("|"))
                    g.hist("unknown.count", paths.size)
                    g.hist("operation.count", operationCount(q.left) + operationCount(q.right))
                    (operationNames(q.left) + operationNames(q.right)).forEach { g.hist("operation.kind", it) }
                    val depth = unknownDepth(q.left) ?: unknownDepth(q.right)
                    depth?.let { g.hist("solution.binary_ancestors_of_x", it) }
                    g.keys(exact, listOf(ast(q.left, false), ast(q.right, false)).sorted().joinToString("="), structure)
                    if (x != null) {
                        g.hist("solution.x", x)
                        g.hist("solution.x_zero.$structure", x == 0)
                        g.hist("solution.x_one.$structure", x == 1)
                        g.hist("solution.x_zero.template_${q.template}", x == 0)
                        g.hist("solution.x_one.template_${q.template}", x == 1)
                        g.streak(x.toString())
                        val fact = elementaryFact(q, x, intermediateMaximum)
                        if (fact == null) g.hist("arithmetic_intersection.applicability", "COMPLEX_NOT_APPLICABLE")
                        else {
                            g.hist("arithmetic_intersection.applicability", "SINGLE_OPERATION")
                            g.hist("arithmetic_intersection.observed_fact", fact in arithmeticFacts[level.name].orEmpty())
                            g.hist("arithmetic_intersection.observed_fact.template_${q.template}", fact in arithmeticFacts[level.name].orEmpty())
                        }
                    }
                    if (x == null) break
                    g.verify(session.answer(q, x), "session_flow", "equation answer rejected")
                    if (position < WINDOW - 1) {
                        val next = g.generate("question_ns", "seed=$seed next=${position + 2}") {
                            session.nextQuestion(q).getOrThrow()
                        }
                        if (next == null) break
                    } else {
                        session.expireTime()
                        g.verify(session.answeredCount == WINDOW && session.correctCount == WINDOW,
                            "session_flow", "equation counters")
                        g.completedSessions++
                    }
                }
            }
            val durations = g.timings["question_ns"].orEmpty()
            g.timings.getOrPut("window_generation_sum_ns") { mutableListOf() }
                .add(durations.drop(timingStart).sum())
            g.endSession()
        }
    }

    fun writeReports() {
        check(outputDirectory.isDirectory || outputDirectory.mkdirs()) { "Cannot create $outputDirectory" }
        val metadata = linkedMapOf<String, Any?>(
            "schemaVersion" to 2, "createdAtUtc" to Instant.now().toString(),
            "javaVersion" to System.getProperty("java.version"), "javaVm" to System.getProperty("java.vm.name"),
            "os" to "${System.getProperty("os.name")} ${System.getProperty("os.arch")}",
            "availableProcessors" to Runtime.getRuntime().availableProcessors(),
            "maxHeapBytes" to Runtime.getRuntime().maxMemory(), "outputDirectory" to outputDirectory.absolutePath,
            "methodology" to methodology, "issueCount" to issueCount(),
            "groups" to groups.map { it.json() }, "runDifferences" to differences(),
            "expectedTotalQuestions" to 1_840_000, "observedTotalQuestions" to groups.sumOf { it.questions },
            "baselineInputs" to comparison.inputMetadata()
        )
        File(outputDirectory, "audit_report_after.md").bufferedWriter(Charsets.UTF_8).use { out ->
            out.append("# Generation AFTER\n\nGenerated UTC: ${metadata["createdAtUtc"]}\n\n")
            out.append("## Methodology and limitations\n\n")
            methodology.forEach { out.append("- $it\n") }
            out.append("\nEnvironment: ${metadata["os"]}; ${metadata["javaVm"]} ${metadata["javaVersion"]}; ")
            out.append("processors=${metadata["availableProcessors"]}; maxHeapBytes=${metadata["maxHeapBytes"]}.\n\n")
            groups.forEach { it.markdown(out) }
            out.append("\n## Independent run differences\n\n")
            out.append("Counts use each run's own denominator. TV is 0..1; delta is run2 minus run1. Timing delta is descriptive and includes run-order effects.\n\n")
            for ((key, pair) in groups.groupBy { it.key() }) {
                val first = pair.first { it.run == 1 }; val second = pair.first { it.run == 2 }
                out.append("### ${cell(key)}\n\n")
                out.append("| Quantity | Run 1 | Run 2 | Delta |\n|---|---:|---:|---:|\n")
                out.append("| Observed questions | ${first.questions} | ${second.questions} | ${second.questions - first.questions} |\n")
                out.append("| Recorded failures/violations | ${first.issues.values.sum()} | ${second.issues.values.sum()} | ${second.issues.values.sum() - first.issues.values.sum()} |\n")
                for (name in (first.timings.keys + second.timings.keys).sorted()) {
                    val a = timingSummary(first.timings[name].orEmpty()); val b = timingSummary(second.timings[name].orEmpty())
                    for (stat in listOf("p50_ns", "p95_ns", "max_ns")) {
                        out.append("| $name/$stat | ${a[stat]} | ${b[stat]} | ${(b[stat] ?: 0L) - (a[stat] ?: 0L)} ns |\n")
                    }
                }
                for (name in (first.histograms.keys + second.histograms.keys).sorted()) {
                    val a = first.histograms[name].orEmpty(); val b = second.histograms[name].orEmpty()
                    val an = a.values.sum(); val bn = b.values.sum()
                    val bins = (a.keys + b.keys).sorted()
                    val tv = if (an == 0L || bn == 0L) null else bins.sumOf {
                        abs(rate(a[it] ?: 0, an) - rate(b[it] ?: 0, bn))
                    } / 2
                    out.append("\n**${cell(name)}** — n1=$an, n2=$bn, TV=${tv?.let { decimal(it) } ?: "N/A"}\n\n")
                    out.append("| Value | Count 1 | % 1 | Count 2 | % 2 | Delta pp |\n|---|---:|---:|---:|---:|---:|\n")
                    for (bin in bins) {
                        val ac = a[bin] ?: 0L; val bc = b[bin] ?: 0L
                        out.append("| ${cell(bin)} | $ac | ${percent(ac, an)} | $bc | ${percent(bc, bn)} | ")
                        out.append(if (an == 0L || bn == 0L) "N/A" else decimal(100 * (rate(bc, bn) - rate(ac, an))))
                        out.append(" |\n")
                    }
                }
            }
        }
        val result = comparison.writeDiff(metadata, outputDirectory)
        comparisonPassed = result.passed
        metadata["comparisonSummary"] = result.json
        File(outputDirectory, "audit_after.json").bufferedWriter(Charsets.UTF_8).use { writeJson(it, metadata) }
        File(outputDirectory, "audit_report_after.md").appendText("\n## AS-IS / TO-BE conclusion\n\n" +
            "${result.json["trainerConclusions"]}\n\nFull BEFORE/AFTER values, all strict violations, statistical failures, new metrics and limitations: [audit_diff.md](audit_diff.md).\n")
        comparison.verifyInputsUnchanged()
    }

    private fun differences(): List<Map<String, Any?>> = groups.groupBy { it.key() }.map { (key, pair) ->
        val a = pair.first { it.run == 1 }; val b = pair.first { it.run == 2 }
        linkedMapOf("group" to key, "questionCountDelta" to b.questions - a.questions,
            "issueCountDelta" to b.issues.values.sum() - a.issues.values.sum(),
            "timings" to (a.timings.keys + b.timings.keys).sorted().associateWith { name ->
                val at = timingSummary(a.timings[name].orEmpty()); val bt = timingSummary(b.timings[name].orEmpty())
                linkedMapOf("run1" to at, "run2" to bt, "deltaNs" to listOf("p50_ns", "p95_ns", "max_ns").associateWith { stat ->
                    val av = at[stat]; val bv = bt[stat]
                    if (av == null || bv == null) null else bv - av
                })
            },
            "histograms" to (a.histograms.keys + b.histograms.keys).sorted().associateWith { name ->
                val ah = a.histograms[name].orEmpty(); val bh = b.histograms[name].orEmpty()
                val an = ah.values.sum(); val bn = bh.values.sum()
                val bins = (ah.keys + bh.keys).sorted()
                linkedMapOf("n1" to an, "n2" to bn,
                    "totalVariation" to if (an == 0L || bn == 0L) null else bins.sumOf {
                        abs(rate(ah[it] ?: 0, an) - rate(bh[it] ?: 0, bn))
                    } / 2,
                    "bins" to bins.associateWith { bin ->
                        val ac = ah[bin] ?: 0L; val bc = bh[bin] ?: 0L
                        linkedMapOf("count1" to ac, "count2" to bc, "deltaCount" to bc - ac,
                            "percent1" to if (an == 0L) null else 100 * rate(ac, an),
                            "percent2" to if (bn == 0L) null else 100 * rate(bc, bn),
                            "deltaPercentagePoints" to if (an == 0L || bn == 0L) null else 100 * (rate(bc, bn) - rate(ac, an)))
                    })
            })
    }
}

private class AuditGroup(val kind: String, val level: String, val operation: String, val run: Int,
                         val requested: Int, val boundary: String) {
    var questions = 0L
    var attemptedQuestions = 0L
    var sessionAttempts = 0L
    var completedSessions = 0L
    val histograms = sortedMapOf<String, MutableMap<String, Long>>()
    val timings = sortedMapOf<String, MutableList<Long>>()
    val issues = sortedMapOf<String, Long>()
    private val examples = mutableListOf<String>()
    private val globalKeys = mutableMapOf<String, MutableSet<String>>()
    private val sessionKeys = mutableMapOf<String, MutableSet<String>>()
    private var sessionQuestions = 0
    private var previous: String? = null
    private var streakLength = 0
    private var maximumStreak = 0
    private var sequenceDigest = MessageDigest.getInstance("SHA-256")
    private val sessionFingerprints = HashSet<String>()
    private var observationContext = ""

    fun key() = "$kind/$level/$operation"
    fun hist(name: String, value: Any) {
        val h = histograms.getOrPut(name) { sortedMapOf() }
        if (value is Boolean) { h.putIfAbsent("true", 0L); h.putIfAbsent("false", 0L) }
        val bin = value.toString()
        h[bin] = (h[bin] ?: 0L) + 1
    }
    fun zero(name: String, value: String) { histograms.getOrPut(name) { sortedMapOf() }.putIfAbsent(value, 0L) }
    fun verify(valid: Boolean, category: String, message: String) {
        hist("validation.$category", valid)
        if (!valid) issue(category, message)
    }
    private fun issue(category: String, message: String) {
        issues[category] = (issues[category] ?: 0L) + 1
        if (examples.size < 20) examples.add("$category: $observationContext $message")
    }
    fun <T> generate(timing: String, context: String, block: () -> T): T? {
        val start = System.nanoTime()
        var failure: Exception? = null
        val result = try { block() } catch (caught: Exception) {
            failure = caught
            null
        } finally { timings.getOrPut(timing) { mutableListOf() }.add(System.nanoTime() - start) }
        hist("generation.call_succeeded", failure == null)
        failure?.let { issue("generation_exception", "$context ${it.javaClass.name}: ${it.message}") }
        return result
    }
    fun observe(context: String, block: () -> Unit) {
        observationContext = context
        try { block() } catch (failure: Exception) {
            issue("observation_or_session_exception", "$context ${failure.javaClass.name}: ${failure.message}")
        } finally { observationContext = "" }
    }
    fun startSession() {
        sessionAttempts++
        sessionKeys.clear(); sessionQuestions = 0; previous = null; streakLength = 0; maximumStreak = 0
        sequenceDigest = MessageDigest.getInstance("SHA-256")
    }
    fun keys(exact: String, canonical: String, structure: String) {
        sessionQuestions++
        val exactRepeated = exact in globalKeys["exact"].orEmpty()
        val canonicalRepeated = canonical in globalKeys["canonical_or_mirror"].orEmpty()
        hist("repeat.whole_run.canonical_or_mirror_without_exact", canonicalRepeated && !exactRepeated)
        for ((name, key) in listOf("exact" to exact, "canonical_or_mirror" to canonical, "structure" to structure)) {
            hist("repeat.whole_run.$name", !globalKeys.getOrPut(name) { HashSet() }.add(key))
            hist("repeat.within_set_or_window.$name", !sessionKeys.getOrPut(name) { HashSet() }.add(key))
        }
        sequenceDigest.update(exact.toByteArray(Charsets.UTF_8)); sequenceDigest.update(0.toByte())
    }
    fun streak(value: String) {
        if (previous == value) streakLength++ else {
            if (streakLength > 0) hist("streak.maximal_run_length", streakLength)
            previous = value; streakLength = 1
        }
        maximumStreak = maxOf(maximumStreak, streakLength)
    }
    fun completeWindowIfSize(expected: Int) {
        if (sessionQuestions == expected) completedSessions++
    }
    fun endSession() {
        if (streakLength > 0) hist("streak.maximal_run_length", streakLength)
        hist("streak.maximum_per_set_or_window", maximumStreak)
        hist("session.observed_size", sessionQuestions)
        for (name in listOf("exact", "canonical_or_mirror", "structure")) {
            val distinct = sessionKeys[name]?.size ?: 0
            hist("session.distinct.$name", distinct)
            hist("session.duplicate_occurrences.$name", sessionQuestions - distinct)
            hist("session.all_unique.$name", if (sessionQuestions == 0) "NO_OBSERVATIONS" else (distinct == sessionQuestions).toString())
        }
        if (sessionQuestions > 0) {
            val fingerprint = sequenceDigest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            hist("session.repeated_exact_sequence", !sessionFingerprints.add(fingerprint))
        }
    }
    fun json(): Map<String, Any?> = linkedMapOf(
        "trainer" to kind, "level" to level, "operation" to operation, "run" to run,
        "requested" to requested, "requestedUnit" to if (kind == "arithmetic") "questions" else "sessions",
        "boundary" to boundary, "sessionAttempts" to sessionAttempts, "completedProductionSetsOrEquationWindows" to completedSessions,
        "attemptedQuestions" to attemptedQuestions, "observedQuestions" to questions,
        "seedRange" to if (kind == "arithmetic") null else listOf(1 + (run - 1) * SESSION_COUNT, run * SESSION_COUNT),
        "histograms" to histograms.mapValues { (_, bins) ->
            val n = bins.values.sum()
            linkedMapOf("observations" to n, "bins" to bins.mapValues { (_, count) ->
                linkedMapOf("count" to count, "percent" to if (n == 0L) null else 100 * rate(count, n))
            })
        }, "timings" to timings.mapValues { timingSummary(it.value) }, "issues" to issues, "issueExamples" to examples
    )
    fun markdown(out: Appendable) {
        out.append("\n## ${cell(key())} — run $run\n\n")
        out.append("Requested: $requested ${if (kind == "arithmetic") "questions" else "sessions"}; ")
        out.append("observed questions: $questions; attempted questions: $attemptedQuestions; set/window attempts: $sessionAttempts; ")
        out.append("completed production sets/equation windows: $completedSessions; boundary: $boundary.\n\n")
        out.append(if (kind == "arithmetic") "Seed: unavailable (Random.Default).\n\n" else "Seeds: ${1 + (run - 1) * SESSION_COUNT}..${run * SESSION_COUNT}.\n\n")
        out.append("| Timing unit | Calls | p50 ns | p95 ns | max ns |\n|---|---:|---:|---:|---:|\n")
        for ((name, samples) in timings) {
            val t = timingSummary(samples)
            out.append("| $name | ${t["count"]} | ${t["p50_ns"]} | ${t["p95_ns"]} | ${t["max_ns"]} |\n")
        }
        out.append("\nFailure shares below use all recorded issue events, not questions; per-check failure rates are in validation histograms.\n\n")
        out.append("| Failure/violation category | Absolute count | % of issue events |\n|---|---:|---:|\n")
        if (issues.isEmpty()) out.append("| None observed | 0 | N/A |\n")
        issues.forEach { (name, count) -> out.append("| ${cell(name)} | $count | ${percent(count, issues.values.sum())} |\n") }
        examples.forEach { out.append("\n- ${cell(it)}") }
        out.append("\n")
        val matrix = histograms.filterKeys { it.startsWith("fact_matrix.row_") }
        if (matrix.isNotEmpty()) {
            val columns = matrix.values.flatMap { it.keys }.distinct().sortedBy { it.toInt() }
            out.append("\n### Tabular fact matrix\n\nEach cell is count (% of all $questions observed questions); row-conditional percentages follow in the individual row histograms.\n\n")
            out.append("| ${if (operation == "DIVISION") "Divisor / quotient" else "First / second factor"} | ${columns.joinToString(" | ")} |\n")
            out.append("|---|${columns.joinToString("|") { "---:" }}|\n")
            matrix.entries.sortedBy { it.key.substringAfterLast('_').toInt() }.forEach { (row, bins) ->
                out.append("| ${row.substringAfterLast('_')} | ")
                out.append(columns.joinToString(" | ") { "${bins[it] ?: 0L} (${percent(bins[it] ?: 0L, questions)}%)" })
                out.append(" |\n")
            }
        }
        for ((metric, bins) in histograms) {
            val n = bins.values.sum()
            out.append("\n### ${cell(metric)} — observations=$n\n\n| Value | Count | Percent of observations |\n|---|---:|---:|\n")
            bins.forEach { (value, count) -> out.append("| ${cell(value)} | $count | ${percent(count, n)} |\n") }
        }
    }
}

/** Delegation observes production randomness; it supplies no seed or preferred category. */
private class AuditArithmeticRandom : Random() {
    var initialRoll: Int? = null
    override fun nextBits(bitCount: Int) = Random.Default.nextBits(bitCount)
    override fun nextInt(until: Int): Int = Random.Default.nextInt(until).also {
        if (initialRoll == null) { check(until == 100); initialRoll = it }
    }
}

private class AuditArithmeticRepository(private val random: AuditArithmeticRandom) : GameRepository by GameRepositoryImpl {
    override fun generateQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?) =
        GameRepositoryImpl.generateQuestion(level, countOfOptions, random, history)
    override fun generateSubtractionQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?) =
        GameRepositoryImpl.generateSubtractionQuestion(level, countOfOptions, random, history)
    override fun generateMultiplicationQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?) =
        GameRepositoryImpl.generateMultiplicationQuestion(level, countOfOptions, random, history)
    override fun generateDivisionQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory?) =
        GameRepositoryImpl.generateDivisionQuestion(level, countOfOptions, random, history)
}

private fun auditPrimaryCategory(level: Level, operation: Question.Operation, roll: Int): String {
    if (operation == Question.Operation.MULTIPLICATION || operation == Question.Operation.DIVISION) {
        val one = when (level) { Level.TEST -> 40; Level.EASY -> 25; Level.NORMAL -> 15; Level.HARD -> 10 }
        return if (roll < one) "ONE" else "BASIC"
    }
    val (zero, one) = when (level) {
        Level.TEST -> 30 to 30; Level.EASY -> 15 to 20; Level.NORMAL -> 10 to 15; Level.HARD -> 5 to 10
    }
    return if (roll < zero) "ZERO" else if (roll < zero + one) "ONE" else "BASIC"
}

private fun auditArithmeticCategory(operation: Question.Operation, a: Int, b: Int, result: Int): String {
    val values = when (operation) {
        Question.Operation.ADDITION, Question.Operation.MULTIPLICATION -> listOf(a, b)
        Question.Operation.SUBTRACTION -> listOf(a, b, result)
        Question.Operation.DIVISION -> listOf(b, result)
    }
    return if (0 in values) "ZERO" else if (1 in values) "ONE" else "BASIC"
}

private fun auditArithmeticFact(q: Question): String = when (q.operation) {
    Question.Operation.ADDITION, Question.Operation.MULTIPLICATION ->
        "${minOf(q.firstOperand, q.secondOperand)}:${maxOf(q.firstOperand, q.secondOperand)}"
    Question.Operation.SUBTRACTION -> "${q.firstOperand}:${q.secondOperand}"
    Question.Operation.DIVISION -> "${q.secondOperand}:${q.result}"
}

/** Exhaustion oracle over allowed mathematical pairs, not another question generator. */
private fun auditHasAllowedCategory(level: Level, operation: Question.Operation, category: String,
                                    position: Question.UnknownPosition, history: ArithmeticHistory): Boolean {
    val elementary = operation == Question.Operation.ADDITION || operation == Question.Operation.SUBTRACTION
    val maximum = if (elementary) GameRepositoryImpl.getGameSettings(level).maxSumValue else level.maxFactor
    for (first in (if (elementary) 0 else 1)..maximum) for (second in (if (elementary) 0 else 1)..maximum) {
        val a: Int; val b: Int; val result: Int
        when (operation) {
            Question.Operation.ADDITION -> { if (first + second > maximum) continue; a = first; b = second; result = a + b }
            Question.Operation.SUBTRACTION -> { if (second > first) continue; a = first; b = second; result = a - b }
            Question.Operation.MULTIPLICATION -> { a = first; b = second; result = a * b }
            Question.Operation.DIVISION -> { a = first * second; b = first; result = second }
        }
        if (auditArithmeticCategory(operation, a, b, result) != category) continue
        val answer = if (position == Question.UnknownPosition.RESULT) result else b
        if (history.permits(if (operation == Question.Operation.DIVISION) b else a,
                if (operation == Question.Operation.DIVISION) result else b, answer)) return true
    }
    return false
}

private fun auditComparisonSet(g: AuditGroup, level: ComparisonLevel, questions: List<ComparisonQuestion>) {
    val size = when (level) { ComparisonLevel.TEST -> 24; ComparisonLevel.EASY -> 45; ComparisonLevel.NORMAL -> 36; ComparisonLevel.HARD -> 30 }
    val less = questions.count { it.correctSign == ComparisonSign.LESS }
    val equal = questions.count { it.correctSign == ComparisonSign.EQUAL }
    val greater = questions.count { it.correctSign == ComparisonSign.GREATER }
    val counts = Triple(less, equal, greater)
    g.verify(questions.size == size && questions.all { it.level == level }, "comparison_size", "size/level mismatch")
    g.verify(when (level) {
        ComparisonLevel.TEST -> counts == Triple(10, 3, 11) || counts == Triple(11, 3, 10)
        ComparisonLevel.EASY -> counts == Triple(20, 5, 20)
        ComparisonLevel.NORMAL -> counts == Triple(12, 12, 12)
        ComparisonLevel.HARD -> counts == Triple(10, 10, 10)
    }, "comparison_sign_quotas", "sign counts=$counts")
    g.verify(questions.windowed(4).none { run -> run.all { it.correctSign == run.first().correctSign } },
        "comparison_sign_series", "series exceeds 3")
    g.verify(questions.map(ComparisonCanonicalKey::of).toSet().size == size, "comparison_uniqueness", "canonical duplicates")
    if (level == ComparisonLevel.TEST) return
    val distances = ComparisonDistance.entries.map { category -> questions.count { ComparisonDistanceClassifier.classify(it) == category } }
    val close = distances[ComparisonDistance.CLOSE.ordinal]; val medium = distances[ComparisonDistance.MEDIUM.ordinal]
    val far = distances[ComparisonDistance.FAR.ordinal]
    g.verify(when (level) {
        ComparisonLevel.EASY -> close == 12 && medium == 14 && far == 14
        ComparisonLevel.NORMAL -> close == 7 && setOf(medium, far) == setOf(8, 9)
        ComparisonLevel.HARD -> close == 6 && medium == 7 && far == 7
        else -> false
    }, "comparison_distance_quotas", "distances=$distances")
    if (level == ComparisonLevel.EASY) return
    val expressions = questions.flatMap { listOf(it.left, it.right).filterIsInstance<ComparisonSide.Expression>() }
    val complex = expressions.count { ComparisonDifficultyClassifier.classify(level, it) == ComparisonDifficulty.COMPLEX }
    g.verify(expressions.size == (if (level == ComparisonLevel.NORMAL) 36 else 60) &&
        complex == (if (level == ComparisonLevel.NORMAL) 22 else 42), "comparison_difficulty_quotas", "complex=$complex/${expressions.size}")
    val groups = questions.map { q ->
        val e = listOf(q.left, q.right).filterIsInstance<ComparisonSide.Expression>()
        if (level == ComparisonLevel.NORMAL) e.single().operation.name else {
            g.hist("hard.identical_expressions", q.left == q.right)
            g.verify(q.left != q.right, "comparison_identical_expressions", "identical HARD sides")
            when (e.count { it.operation == ComparisonOperation.ADDITION || it.operation == ComparisonOperation.SUBTRACTION }) {
                2 -> "ARITHMETIC"; 0 -> "TABULAR"; else -> "MIXED"
            }
        }
    }
    val count = if (level == ComparisonLevel.NORMAL) 4 else 3
    g.verify(groups.chunked(count).all { it.size == count && it.toSet().size == count } &&
        groups.zipWithNext().none { (a, b) -> a == b }, "comparison_operation_order", "operation rounds/adjacency")
}

private fun auditEquationCanonical(q: Equation): String {
    fun part(e: EquationExpression): String = when (e) {
        is EquationExpression.Number -> "n${e.value};"
        EquationExpression.X -> "x"
        is EquationExpression.Group -> part(e.expression)
        is EquationExpression.Binary -> {
            val children = listOf(part(e.left), part(e.right))
            val ordered = if (e.operation == EquationExpression.Operation.ADD || e.operation == EquationExpression.Operation.MULTIPLY) children.sorted() else children
            "${e.operation}(${ordered.joinToString(",")})"
        }
    }
    return listOf(part(q.left), part(q.right)).sorted().joinToString("=")
}

private fun integerOperation(operation: String, a: Long, b: Long): Long? = when (operation) {
    "ADDITION" -> a + b
    "SUBTRACTION" -> a - b
    "MULTIPLICATION" -> a * b
    "DIVISION" -> if (b == 0L || a % b != 0L) null else a / b
    else -> error("Unknown operation $operation")
}

private fun sideRecord(side: ComparisonSide): String = when (side) {
    is ComparisonSide.Number -> "N:${side.value}"
    is ComparisonSide.Expression -> "${side.operation}:${side.firstOperand}:${side.secondOperand}"
}
private fun sideStructure(side: ComparisonSide): String = when (side) {
    is ComparisonSide.Number -> "N"
    is ComparisonSide.Expression -> "${side.operation}(n,n)"
}

private fun sourceFractions(e: FractionExercise<out FractionAnswer>): List<Fraction> = when (e) {
    is FractionExercise.IdentifyFraction -> listOf(Fraction(e.shadedParts, e.totalParts))
    is FractionExercise.IdentifyNumerator -> listOf(e.source)
    is FractionExercise.IdentifyDenominator -> listOf(e.source)
    is FractionExercise.Reduce -> listOf(e.source)
    is FractionExercise.ToMixedNumber -> listOf(e.source)
    is FractionExercise.Compare -> listOf(e.left, e.right)
    is FractionExercise.Add -> listOf(e.left, e.right)
    is FractionExercise.Subtract -> listOf(e.left, e.right)
}
private fun fractionExpected(e: FractionExercise<out FractionAnswer>): Rational = when (e) {
    is FractionExercise.IdentifyFraction -> Rational.of(e.shadedParts.toLong(), e.totalParts.toLong())
    is FractionExercise.IdentifyNumerator -> Rational.of(e.source.numerator.toLong())
    is FractionExercise.IdentifyDenominator -> Rational.of(e.source.denominator.toLong())
    is FractionExercise.Reduce -> Rational.of(e.source)
    is FractionExercise.ToMixedNumber -> Rational.of(e.source)
    is FractionExercise.Add -> Rational.of(e.left) + Rational.of(e.right)
    is FractionExercise.Subtract -> Rational.of(e.left) - Rational.of(e.right)
    is FractionExercise.Compare -> Rational.of(Rational.of(e.left).compareTo(Rational.of(e.right)).toLong())
}
private fun answerValue(answer: FractionAnswer): Rational = when (answer) {
    is FractionAnswer.Integer -> Rational.of(answer.value.toLong())
    is FractionAnswer.FractionValue -> Rational.of(answer.value)
    is FractionAnswer.MixedNumber -> Rational.of(answer.wholePart.toLong()) + Rational.of(answer.fractionalPart)
    is FractionAnswer.Sign -> Rational.of(answer.value.comparison.toLong())
}

/** Independent exact arithmetic oracle, never used to select/generate a production question. */
private data class Rational private constructor(val n: BigInteger, val d: BigInteger) : Comparable<Rational> {
    operator fun plus(other: Rational) = normalized(n * other.d + other.n * d, d * other.d)
    operator fun minus(other: Rational) = normalized(n * other.d - other.n * d, d * other.d)
    fun absolute() = normalized(n.abs(), d)
    override fun compareTo(other: Rational) = (n * other.d).compareTo(other.n * d)
    override fun toString() = "$n/$d"
    companion object {
        fun of(n: Long, d: Long = 1) = normalized(BigInteger.valueOf(n), BigInteger.valueOf(d))
        fun of(f: Fraction) = of(f.numerator.toLong(), f.denominator.toLong())
        private fun normalized(n: BigInteger, d: BigInteger): Rational {
            require(d.signum() != 0)
            val gcd = n.gcd(d)
            val sign = BigInteger.valueOf(d.signum().toLong())
            return Rational(n / gcd * sign, d / gcd * sign)
        }
    }
}

private fun gcd(first: Long, second: Long): Long {
    var a = abs(first); var b = abs(second)
    while (b != 0L) { val remainder = a % b; a = b; b = remainder }
    return a
}

private fun evaluate(e: EquationExpression, x: Int, maximum: Int): BigInteger? {
    val value = when (e) {
        is EquationExpression.Number -> BigInteger.valueOf(e.value.toLong())
        EquationExpression.X -> BigInteger.valueOf(x.toLong())
        is EquationExpression.Group -> return evaluate(e.expression, x, maximum)
        is EquationExpression.Binary -> {
            val a = evaluate(e.left, x, maximum) ?: return null
            val b = evaluate(e.right, x, maximum) ?: return null
            when (e.operation) {
                EquationExpression.Operation.ADD -> a + b
                EquationExpression.Operation.SUBTRACT -> a - b
                EquationExpression.Operation.MULTIPLY -> a * b
                EquationExpression.Operation.DIVIDE -> {
                    if (b == BigInteger.ZERO || a.remainder(b) != BigInteger.ZERO) return null
                    a / b
                }
            }
        }
    }
    return value.takeIf { it.signum() >= 0 && it <= BigInteger.valueOf(maximum.toLong()) }
}
private fun ast(e: EquationExpression, structural: Boolean): String = when (e) {
    is EquationExpression.Number -> if (structural) "n" else e.value.toString()
    EquationExpression.X -> "x"
    is EquationExpression.Group -> "group(${ast(e.expression, structural)})"
    is EquationExpression.Binary -> "${e.operation}(${ast(e.left, structural)},${ast(e.right, structural)})"
}
private fun unknownPaths(e: EquationExpression, path: String): List<String> = when (e) {
    is EquationExpression.Number -> emptyList()
    EquationExpression.X -> listOf(path)
    is EquationExpression.Group -> unknownPaths(e.expression, "$path.group")
    is EquationExpression.Binary -> unknownPaths(e.left, "$path.left") + unknownPaths(e.right, "$path.right")
}
private fun operationCount(e: EquationExpression): Int = when (e) {
    is EquationExpression.Number, EquationExpression.X -> 0
    is EquationExpression.Group -> operationCount(e.expression)
    is EquationExpression.Binary -> 1 + operationCount(e.left) + operationCount(e.right)
}
private fun operationNames(e: EquationExpression): List<String> = when (e) {
    is EquationExpression.Number, EquationExpression.X -> emptyList()
    is EquationExpression.Group -> operationNames(e.expression)
    is EquationExpression.Binary -> listOf(e.operation.name) + operationNames(e.left) + operationNames(e.right)
}
private fun unknownDepth(e: EquationExpression): Int? = when (e) {
    is EquationExpression.Number -> null
    EquationExpression.X -> 0
    is EquationExpression.Group -> unknownDepth(e.expression)
    is EquationExpression.Binary -> (unknownDepth(e.left) ?: unknownDepth(e.right))?.plus(1)
}
private fun factKey(operation: String, a: Long, b: Long, result: Long): String {
    val pair = if (operation == "ADDITION" || operation == "MULTIPLICATION") listOf(a, b).sorted() else listOf(a, b)
    return "$operation:${pair[0]}:${pair[1]}:$result"
}
private fun elementaryFact(q: Equation, x: Int, maximum: Int): String? {
    val expression = (q.left as? EquationExpression.Binary) ?: (q.right as? EquationExpression.Binary) ?: return null
    if (operationCount(q.left) + operationCount(q.right) != 1) return null
    val a = evaluate(expression.left, x, maximum)?.toLong() ?: return null
    val b = evaluate(expression.right, x, maximum)?.toLong() ?: return null
    val result = evaluate(expression, x, maximum)?.toLong() ?: return null
    val op = when (expression.operation) {
        EquationExpression.Operation.ADD -> "ADDITION"
        EquationExpression.Operation.SUBTRACT -> "SUBTRACTION"
        EquationExpression.Operation.MULTIPLY -> "MULTIPLICATION"
        EquationExpression.Operation.DIVIDE -> "DIVISION"
    }
    return factKey(op, a, b, result)
}

private fun timingSummary(samples: List<Long>): Map<String, Long?> {
    val sorted = samples.sorted()
    fun percentile(p: Double) = if (sorted.isEmpty()) null else sorted[(ceil(p * sorted.size).toInt() - 1).coerceAtLeast(0)]
    return linkedMapOf("count" to samples.size.toLong(), "p50_ns" to percentile(.50), "p95_ns" to percentile(.95), "max_ns" to sorted.lastOrNull())
}
private fun rate(count: Long, n: Long): Double = if (n == 0L) 0.0 else count.toDouble() / n
private fun decimal(value: Double) = String.format(Locale.ROOT, "%.6f", value)
private fun percent(count: Long, n: Long) = if (n == 0L) "N/A" else decimal(100 * rate(count, n))
private fun cell(value: String) = value.replace("|", "\\|").replace("\r", " ").replace("\n", " ")
private fun projectRoot(): File {
    var candidate: File? = File(System.getProperty("user.dir")).absoluteFile
    while (candidate != null) {
        if (File(candidate, "settings.gradle").isFile && File(candidate, "app/build.gradle").isFile) return candidate
        candidate = candidate.parentFile
    }
    error("Project root not found; set AUDIT_OUT to an explicit directory")
}

/** Streaming JSON output: no dependency on Android's stub org.json in local unit tests. */
private fun writeJson(out: Appendable, value: Any?) {
    when (value) {
        null -> out.append("null")
        is String -> {
            out.append('"')
            value.forEach { c ->
                when (c) {
                    '"' -> out.append("\\\"")
                    '\\' -> out.append("\\\\")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    else -> if (c.code < 32) out.append(String.format(Locale.ROOT, "\\u%04x", c.code)) else out.append(c)
                }
            }
            out.append('"')
        }
        is Number, is Boolean -> out.append(value.toString())
        is Map<*, *> -> {
            out.append('{')
            value.entries.forEachIndexed { index, entry ->
                if (index > 0) out.append(',')
                writeJson(out, entry.key.toString()); out.append(':'); writeJson(out, entry.value)
            }
            out.append('}')
        }
        is Iterable<*> -> {
            out.append('[')
            value.forEachIndexed { index, item -> if (index > 0) out.append(','); writeJson(out, item) }
            out.append(']')
        }
        else -> error("Unsupported JSON value ${value.javaClass.name}")
    }
}
