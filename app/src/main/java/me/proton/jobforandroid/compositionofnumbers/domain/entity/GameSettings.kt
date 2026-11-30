package me.proton.jobforandroid.compositionofnumbers.domain.entity

import android.os.Parcelable
import kotlinx.parcelize.IgnoredOnParcel
import kotlinx.parcelize.Parcelize

enum class ArithmeticSessionMode { TIMED, UNTIMED }

@Parcelize
data class GameSettings(

    val maxSumValue: Int,
    val minCountOfRightAnswers: Int,
    val minPercentOfRightAnswers: Int,
    val gameTimeInSeconds: Int,
    // Session configuration only; keep the result Parcel's original four-field layout.
    @IgnoredOnParcel
    val untimedQuestionCount: Int = 0,

    ) : Parcelable
