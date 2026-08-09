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

    fun removeLast(): Boolean {
        // Never pop the root entry of a tab — otherwise the tab's stack becomes
        // empty and `topLevelStacks.keys.last()` below throws on an empty map
        // (crash when pressing back on a root tab).
        val stack = topLevelStacks[topLevelKey] ?: return false
        if (stack.size <= 1) return false
        val removedKey = topLevelStacks[topLevelKey]?.removeLastOrNull()
        if (removedKey != null) {
            topLevelStacks.remove(removedKey)
            topLevelKey = topLevelStacks.keys.last()
            updateBackStack()
            return true
        }
        return false
    }
}
