package com.Two.assistant.call

import android.content.Context
import com.Two.assistant.memory.TwoDatabase
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class UnreadNoteWithCaller(
    val note: CallNoteEntity,
    val session: CallSessionEntity?
)

data class CallSessionDetail(
    val session: CallSessionEntity,
    val turns: List<CallTurnEntity>,
    val notes: List<CallNoteEntity>
)

class CallMemoryRepository(private val dao: CallMemoryDao) {

    fun lastCallsFlow(limit: Int = 100): Flow<List<CallSessionEntity>> = dao.lastCalls(limit)

    fun byContactFlow(nameOrNumber: String): Flow<List<CallSessionEntity>> = dao.byContact(nameOrNumber)

    fun sinceFlow(sinceEpochMs: Long): Flow<List<CallSessionEntity>> = dao.since(sinceEpochMs)

    fun unreadNotesFlow(): Flow<List<CallNoteEntity>> = dao.unreadNotes()

    fun sessionFlow(sessionId: String): Flow<CallSessionEntity?> = dao.getSessionFlow(sessionId)

    fun turnsFlow(sessionId: String): Flow<List<CallTurnEntity>> = dao.turnsForSessionFlow(sessionId)

    fun notesFlow(sessionId: String): Flow<List<CallNoteEntity>> = dao.notesForSessionFlow(sessionId)

    suspend fun getSessionDetail(sessionId: String): CallSessionDetail? {
        val session = dao.getSessionOnce(sessionId) ?: return null
        val turns = dao.turnsForSessionOnce(sessionId)
        val notes = dao.notesForSessionOnce(sessionId)
        return CallSessionDetail(session = session, turns = turns, notes = notes)
    }

    suspend fun logScreenedCall(
        number: String,
        contactName: String?,
        decision: SpamDecision,
        score: Int,
        reason: String
    ): CallSessionEntity {
        val now = System.currentTimeMillis()
        val session = CallSessionEntity(
            id = "scr_${UUID.randomUUID().toString().take(10)}",
            direction = CallDirection.IN,
            number = number.ifBlank { "Private / Hidden" },
            contactName = contactName,
            startedAt = now,
            endedAt = now,
            handledBy = if (decision == SpamDecision.REJECT) CallHandledBy.BLOCKED else CallHandledBy.BOSS,
            urgency = CallUrgency.LOW,
            summary = if (decision == SpamDecision.REJECT) {
                "Call blocked automatically ($reason)"
            } else {
                "Screened & allowed ($reason)"
            },
            spamScore = score,
            spamReason = reason
        )
        dao.insertSession(session)
        return session
    }

    suspend fun logOutboundCall(
        sessionId: String,
        number: String,
        contactName: String?,
        mode: String,
        mission: String?,
        bridgeMessage: String? = null
    ): CallSessionEntity {
        val now = System.currentTimeMillis()
        val handledBy = if (mode.equals("AI", ignoreCase = true)) CallHandledBy.TWO_AI else CallHandledBy.BOSS
        val summaryText = when {
            !bridgeMessage.isNullOrBlank() -> bridgeMessage
            !mission.isNullOrBlank() -> "Outbound $mode call to ${contactName ?: number}. Mission: $mission"
            else -> "Outbound $mode call placed to ${contactName ?: number}."
        }
        val session = CallSessionEntity(
            id = sessionId,
            direction = CallDirection.OUT,
            number = number,
            contactName = contactName,
            startedAt = now,
            endedAt = now,
            handledBy = handledBy,
            urgency = CallUrgency.NORMAL,
            summary = summaryText
        )
        val initialTurns = if (!mission.isNullOrBlank()) {
            listOf(
                CallTurnEntity(
                    sessionId = sessionId,
                    ts = now,
                    speaker = CallSpeaker.SYSTEM,
                    text = "Mission: $mission",
                    mood = "focused"
                )
            )
        } else emptyList()
        dao.upsertCompleteSession(session, initialTurns, emptyList())
        return session
    }

