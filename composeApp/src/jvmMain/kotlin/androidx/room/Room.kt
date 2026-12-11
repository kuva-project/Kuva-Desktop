package androidx.room
@Target(AnnotationTarget.CLASS)
annotation class Entity(val tableName: String = "")
@Target(AnnotationTarget.PROPERTY)
annotation class PrimaryKey(val autoGenerate: Boolean = false)
@Target(AnnotationTarget.CLASS)
annotation class Dao
@Target(AnnotationTarget.CLASS)
annotation class Database(val entities: Array<kotlin.reflect.KClass<*>>, val version: Int, val exportSchema: Boolean = false)
@Target(AnnotationTarget.FUNCTION) annotation class Query(val value: String)
@Target(AnnotationTarget.FUNCTION) annotation class Insert(val onConflict: Int = 0)
@Target(AnnotationTarget.FUNCTION) annotation class Update
@Target(AnnotationTarget.FUNCTION) annotation class Delete
object OnConflictStrategy { const val REPLACE = 1; const val IGNORE = 2 }
object Room {
    fun databaseBuilder(ctx: android.content.Context, db: Class<*>, name: String): RoomBuilder = RoomBuilder(name)
    class RoomBuilder internal constructor(private val name: String) {
        fun addMigrations(vararg m: Any): RoomBuilder = this
        fun fallbackToDestructiveMigrationOnDowngrade(): RoomBuilder = this
        fun build(): KuvaSqlite = KuvaSqlite(name)
    }
}
class Migration(val from: Int, val to: Int) { open fun migrate(db: Any) {} }
