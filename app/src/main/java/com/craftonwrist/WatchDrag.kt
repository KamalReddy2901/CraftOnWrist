package com.craftonwrist

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import kotlin.math.abs

internal data class DraggableTask(
    val task: Task,
    val sectionId: String,
    val accent: Color,
    val metadata: String?,
)

internal class WatchDrag {
    data class Lift(
        val row: DraggableTask,
        val fingerY: Float,
        val grabOffset: Float,
        val rowHeight: Int,
    ) {
        val centerY get() = fingerY - grabOffset
    }

    var lift by mutableStateOf<Lift?>(null)
        private set
    var moving by mutableStateOf(false)
        private set
    var target by mutableStateOf<TaskEdit.Move?>(null)
        private set

    fun start(state: ScalingLazyListState, rows: Map<String, DraggableTask>, fingerY: Float, height: Int): Boolean {
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull {
            val center = height / 2f + it.offset
            fingerY >= center - it.size / 2f && fingerY <= center + it.size / 2f
        } ?: return false
        val row = rows[item.key] ?: return false
        lift = Lift(row, fingerY, fingerY - (height / 2f + item.offset), item.unadjustedSize)
        return true
    }

    fun update(state: ScalingLazyListState, rows: Map<String, DraggableTask>, fingerY: Float, height: Int) {
        val active = lift?.copy(fingerY = fingerY) ?: return
        lift = active
        moving = true
        val siblings = rows.values.filter { it.sectionId == active.row.sectionId }.map { it.task.id }
        val sourceIndex = siblings.indexOf(active.row.task.id)
        if (sourceIndex < 0) {
            target = null
            return
        }
        val visible = state.layoutInfo.visibleItemsInfo
        val down = visible.lastOrNull {
            siblings.indexOf(it.key) > sourceIndex && active.centerY >= height / 2f + it.offset
        }
        val up = visible.firstOrNull {
            siblings.indexOf(it.key) in 0 until sourceIndex && active.centerY <= height / 2f + it.offset
        }
        val anchor = down ?: up
        target = anchor?.let {
            TaskEdit.Move(active.row.sectionId, active.row.task.id, it.key as String, before = down == null)
        }
    }

    fun clear() {
        lift = null
        moving = false
        target = null
    }
}

internal fun Modifier.holdToReorder(
    state: ScalingLazyListState,
    dragState: WatchDrag,
    rows: () -> Map<String, DraggableTask>,
    enabled: () -> Boolean,
    onLift: () -> Unit,
    onDrop: (TaskEdit.Move) -> Unit,
): Modifier = pointerInput(state, dragState) {
    try {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // The checkbox keeps its own touch target.
            if (!enabled() || down.position.x < 63.dp.toPx()) return@awaitEachGesture
            val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            if (!enabled() || !dragState.start(state, rows(), held.position.y, size.height)) return@awaitEachGesture
            held.consume()
            onLift()
            var finished = false
            while (enabled()) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == held.id } ?: break
                if (change.isConsumed || event.changes.any { it.id != held.id && it.pressed }) break
                change.consume()
                if (!change.pressed) {
                    finished = change.previousPressed && change.position.y in 0f..size.height.toFloat()
                    break
                }
                if (dragState.moving || abs(change.position.y - held.position.y) >= 5.dp.toPx()) {
                    dragState.update(state, rows(), change.position.y, size.height)
                }
            }
            val move = dragState.target
            dragState.clear()
            if (finished && move != null && enabled()) onDrop(move)
        }
    } finally {
        dragState.clear()
    }
}
