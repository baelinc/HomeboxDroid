package app.homeboxdroid.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.homeboxdroid.data.NamedCount
import kotlinx.coroutines.flow.Flow

/** Cached item. labelIds is stored as "|id1||id2|" so a LIKE '%|id|%' filter works. */
@Entity(tableName = "items")
data class ItemEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val quantity: Int,
    val locationId: String?,
    val locationName: String,
    val labelIds: String,
    val labelsJson: String,
    val assetId: String,
    val imageId: String?,
    val serialNumber: String,
    val manufacturer: String,
    val modelNumber: String,
    val notes: String,
    val giftFor: String,
    val purchasePrice: String,
    val purchaseFrom: String,
    val purchaseDate: String,
    val attachmentsJson: String,
    val hasDetail: Boolean,
)

@Entity(tableName = "locations")
data class LocationEntity(@PrimaryKey val id: String, val name: String)

@Entity(tableName = "labels")
data class LabelEntity(@PrimaryKey val id: String, val name: String)

/** A create/edit that has not reached the server yet. */
@Entity(tableName = "pending")
data class PendingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String?,
    val draftJson: String,
    val photoPaths: String,
    val receiptPaths: String = "[]",
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface ItemDao {
    @Query(
        """
        SELECT * FROM items
        WHERE (:q = '' OR name LIKE '%' || :q || '%' OR description LIKE '%' || :q || '%'
               OR serialNumber LIKE '%' || :q || '%' OR modelNumber LIKE '%' || :q || '%'
               OR assetId LIKE '%' || :q || '%')
          AND (:loc IS NULL OR locationId = :loc)
          AND (:label IS NULL OR labelIds LIKE '%|' || :label || '|%')
        ORDER BY name COLLATE NOCASE
        """
    )
    fun observe(q: String, loc: String?, label: String?): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun get(id: String): ItemEntity?

    @Query("SELECT * FROM items WHERE id = :id")
    fun observeOne(id: String): Flow<ItemEntity?>

    @Query("SELECT * FROM items WHERE hasDetail = 1")
    suspend fun allDetailed(): List<ItemEntity>

    @Query("SELECT * FROM items WHERE REPLACE(assetId, '-', '') = :digits LIMIT 1")
    suspend fun byAsset(digits: String): ItemEntity?

    @Query("SELECT * FROM items WHERE serialNumber = :code COLLATE NOCASE OR modelNumber = :code COLLATE NOCASE LIMIT 20")
    suspend fun byCode(code: String): List<ItemEntity>

    @Upsert
    suspend fun upsert(e: ItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(list: List<ItemEntity>)

    @Query("DELETE FROM items")
    suspend fun clear()

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface RefDao {
    @Query(
        """
        SELECT l.id AS id, l.name AS name,
               (SELECT COUNT(*) FROM items i WHERE i.locationId = l.id) AS itemCount
        FROM locations l ORDER BY l.name COLLATE NOCASE
        """
    )
    fun observeLocations(): Flow<List<NamedCount>>

    @Query(
        """
        SELECT l.id AS id, l.name AS name,
               (SELECT COUNT(*) FROM items i WHERE i.labelIds LIKE '%|' || l.id || '|%') AS itemCount
        FROM labels l ORDER BY l.name COLLATE NOCASE
        """
    )
    fun observeLabels(): Flow<List<NamedCount>>

    @Query("SELECT * FROM locations ORDER BY name COLLATE NOCASE")
    suspend fun locationsOnce(): List<LocationEntity>

    @Query("DELETE FROM locations")
    suspend fun clearLocations()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLocations(list: List<LocationEntity>)

    @Query("DELETE FROM labels")
    suspend fun clearLabels()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLabels(list: List<LabelEntity>)
}

@Dao
interface PendingDao {
    @Query("SELECT * FROM pending ORDER BY id")
    fun observeAll(): Flow<List<PendingEntity>>

    @Query("SELECT * FROM pending ORDER BY id")
    suspend fun getAll(): List<PendingEntity>

    @Insert
    suspend fun insert(p: PendingEntity): Long

    @Upsert
    suspend fun update(p: PendingEntity)

    @Query("DELETE FROM pending WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE pending SET error = NULL WHERE error IS NOT NULL")
    suspend fun clearErrors()
}

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE items ADD COLUMN giftFor TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE pending ADD COLUMN receiptPaths TEXT NOT NULL DEFAULT '[]'")
    }
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE items ADD COLUMN purchasePrice TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE items ADD COLUMN purchaseFrom TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE items ADD COLUMN purchaseDate TEXT NOT NULL DEFAULT ''")
    }
}

@Database(
    entities = [ItemEntity::class, LocationEntity::class, LabelEntity::class, PendingEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun items(): ItemDao
    abstract fun refs(): RefDao
    abstract fun pending(): PendingDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "homebox.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .fallbackToDestructiveMigration()
                .build()
                .also { instance = it }
        }
    }
}
