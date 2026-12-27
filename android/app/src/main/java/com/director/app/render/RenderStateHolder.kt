package com.director.app.render

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class RenderPhase {
    IDLE,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED
}

data class RenderStatus(
    val projectId: String? = null,
    val phase: RenderPhase = RenderPhase.IDLE,
    val progress: Float = 0f,
    val outputFilePath: String? = null,
    val fullLog: String = ""
)

object RenderStateHolder {
    private val _status = MutableStateFlow(RenderStatus())
    val status: StateFlow<RenderStatus> = _status.asStateFlow()

    @Volatile
    var activeSessionId: Long? = null

    fun update(transform: (RenderStatus) -> RenderStatus) {
        _status.value = transform(_status.value)
    }

    fun reset() {
        activeSessionId = null
        _status.value = RenderStatus()
    }
}
