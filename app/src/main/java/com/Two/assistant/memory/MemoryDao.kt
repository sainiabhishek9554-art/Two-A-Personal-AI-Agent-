package com.Two.assistant.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MemoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(msg: MessageEntity)

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getMessagesForSession(sessionId: String): List<MessageEntity>

    @Query("SELECT * FROM messages ORDER BY timestamp DESC LIMIT 50")
    fun getRecentMessagesFlow(): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFact(fact: FactEntity)

    @Query("SELECT * FROM facts WHERE supersededBy IS NULL ORDER BY isPinned DESC, importance DESC")
    fun getAllActiveFactsFlow(): Flow<List<FactEntity>>

    @Query("SELECT * FROM facts WHERE supersededBy IS NULL ORDER BY isPinned DESC, importance DESC")
    suspend fun getAllActiveFacts(): List<FactEntity>

    @Query("SELECT * FROM facts WHERE text LIKE '%' || :query || '%' AND supersededBy IS NULL")
    suspend fun searchFacts(query: String): List<FactEntity>

    @Query("DELETE FROM facts WHERE id = :factId")
    suspend fun deleteFact(factId: String)

    @Query("DELETE FROM facts")
    suspend fun wipeAllFacts()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPerson(person: PersonEntity)

    @Query("SELECT * FROM people")
    fun getAllPeopleFlow(): Flow<List<PersonEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlias(alias: AliasEntity)

    @Query("SELECT * FROM aliases")
    fun getAllAliasesFlow(): Flow<List<AliasEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTaskHistory(task: TaskHistoryEntity)

    @Query("SELECT * FROM task_history ORDER BY timestamp DESC LIMIT 20")
    fun getRecentTasksFlow(): Flow<List<TaskHistoryEntity>>

    @Query("DELETE FROM messages")
    suspend fun wipeAllMessages()
}
