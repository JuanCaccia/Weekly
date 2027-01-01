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
        version = 18,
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

    /**
     * Migración no destructiva v17 -> v18:
     * - Agrega columnas de sincronización en la nube (`syncId`, `updatedAt`, `deletedAt`, `dirty`)
     *   a `tasks`, `spleet_headers` y `spleet_tasks`.
     * - Las filas preexistentes quedan marcadas con `dirty = 1` para subirse en el primer sync.
     */
    public static final Migration MIGRATION_17_18 = new Migration(17, 18) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `tasks` ADD COLUMN `syncId` TEXT");
            db.execSQL("ALTER TABLE `tasks` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `tasks` ADD COLUMN `deletedAt` INTEGER");
            db.execSQL("ALTER TABLE `tasks` ADD COLUMN `dirty` INTEGER NOT NULL DEFAULT 1");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_syncId` ON `tasks` (`syncId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_dirty` ON `tasks` (`dirty`)");

            db.execSQL("ALTER TABLE `spleet_headers` ADD COLUMN `syncId` TEXT");
            db.execSQL("ALTER TABLE `spleet_headers` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `spleet_headers` ADD COLUMN `deletedAt` INTEGER");
            db.execSQL("ALTER TABLE `spleet_headers` ADD COLUMN `dirty` INTEGER NOT NULL DEFAULT 1");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_spleet_headers_syncId` ON `spleet_headers` (`syncId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_spleet_headers_dirty` ON `spleet_headers` (`dirty`)");

            db.execSQL("ALTER TABLE `spleet_tasks` ADD COLUMN `syncId` TEXT");
            db.execSQL("ALTER TABLE `spleet_tasks` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `spleet_tasks` ADD COLUMN `deletedAt` INTEGER");
            db.execSQL("ALTER TABLE `spleet_tasks` ADD COLUMN `dirty` INTEGER NOT NULL DEFAULT 1");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_spleet_tasks_syncId` ON `spleet_tasks` (`syncId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_spleet_tasks_dirty` ON `spleet_tasks` (`dirty`)");
        }
    };
}
