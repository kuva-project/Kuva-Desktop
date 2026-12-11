package androidx.room
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.sql.Connection
import java.sql.DriverManager
/**
 * Desktop KuvaDatabase backing store: plain SQLite (xerial jdbc) behind the
 * SAME DAO interfaces the Android app declares with Room annotations.
 * Queries execute verbatim — schema/SQL match the Android database.
 */
class KuvaSqlite internal constructor(name: String) {
    val conn: Connection = DriverManager.getConnection(
        "jdbc:sqlite:" + android.content.DesktopCtx.root.resolve(name).absolutePath)

    init {
        conn.createStatement().use { it.executeQuery("PRAGMA journal_mode=WAL").close() }
        conn.createStatement().use { it.executeQuery("PRAGMA busy_timeout=5000").close() }
        conn.autoCommit = true
    }

    fun <T> select(sql: String, vararg args: Any?, map: (java.sql.ResultSet) -> T): List<T> =
        mutableListOf<T>().also { out ->
            conn.prepareStatement(sql).use { ps ->
                args.forEachIndexed { i, a -> ps.setObject(i + 1, a) }
                ps.executeQuery().use { rs -> while (rs.next()) out.add(map(rs)) }
            }
        }

    fun exec(sql: String, vararg args: Any?): Int {
        // schema scripts carry MULTIPLE statements separated by ";" — xerial's
        // PreparedStatement executes only the first one, silently skipping the
        // rest (subscriptions/connection_history tables never got created).
        if (args.isEmpty() && sql.contains(';')) {
            var total = 0
            sql.split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { stmt ->
                conn.createStatement().use { st -> total += st.executeUpdate(stmt) }
            }
            return total
        }
        return conn.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, a -> ps.setObject(i + 1, a) }
            ps.executeUpdate()
        }
    }

    fun insertReturningId(sql: String, vararg args: Any?): Long =
        conn.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, a -> ps.setObject(i + 1, a) }
            ps.executeUpdate()
            ps.generatedKeys.use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }

    fun <T> observe(sql: String, vararg args: Any?, map: (java.sql.ResultSet) -> T): Flow<List<T>> =
        callbackFlow {
            // content-diff polling: a COUNT stamp misses in-place UPDATEs
            // (isSelected toggle, ping results, favorites) — compare ROWS
            // themselves so every edit reaches the UI within the poll tick.
            var last: List<T>? = null
            send(select(sql, *args, map = map))
            val job = launch(Dispatchers.IO) {
                while (isActive) {
                    delay(250)
                    val rows = try { select(sql, *args, map = map) } catch (_: Exception) { emptyList() }
                    if (rows != last) { last = rows; send(rows) }
                }
            }
            awaitClose { job.cancel() }
        }
}
