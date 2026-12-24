package com.example.data.local.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

@Database(
    entities = [
        AuthorizedFolderEntity::class,
        IndexedFileEntity::class,
        DocumentIntelligenceEntity::class,
        PendingOperationEntity::class,
        WorkflowEntity::class,
        WorkflowRunEntity::class,
        ActivityLogEntity::class,
        MemoryNoteEntity::class,
        CommandMessageEntity::class,
        JarvisMemoryEntity::class,
        SkillEntity::class,
        SkillVersionEntity::class,
        SkillProposalEntity::class,
        SelfReportEntity::class,
        TerminalLogEntity::class,
        ReminderEntity::class,
        SearchHistoryEntity::class,
        SearchCacheEntity::class,
        TodoItemEntity::class,
        ExpenseEntity::class,
        HabitEntity::class,
        ClipboardItemEntity::class,
        ThoughtLogEntity::class,
        StandingGoalEntity::class,
        AutomationLogEntity::class,
        AppPolicyEntity::class,
        AutomationRecipeEntity::class,
    ],
    version = 6,
    exportSchema = false,
)
abstract class GhostDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao
    abstract fun fileDao(): FileDao
    abstract fun documentDao(): DocumentDao
    abstract fun operationDao(): OperationDao
    abstract fun workflowDao(): WorkflowDao
    abstract fun activityLogDao(): ActivityLogDao
    abstract fun memoryNoteDao(): MemoryNoteDao
    abstract fun commandMessageDao(): CommandMessageDao
    abstract fun jarvisMemoryDao(): JarvisMemoryDao
    abstract fun skillDao(): SkillDao
    abstract fun selfReportDao(): SelfReportDao
    abstract fun terminalLogDao(): TerminalLogDao
    abstract fun reminderDao(): ReminderDao
    abstract fun searchDao(): SearchDao
    abstract fun skillsPackDao(): SkillsPackDao
    abstract fun thoughtLogDao(): ThoughtLogDao
    abstract fun standingGoalDao(): StandingGoalDao
    abstract fun automationDao(): AutomationDao

    suspend fun exportBackupJson(): String {
        val root = JSONObject()
        root.put("schema", "ghostworker_backup_v1")
        root.put("exportedAt", System.currentTimeMillis())

        val notesArr = JSONArray()
        memoryNoteDao().getAll().forEach { n ->
            notesArr.put(
                JSONObject()
                    .put("title", n.title)
                    .put("content", n.content)
                    .put("tagsCsv", n.tagsCsv)
                    .put("sourceUri", n.sourceUri ?: JSONObject.NULL)
                    .put("createdAt", n.createdAt)
            )
        }
        root.put("notes", notesArr)

        val wfArr = JSONArray()
        workflowDao().getAll().forEach { wf ->
            wfArr.put(
                JSONObject()
                    .put("name", wf.name)
                    .put("description", wf.description)
                    .put("triggerType", wf.triggerType)
                    .put("filterExtension", wf.filterExtension)
                    .put("actionsPipe", wf.actionsPipe)
                    .put("enabled", wf.enabled)
                    .put("maxRetries", wf.maxRetries)
                    .put("scheduleMinutes", wf.scheduleMinutes)
            )
        }
        root.put("workflows", wfArr)

        val docsArr = JSONArray()
        documentDao().getAll().forEach { d ->
            docsArr.put(
                JSONObject()
                    .put("fileName", d.fileName)
                    .put("summary", d.summary)
                    .put("keywordsCsv", d.keywordsCsv)
                    .put("datesCsv", d.datesCsv)
                    .put("entitiesCsv", d.entitiesCsv)
                    .put("extractionStatus", d.extractionStatus)
                    .put("extractedAt", d.extractedAt)
            )
        }
        root.put("documentSummaries", docsArr)

        val memArr = JSONArray()
        jarvisMemoryDao().getAll().forEach { m ->
            memArr.put(
                JSONObject()
                    .put("category", m.category)
                    .put("memoryKey", m.memoryKey)
                    .put("value", m.value)
                    .put("source", m.source)
                    .put("truthLabel", m.truthLabel)
                    .put("createdAt", m.createdAt)
                    .put("updatedAt", m.updatedAt)
            )
        }
        root.put("jarvisMemories", memArr)

        val remArr = JSONArray()
        reminderDao().getAll().forEach { r ->
            remArr.put(
                JSONObject()
                    .put("title", r.title)
                    .put("dueAt", r.dueAt ?: JSONObject.NULL)
                    .put("done", r.done)
                    .put("createdAt", r.createdAt)
            )
        }
        root.put("reminders", remArr)

        val skillArr = JSONArray()
        skillDao().getAll().forEach { s ->
            skillArr.put(
                JSONObject()
                    .put("slug", s.slug)
                    .put("name", s.name)
                    .put("description", s.description)
                    .put("permissionLevel", s.permissionLevel)
                    .put("toolsCsv", s.toolsCsv)
                    .put("scriptContent", s.scriptContent)
                    .put("testSpecJson", s.testSpecJson)
                    .put("version", s.version)
                    .put("enabled", s.enabled)
            )
        }
        root.put("jarvisSkills", skillArr)
        return root.toString(2)
    }

    suspend fun importBackupJson(rawJson: String): Int {
        val root = JSONObject(rawJson)
        require(root.optString("schema") == "ghostworker_backup_v1") {
            "Unrecognized backup schema."
        }
        var restored = 0
        val notesArr = root.optJSONArray("notes") ?: JSONArray()
        for (i in 0 until notesArr.length()) {
            val obj = notesArr.getJSONObject(i)
            memoryNoteDao().insert(
                MemoryNoteEntity(
                    title = obj.getString("title"),
                    content = obj.getString("content"),
                    tagsCsv = obj.optString("tagsCsv", ""),
                    sourceUri = obj.optString("sourceUri").takeIf { it.isNotBlank() && it != "null" },
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                )
            )
            restored++
        }
        val wfArr = root.optJSONArray("workflows") ?: JSONArray()
        for (i in 0 until wfArr.length()) {
            val obj = wfArr.getJSONObject(i)
            workflowDao().insert(
                WorkflowEntity(
                    name = obj.getString("name"),
                    description = obj.optString("description", ""),
                    triggerType = obj.optString("triggerType", "MANUAL"),
                    filterExtension = obj.optString("filterExtension", "*"),
                    actionsPipe = obj.optString("actionsPipe", "VALIDATE_FILE"),
                    enabled = obj.optBoolean("enabled", true),
                    maxRetries = obj.optInt("maxRetries", 2),
                    scheduleMinutes = obj.optInt("scheduleMinutes", 60),
                )
            )
            restored++
        }
        val memArr = root.optJSONArray("jarvisMemories") ?: JSONArray()
        for (i in 0 until memArr.length()) {
            val obj = memArr.getJSONObject(i)
            jarvisMemoryDao().upsert(
                JarvisMemoryEntity(
                    category = obj.optString("category", "FACT"),
                    memoryKey = obj.getString("memoryKey"),
                    value = obj.getString("value"),
                    source = obj.optString("source", "backup restore"),
                    truthLabel = obj.optString("truthLabel", "MEMORY"),
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                )
            )
            restored++
        }
        val remArr = root.optJSONArray("reminders") ?: JSONArray()
        for (i in 0 until remArr.length()) {
            val obj = remArr.getJSONObject(i)
            reminderDao().insert(
                ReminderEntity(
                    title = obj.getString("title"),
                    dueAt = if (obj.isNull("dueAt")) null else obj.optLong("dueAt"),
                    done = obj.optBoolean("done", false),
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                )
            )
            restored++
        }
        val skillArr = root.optJSONArray("jarvisSkills") ?: JSONArray()
        for (i in 0 until skillArr.length()) {
            val obj = skillArr.getJSONObject(i)
            skillDao().upsert(
                SkillEntity(
                    slug = obj.getString("slug"),
                    name = obj.optString("name", obj.getString("slug")),
                    description = obj.optString("description", ""),
                    permissionLevel = obj.optString("permissionLevel", "L1"),
                    toolsCsv = obj.optString("toolsCsv", ""),
                    scriptContent = obj.optString("scriptContent", ""),
                    testSpecJson = obj.optString("testSpecJson", "[]"),
                    version = obj.optInt("version", 1),
                    enabled = obj.optBoolean("enabled", true),
                )
            )
            restored++
        }
        return restored
    }

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE command_messages ADD COLUMN truthLabel TEXT")
                db.execSQL("ALTER TABLE command_messages ADD COLUMN engineLabel TEXT")
                db.execSQL("ALTER TABLE command_messages ADD COLUMN sourceCitation TEXT")
                db.execSQL("ALTER TABLE command_messages ADD COLUMN tokenCount INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS jarvis_memories (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        category TEXT NOT NULL,
                        memoryKey TEXT NOT NULL,
                        value TEXT NOT NULL,
                        source TEXT NOT NULL,
                        truthLabel TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_jarvis_memories_category ON jarvis_memories(category)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_jarvis_memories_memoryKey ON jarvis_memories(memoryKey)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS jarvis_skills (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        slug TEXT NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL,
                        permissionLevel TEXT NOT NULL,
                        toolsCsv TEXT NOT NULL,
                        scriptContent TEXT NOT NULL,
                        testSpecJson TEXT NOT NULL,
                        version INTEGER NOT NULL,
                        enabled INTEGER NOT NULL,
                        lastTestPassed INTEGER,
                        lastTestSummary TEXT,
                        updatedAt INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_jarvis_skills_slug ON jarvis_skills(slug)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS jarvis_skill_versions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        skillId INTEGER NOT NULL,
                        version INTEGER NOT NULL,
                        scriptContent TEXT NOT NULL,
                        testSpecJson TEXT NOT NULL,
                        diffText TEXT NOT NULL,
                        testSummary TEXT NOT NULL,
                        appliedAt INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_jarvis_skill_versions_skillId ON jarvis_skill_versions(skillId)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS jarvis_skill_proposals (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        lane TEXT NOT NULL,
                        targetSlug TEXT NOT NULL,
                        title TEXT NOT NULL,
                        reason TEXT NOT NULL,
                        diffText TEXT NOT NULL,
                        proposedScript TEXT NOT NULL,
                        proposedTestJson TEXT NOT NULL,
                        expectedBenefit TEXT NOT NULL,
                        testPassed INTEGER NOT NULL,
                        testOutput TEXT NOT NULL,
                        status TEXT NOT NULL,
                        signatureHash TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        resolvedAt INTEGER
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_jarvis_skill_proposals_status ON jarvis_skill_proposals(status)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_jarvis_skill_proposals_signatureHash ON jarvis_skill_proposals(signatureHash)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS jarvis_self_reports (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        triggerSource TEXT NOT NULL,
                        observedSummary TEXT NOT NULL,
                        reflectionsText TEXT NOT NULL,
                        proposalsCreated INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )"""
                )

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS jarvis_terminal_logs (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        command TEXT NOT NULL,
                        cwd TEXT NOT NULL,
                        exitCode INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        output TEXT NOT NULL,
                        permissionLevel TEXT NOT NULL,
                        timestamp INTEGER NOT NULL
                    )"""
                )

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS jarvis_reminders (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        dueAt INTEGER,
                        sourceCommand TEXT,
                        done INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )"""
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS search_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        querySent TEXT NOT NULL,
                        provider TEXT NOT NULL,
                        resultCount INTEGER NOT NULL,
                        dataUsageBytes INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS search_cache (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        normalizedQuery TEXT NOT NULL,
                        querySent TEXT NOT NULL,
                        provider TEXT NOT NULL,
                        resultsJson TEXT NOT NULL,
                        groundedSummary TEXT NOT NULL,
                        dataUsageBytes INTEGER NOT NULL,
                        fetchedAt INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_search_cache_normalizedQuery ON search_cache(normalizedQuery)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS todo_items (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        done INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS expense_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        amountTaka REAL NOT NULL,
                        category TEXT NOT NULL,
                        note TEXT NOT NULL,
                        monthKey TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS habit_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        streak INTEGER NOT NULL,
                        lastDoneDate TEXT,
                        createdAt INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_habit_entries_name ON habit_entries(name)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS clipboard_items (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        content TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )"""
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE jarvis_skills ADD COLUMN lastUsedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE jarvis_skills ADD COLUMN successCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE jarvis_skills ADD COLUMN failureCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS thought_logs (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        goal TEXT NOT NULL,
                        mode TEXT NOT NULL,
                        stepsText TEXT NOT NULL,
                        toolChosen TEXT NOT NULL,
                        risk TEXT NOT NULL,
                        confidence TEXT NOT NULL,
                        result TEXT NOT NULL,
                        lesson TEXT NOT NULL,
                        timestamp INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS standing_goals (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        progressNote TEXT NOT NULL,
                        receiptCount INTEGER NOT NULL,
                        active INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )"""
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS automation_logs (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        taskTitle TEXT NOT NULL,
                        targetPackage TEXT NOT NULL,
                        draftText TEXT NOT NULL,
                        status TEXT NOT NULL,
                        receiptSummary TEXT NOT NULL,
                        timestamp INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS app_automation_policies (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        packageName TEXT NOT NULL,
                        displayName TEXT NOT NULL,
                        allowed INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_app_automation_policies_packageName ON app_automation_policies(packageName)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS automation_recipes (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        targetPackage TEXT NOT NULL,
                        stepsPipe TEXT NOT NULL,
                        variablesCsv TEXT NOT NULL,
                        usageCount INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_automation_recipes_name ON automation_recipes(name)")
            }
        }

        @Volatile
        private var INSTANCE: GhostDatabase? = null

        fun getInstance(context: Context): GhostDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    GhostDatabase::class.java,
                    "ghost_worker_memory.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
