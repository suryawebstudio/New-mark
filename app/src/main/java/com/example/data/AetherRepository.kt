package com.example.data

import kotlinx.coroutines.flow.Flow

class AetherRepository(private val db: AetherDatabase) {
    val actionLogs: Flow<List<ActionLogEntity>> = db.actionLogDao().observeAll()
    val notes: Flow<List<NoteEntity>> = db.noteDao().observeAll()
    val reminders: Flow<List<ReminderEntity>> = db.reminderDao().observeAll()

    fun observeSessionMessages(sessionId: String): Flow<List<ChatMessageEntity>> =
        db.chatMessageDao().observeSession(sessionId)

    suspend fun addActionLog(
        sessionId: String,
        toolName: String,
        argumentsSummary: String,
        resultSummary: String,
        status: String
    ) {
        db.actionLogDao().insert(
            ActionLogEntity(
                sessionId = sessionId,
                toolName = toolName,
                argumentsSummary = argumentsSummary,
                resultSummary = resultSummary,
                status = status
            )
        )
    }

    suspend fun clearActionLogs() {
        db.actionLogDao().clearAll()
    }

    suspend fun addNote(title: String, content: String): Long =
        db.noteDao().insert(NoteEntity(title = title, content = content))

    suspend fun getRecentNotes(limit: Int = 20): List<NoteEntity> =
        db.noteDao().getRecent(limit)

    suspend fun deleteNote(id: Long) = db.noteDao().deleteById(id)

    suspend fun addReminder(title: String, scheduledLabel: String, scheduledAtMillis: Long?): Long =
        db.reminderDao().insert(
            ReminderEntity(
                title = title,
                scheduledLabel = scheduledLabel,
                scheduledAtMillis = scheduledAtMillis
            )
        )

    suspend fun getActiveReminders(limit: Int = 20): List<ReminderEntity> =
        db.reminderDao().getActive(limit)

    suspend fun setReminderDone(id: Long, isDone: Boolean) =
        db.reminderDao().setDone(id, isDone)

    suspend fun deleteReminder(id: Long) = db.reminderDao().deleteById(id)

    suspend fun addChatMessage(
        sessionId: String,
        role: String,
        text: String,
        toolBadge: String? = null
    ) {
        db.chatMessageDao().insert(
            ChatMessageEntity(
                sessionId = sessionId,
                role = role,
                text = text,
                toolBadge = toolBadge
            )
        )
    }

    suspend fun clearSessionMessages(sessionId: String) {
        db.chatMessageDao().clearSession(sessionId)
    }
}
