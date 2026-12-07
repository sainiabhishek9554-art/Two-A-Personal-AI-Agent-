package com.Two.assistant.call

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface CallMemoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: CallSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTurns(turns: List<CallTurnEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotes(notes: List<CallNoteEntity>)

    @Transaction
    suspend fun upsertCompleteSession(
        session: CallSessionEntity,
        turns: List<CallTurnEntity>,
        notes: List<CallNoteEntity>
    ) {
        insertSession(session)
        if (turns.isNotEmpty()) insertTurns(turns)
        if (notes.isNotEmpty()) insertNotes(notes)
    }

    @Query("SELECT * FROM call_sessions ORDER BY startedAt DESC LIMIT :limit")
    fun lastCalls(limit: Int): Flow<List<CallSessionEntity>>

    @Query("SELECT * FROM call_sessions ORDER BY startedAt DESC LIMIT :limit")
    suspend fun lastCallsOnce(limit: Int): List<CallSessionEntity>

    @Query(
        """
        SELECT * FROM call_sessions
        WHERE LOWER(COALESCE(contactName, '')) LIKE '%' || LOWER(:nameOrNumber) || '%'
           OR number LIKE '%' || :nameOrNumber || '%'
        ORDER BY startedAt DESC
        """
    )
    fun byContact(nameOrNumber: String): Flow<List<CallSessionEntity>>

    @Query(
        """
        SELECT * FROM call_sessions
        WHERE LOWER(COALESCE(contactName, '')) LIKE '%' || LOWER(:nameOrNumber) || '%'
           OR number LIKE '%' || :nameOrNumber || '%'
        ORDER BY startedAt DESC
        """
    )
    suspend fun byContactOnce(nameOrNumber: String): List<CallSessionEntity>

    @Query("SELECT * FROM call_sessions WHERE startedAt >= :sinceEpochMs ORDER BY startedAt DESC")
    fun since(sinceEpochMs: Long): Flow<List<CallSessionEntity>>

    @Query("SELECT * FROM call_sessions WHERE startedAt >= :sinceEpochMs ORDER BY startedAt DESC")
    suspend fun sinceOnce(sinceEpochMs: Long): List<CallSessionEntity>

    @Query("SELECT * FROM call_notes WHERE isRead = 0 ORDER BY rowid DESC")
    fun unreadNotes(): Flow<List<CallNoteEntity>>

    @Query("SELECT * FROM call_notes WHERE isRead = 0 ORDER BY rowid DESC")
    suspend fun unreadNotesOnce(): List<CallNoteEntity>

    @Query("SELECT * FROM call_sessions WHERE id = :sessionId LIMIT 1")
    fun getSessionFlow(sessionId: String): Flow<CallSessionEntity?>

    @Query("SELECT * FROM call_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionOnce(sessionId: String): CallSessionEntity?

    @Query("SELECT * FROM call_turns WHERE sessionId = :sessionId ORDER BY ts ASC")
    fun turnsForSessionFlow(sessionId: String): Flow<List<CallTurnEntity>>

    @Query("SELECT * FROM call_turns WHERE sessionId = :sessionId ORDER BY ts ASC")
    suspend fun turnsForSessionOnce(sessionId: String): List<CallTurnEntity>

    @Query("SELECT * FROM call_notes WHERE sessionId = :sessionId ORDER BY rowid ASC")
    fun notesForSessionFlow(sessionId: String): Flow<List<CallNoteEntity>>

    @Query("SELECT * FROM call_notes WHERE sessionId = :sessionId ORDER BY rowid ASC")
    suspend fun notesForSessionOnce(sessionId: String): List<CallNoteEntity>

    @Query(
        """
        SELECT call_sessions.* FROM call_sessions
        JOIN call_sessions_fts ON call_sessions.rowid = call_sessions_fts.rowid
        WHERE call_sessions_fts MATCH :ftsQuery
        ORDER BY call_sessions.startedAt DESC
        LIMIT :limit
        """
    )
    suspend fun searchSessionsFts(ftsQuery: String, limit: Int = 30): List<CallSessionEntity>

    @Query(
        """
        SELECT DISTINCT s.* FROM call_sessions s
        LEFT JOIN call_turns t ON t.sessionId = s.id
        LEFT JOIN call_notes n ON n.sessionId = s.id
        WHERE LOWER(s.summary) LIKE '%' || LOWER(:query) || '%'
           OR LOWER(COALESCE(s.contactName, '')) LIKE '%' || LOWER(:query) || '%'
           OR s.number LIKE '%' || :query || '%'
           OR LOWER(COALESCE(t.text, '')) LIKE '%' || LOWER(:query) || '%'
           OR LOWER(COALESCE(n.text, '')) LIKE '%' || LOWER(:query) || '%'
        ORDER BY s.startedAt DESC
        LIMIT :limit
        """
    )
    suspend fun searchCallsDeep(query: String, limit: Int = 30): List<CallSessionEntity>

    @Query("UPDATE call_notes SET isRead = 1 WHERE isRead = 0")
    suspend fun markAllNotesRead(): Int

    @Query("UPDATE call_notes SET isRead = 1 WHERE sessionId = :sessionId AND isRead = 0")
    suspend fun markSessionNotesRead(sessionId: String): Int

    @Query("UPDATE call_notes SET isRead = 1 WHERE id = :noteId")
    suspend fun markNoteRead(noteId: String): Int

    @Query("SELECT COUNT(*) FROM call_sessions WHERE number = :number AND startedAt >= :sinceEpochMs")
    suspend fun countCallsFromNumberSince(number: String, sinceEpochMs: Long): Int

    @Query("DELETE FROM call_sessions")
    suspend fun clearAllCallMemory()
}
