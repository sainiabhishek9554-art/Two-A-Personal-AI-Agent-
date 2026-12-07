package com.Two.assistant.voice

import java.util.LinkedList

class ConversationMemory(private val maxTurns: Int = 12) {
    data class Turn(val role: String, val content: String)

    private val turns = LinkedList<Turn>()
    private val lock = Any()

    fun addTurn(role: String, content: String) {
        synchronized(lock) {
            turns.add(Turn(role, content))
            while (turns.size > maxTurns) {
                turns.removeFirst()
            }
        }
    }

    fun recap(): String {
        synchronized(lock) {
            if (turns.isEmpty()) return ""
            val sb = StringBuilder()
            for (turn in turns) {
                val label = if (turn.role.equals("user", ignoreCase = true)) "User" else "You"
                sb.append("$label: ${turn.content}\n")
            }
            val res = sb.toString().trim()
            return if (res.length > 1600) {
                res.takeLast(1600)
            } else {
                res
            }
        }
    }

    fun getTurns(): List<Turn> {
        synchronized(lock) {
            return turns.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            turns.clear()
        }
    }

    fun isEmpty(): Boolean {
        synchronized(lock) {
            return turns.isEmpty()
        }
    }
}
