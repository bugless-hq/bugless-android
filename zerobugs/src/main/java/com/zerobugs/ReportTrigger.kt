package com.zerobugs

/** Selects the automatic event used to open the report selector. */
enum class ReportTrigger {
    /** Open after a shake while a host activity is in the foreground. */
    SHAKE,

    /** Open after an Android system screenshot of the foreground activity on API 34 or later. */
    SCREENSHOT,

    /** Open only when the host calls a report presentation API. */
    MANUAL
}
