package com.forgelab.ai.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.forgelab.ai.core.RiskLevel
import com.forgelab.ai.core.Role

class Converters {
    @TypeConverter fun roleToString(role: Role): String = role.name
    @TypeConverter fun stringToRole(value: String): Role = Role.valueOf(value)
    @TypeConverter fun riskToString(risk: RiskLevel): String = risk.name
    @TypeConverter fun stringToRisk(value: String): RiskLevel = runCatching { RiskLevel.valueOf(value) }.getOrDefault(RiskLevel.SAFE)
}

@Database(
    entities = [
        UserEntity::class, SessionEntity::class, LoginEventEntity::class, ServerEntity::class,
        ConversationEntity::class, MessageEntity::class, PromptEntity::class, CommandEntity::class,
        AuditEntity::class, SecretEventEntity::class, BackupEntity::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun sessionDao(): SessionDao
    abstract fun loginEventDao(): LoginEventDao
    abstract fun serverDao(): ServerDao
    abstract fun chatDao(): ChatDao
    abstract fun promptDao(): PromptDao
    abstract fun commandDao(): CommandDao
    abstract fun auditDao(): AuditDao
    abstract fun secretEventDao(): SecretEventDao
    abstract fun backupDao(): BackupDao

    companion object {
        fun build(context: Context): AppDatabase = Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "forgelab.db"
        )
            .fallbackToDestructiveMigration()
            .build()
    }
}
