package me.proton.jobforandroid.compositionofnumbers.presentation

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.databinding.BindingAdapter
import me.proton.jobforandroid.compositionofnumbers.R
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import kotlin.math.roundToInt

@BindingAdapter("numberAsText")
fun bindNumberAsText(textView: TextView, number: Int) {
    textView.text = String.format(textView.resources.configuration.locales[0], "%d", number)
}

@BindingAdapter("fractionTopMargin")
fun bindFractionTopMargin(view: View, marginPx: Float) {
    // Data Binding resolves @dimen to pixels already; do not apply density again.
    val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
    val topMargin = marginPx.roundToInt()
    if (params.topMargin != topMargin) {
        params.topMargin = topMargin
        view.layoutParams = params
    }
}

@BindingAdapter("arithmeticQuestion", "arithmeticSolved")
@Suppress("UNUSED_PARAMETER") // solved invalidates the palette when the answer text is revealed.
fun bindArithmeticEquationColors(root: FrameLayout, question: Question?, solved: Boolean) {
    val context = root.context
    val operationColorRes = when (question?.operation) {
        Question.Operation.ADDITION -> R.color.ncs_v2_arithmetic_add
        Question.Operation.SUBTRACTION -> R.color.ncs_v2_arithmetic_subtract
        Question.Operation.MULTIPLICATION -> R.color.ncs_v2_multiplication_ink
        Question.Operation.DIVISION -> R.color.ncs_v2_division_ink
        else -> null
    }
    val operationColor = operationColorRes?.let { context.getColor(it) }
    val ink = context.getColor(R.color.ncs_v2_ink)
    val legacyYellow = context.getColor(R.color.ncs_v2_yellow)
    val strokeWidth = root.resources.getDimensionPixelSize(R.dimen.ncs_v2_stroke_regular)
    root.background = (context.getDrawable(R.drawable.ncs_v2_accent_outline)!!.mutate() as GradientDrawable).apply {
        if (operationColor != null) setStroke(strokeWidth, operationColor)
    }

    root.findViewById<TextView>(R.id.ncs_v2_equation_first_operand).setTextColor(ink)
    root.findViewById<TextView>(R.id.ncs_v2_equation_operator).setTextColor(operationColor ?: legacyYellow)
    root.findViewById<TextView>(R.id.ncs_v2_equation_result_equals).setTextColor(
        if (operationColor != null) context.getColor(R.color.ncs_v2_primary) else legacyYellow)

    root.findViewById<TextView>(R.id.ncs_v2_equation_sum).setTextColor(ink)
    root.findViewById<TextView>(R.id.ncs_v2_equation_known).setTextColor(ink)
    root.findViewById<TextView>(R.id.ncs_v2_equation_equals).setTextColor(context.getColor(R.color.ncs_v2_primary))
    root.findViewById<TextView>(R.id.ncs_v2_equation_plus).setTextColor(operationColor ?: legacyYellow)

    val slotFillRes = when (question?.operation) {
        Question.Operation.ADDITION -> R.color.ncs_v2_addition_soft
        Question.Operation.SUBTRACTION -> R.color.ncs_v2_subtraction_soft
        Question.Operation.MULTIPLICATION -> R.color.ncs_v2_multiplication_soft
        Question.Operation.DIVISION -> R.color.ncs_v2_division_soft
        else -> R.color.ncs_v2_selected
    }
    fun slotBackground() =
        (context.getDrawable(R.drawable.ncs_v2_equation_slot)!!.mutate() as GradientDrawable).apply {
            setColor(context.getColor(slotFillRes))
            setStroke(if (operationColor != null) 0 else strokeWidth, legacyYellow)
        }
    root.findViewById<TextView>(R.id.ncs_v2_equation_missing).apply {
        setTextColor(operationColor ?: legacyYellow)
        background = slotBackground()
    }
    // Assign both roles on every update, including when the unknown changes position.
    for ((id, position) in listOf(
        R.id.ncs_v2_equation_second_operand to Question.UnknownPosition.SECOND_OPERAND,
        R.id.ncs_v2_equation_result to Question.UnknownPosition.RESULT
    )) {
        val field = root.findViewById<TextView>(id)
        val unknown = question?.unknownPosition == position
        field.setTextColor(if (operationColor != null) {
            if (unknown) operationColor else ink
        } else legacyYellow)
        field.background = if (unknown) slotBackground() else null
    }
}

@BindingAdapter("arithmeticLessonExpanded")
fun bindArithmeticLessonBackground(root: FrameLayout, expanded: Boolean) {
    root.background = root.context.getDrawable(
        if (expanded) R.drawable.ncs_v2_lesson_card else R.drawable.ncs_v2_panel
    )!!.mutate().also { background ->
        if (!expanded) (background as GradientDrawable).setStroke(
            root.resources.getDimensionPixelSize(R.dimen.ncs_v2_stroke_thin),
            root.context.getColor(R.color.ncs_v2_lesson_card_border))
    }
}