    suspend fun saveBridgeResult(result: BridgeCallResult): CallSessionDetail {
        val existing = dao.getSessionOnce(result.sessionId)
        val session = CallSessionEntity(
            id = result.sessionId,
            direction = result.direction,
            number = result.number.ifBlank { existing?.number ?: "Unknown" },
            contactName = result.contactName ?: existing?.contactName,
            startedAt = result.startedAt,
            endedAt = result.endedAt ?: System.currentTimeMillis(),
            handledBy = if (result.spamFlag) CallHandledBy.BLOCKED else result.handledBy,
            urgency = result.urgency.uppercase(Locale.US),
            summary = result.summary.ifBlank {
                result.turns.joinToString(" ").take(180).ifBlank { "Call handled by Two." }
            },
            spamScore = if (result.spamFlag) 90 else 0,
            spamReason = if (result.spamFlag) "Flagged as spam by Cloud Bridge" else null
        )
        val turns = result.turns.map { t ->
            CallTurnEntity(
                sessionId = result.sessionId,
                ts = t.ts,
                speaker = t.speaker,
                text = t.text,
                mood = t.mood
            )
        }
        val notes = result.notes.map { n ->
            CallNoteEntity(
                sessionId = result.sessionId,
                text = n.text,
                type = n.type,
                isRead = n.isRead
            )
        }
        dao.upsertCompleteSession(session, turns, notes)
        return CallSessionDetail(session, turns, notes)
    }

    suspend fun searchCalls(query: String, limit: Int = 25): List<CallSessionEntity> {
        val clean = query.trim()
        if (clean.isEmpty()) return dao.lastCallsOnce(limit)

        val ftsToken = sanitizeFtsQuery(clean)
        val ftsHits = if (ftsToken.isNotBlank()) {
            runCatching { dao.searchSessionsFts(ftsToken, limit) }.getOrDefault(emptyList())
        } else emptyList()

        val deepHits = dao.searchCallsDeep(clean, limit)
        return (ftsHits + deepHits).distinctBy { it.id }.take(limit)
    }

    suspend fun getCallReport(
        contact: String? = null,
        sinceEpochMs: Long? = null,
        limit: Int = 10
    ): List<CallSessionDetail> {
        val base = when {
            !contact.isNullOrBlank() -> dao.byContactOnce(contact.trim())
            sinceEpochMs != null -> dao.sinceOnce(sinceEpochMs)
            else -> dao.lastCallsOnce(limit.coerceIn(1, 30))
        }.let { list ->
            if (sinceEpochMs != null) list.filter { it.startedAt >= sinceEpochMs } else list
        }.take(limit.coerceIn(1, 30))

        return base.map { session ->
            CallSessionDetail(
                session = session,
                turns = dao.turnsForSessionOnce(session.id),
                notes = dao.notesForSessionOnce(session.id)
            )
        }
    }

    suspend fun listUnreadMessagesWithCaller(): List<UnreadNoteWithCaller> {
        val unread = dao.unreadNotesOnce()
        val cache = mutableMapOf<String, CallSessionEntity?>()
        return unread.map { note ->
            val session = cache.getOrPut(note.sessionId) { dao.getSessionOnce(note.sessionId) }
            UnreadNoteWithCaller(note = note, session = session)
        }
    }

    suspend fun markMessagesRead(sessionId: String? = null): Int {
        return if (sessionId.isNullOrBlank()) {
            dao.markAllNotesRead()
        } else {
            dao.markSessionNotesRead(sessionId)
        }
    }

    suspend fun markSingleNoteRead(noteId: String): Int = dao.markNoteRead(noteId)

    companion object {
        @Volatile
        private var INSTANCE: CallMemoryRepository? = null

        fun getInstance(context: Context): CallMemoryRepository {
            return INSTANCE ?: synchronized(this) {
                val repo = CallMemoryRepository(TwoDatabase.getInstance(context).callMemoryDao())
                INSTANCE = repo
                repo
            }
        }

        fun sanitizeFtsQuery(raw: String): String {
            val tokens = raw.trim()
                .split(Regex("\\s+"))
                .map { it.replace(Regex("[^a-zA-Z0-9_+]"), "") }
                .filter { it.isNotBlank() }
            return tokens.joinToString(" ") { "$it*" }
        }

        fun parseSinceTimestamp(since: String?): Long? {
            if (since.isNullOrBlank()) return null
            val lower = since.trim().lowercase(Locale.US)
            val cal = Calendar.getInstance()
            return when {
                lower == "today" || lower == "aaj" -> {
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    cal.timeInMillis
                }
                lower == "yesterday" || lower == "kal" -> {
                    cal.add(Calendar.DAY_OF_YEAR, -1)
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    cal.timeInMillis
                }
                lower.contains("hour") || lower.contains("ghant") -> {
                    val hrs = Regex("(\\d+)").find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                    System.currentTimeMillis() - hrs * 3_600_000L
                }
                lower.contains("week") || lower.contains("haft") || lower == "7d" -> {
                    System.currentTimeMillis() - 7L * 86_400_000L
                }
                else -> {
                    runCatching {
                        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                        sdf.parse(lower)?.time
                    }.getOrNull() ?: since.toLongOrNull()
                }
            }
        }

        fun formatTime(epochMs: Long): String {
            return SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(epochMs))
        }
    }
}
