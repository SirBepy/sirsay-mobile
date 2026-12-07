package com.github.gafiatulin.parakeetflow.core.model

data class AppContext(
    val packageName: String = "",
    val appLabel: String = "",
    val activityTitle: String = "",
    val isPassword: Boolean = false
)
