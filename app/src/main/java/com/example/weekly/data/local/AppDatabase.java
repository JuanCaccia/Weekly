package com.example.weekly.data.local;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.example.weekly.data.local.dao.SpleetHeaderDao;
import com.example.weekly.data.local.dao.SpleetTaskDao;
import com.example.weekly.data.local.dao.TaskDao;
import com.example.weekly.data.local.dao.TaskReminderDao;
import com.example.weekly.data.local.entities.SpleetHeaderEntity;
import com.example.weekly.data.local.entities.SpleetTaskEntity;
import com.example.weekly.data.local.entities.TaskEntity;
import com.example.weekly.data.local.entities.TaskReminderEntity;

@Database(
        entities = {
                TaskEntity.class,
                SpleetTaskEntity.class,
                SpleetHeaderEntity.class,
                TaskReminderEntity.class
        },
        version = 17,
        exportSchema = false
)
@TypeConverters({Converters.class})
public abstract class AppDatabase extends RoomDatabase {
    public abstract TaskDao taskDao();
    public abstract SpleetTaskDao spleetTaskDao();
    public abstract SpleetHeaderDao spleetHeaderDao();
    public abstract TaskReminderDao taskReminderDao();

    /**
     * Migración no destructiva v16 -> v17:
     * - Crea índices compuestos en `tasks` para consultas por rango de fechas y pendientes.
     * - Elimina la tabla huérfana `events` ya unificada dentro de `tasks`.
     */
    public static final Migration MIGRATION_16_17 = new Migration(16, 17) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_isTemplate_deadline` ON `tasks` (`isTemplate`, `deadline`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_isTemplate_isCompleted_isEvent` ON `tasks` (`isTemplate`, `isCompleted`, `isEvent`)");
            db.execSQL("DROP TABLE IF EXISTS `events`");
        }
    };
}
