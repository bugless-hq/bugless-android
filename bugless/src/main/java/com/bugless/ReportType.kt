package com.bugless

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

internal enum class ReportType(
    val wireValue: String,
    @StringRes val title: Int,
    @StringRes val placeholder: Int,
    @DrawableRes val icon: Int
) {
    BUG("bug", R.string.bugless_issue, R.string.bugless_issue_hint, R.drawable.bugless_issue),
    SUGGESTION("suggestion", R.string.bugless_feature, R.string.bugless_feature_hint, R.drawable.bugless_feature),
    QUESTION("question", R.string.bugless_question, R.string.bugless_question_hint, R.drawable.bugless_question)
}
