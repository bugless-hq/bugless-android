package com.zerobugs

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

internal enum class ReportType(
    val wireValue: String,
    @StringRes val title: Int,
    @StringRes val placeholder: Int,
    @DrawableRes val icon: Int
) {
    BUG("bug", R.string.zerobugs_issue, R.string.zerobugs_issue_hint, R.drawable.zerobugs_issue),
    SUGGESTION("suggestion", R.string.zerobugs_feature, R.string.zerobugs_feature_hint, R.drawable.zerobugs_feature),
    QUESTION("question", R.string.zerobugs_question, R.string.zerobugs_question_hint, R.drawable.zerobugs_question)
}
