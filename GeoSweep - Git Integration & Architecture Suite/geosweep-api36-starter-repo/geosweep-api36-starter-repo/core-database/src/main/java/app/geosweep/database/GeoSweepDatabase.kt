package app.geosweep.database

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/**
 * ADR-006 (S-27): Every catalog/preset layer requires an attribution string for on-map ODbL/NOAA display.
 */
@Entity(tableName = "ogc_layers")
data class OgcLayerEntity(
    @PrimaryKey val id: String,
    val title: String,
    val collectionUrl: String,
    val attribution: String,
    val offlineCacheable: Boolean,
    val enabled: Boolean,
    val opacity: Float,
)

@Entity(tableName = "offline_regions")
data class OfflineRegionEntity(
    @PrimaryKey val regionId: String,
    val name: String,
    val styleJsonPath: String,
    val sizeBytes: Long,
    val downloadedAtEpochMs: Long,
)

@Dao
interface GeoSweepDao {
    @Query("SELECT * FROM ogc_layers")
    fun observeLayers(): Flow<List<OgcLayerEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLayers(layers: List<OgcLayerEntity>)

    @Query("SELECT * FROM offline_regions ORDER BY downloadedAtEpochMs DESC")
    fun observeOfflineRegions(): Flow<List<OfflineRegionEntity>>
}

/**
 * ADR-003 (S-18): Standard Room without SQLCipher.
 */
@Database(
    entities = [OgcLayerEntity::class, OfflineRegionEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class GeoSweepDatabase : RoomDatabase() {
    abstract fun dao(): GeoSweepDao
}
