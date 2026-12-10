package com.voxly.presentation.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.navigation3.runtime.NavKey

class TopLevelBackStack<T: Any>(startKey: T) {

    private var topLevelStacks: LinkedHashMap<T, SnapshotStateList<T>> = linkedMapOf(
        startKey to mutableStateListOf(startKey)
    )

    var topLevelKey by mutableStateOf(startKey)
        private set

    val backStack: SnapshotStateList<T> = mutableStateListOf(startKey)

    private fun updateBackStack() =
        backStack.apply {
            clear()
            addAll(topLevelStacks.flatMap { it.value })
        }

    fun addTopLevel(key: T) {
        if (topLevelStacks[key] == null) {
            topLevelStacks[key] = mutableStateListOf(key)
        } else {
            topLevelStacks.apply {
                remove(key)?.let {
                    put(key, it)
                }
            }
        }
        topLevelKey = key
        updateBackStack()
    }

    fun add(key: T) {
        topLevelStacks[topLevelKey]?.add(key)
        updateBackStack()
    }

    /**
     * Replace the current screen with [key] in one backstack update. Used when a screen hands
     * off to another (scanner → editor): pop-then-push would play two separate transitions and
     * flash the screen underneath in between.
     */
    fun replaceLast(key: T) {
        val stack = topLevelStacks[topLevelKey] ?: return
        if (stack.isEmpty()) return
        stack[stack.lastIndex] = key
        updateBackStack()
    }

    fun removeLast(): Boolean {
        val stack = topLevelStacks[topLevelKey] ?: return false
        // Pop within the current tab first.
        if (stack.size > 1) {
            stack.removeLast()
            updateBackStack()
            return true
        }
        // At the tab root: return to the previously visited tab (tab keys are kept in visit
        // order by addTopLevel) instead of exiting while other tabs are still in history.
        if (topLevelStacks.size <= 1) return false
        topLevelStacks.remove(topLevelKey)
        topLevelKey = topLevelStacks.keys.last()
        updateBackStack()
        return true
    }
}
