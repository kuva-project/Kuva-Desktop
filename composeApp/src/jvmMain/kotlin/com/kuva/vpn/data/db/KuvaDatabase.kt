package com.kuva.vpn.data.db

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import androidx.room.KuvaSqlite

// COPIED FROM kuva repo v1.4.0 - DAO interfaces kept VERBATIM (same SQL).
// The desktop implementation below executes the exact same statements on
// xerial SQLite; Flow queries poll (250ms) like Room's invalidation tracker.
@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles WHERE scope = :scope ORDER BY isFavorite DESC, CASE WHEN pingMs IS NULL THEN 1 ELSE 0 END, CASE WHEN pingMs < 0 THEN 1 ELSE 0 END, pingMs")
    fun observeByScope(scope: String): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles WHERE scope = :scope ORDER BY isFavorite DESC, pingMs IS NULL, pingMs < 0, pingMs")
    suspend fun getByScope(scope: String): List<ProfileEntity>

    @Query("SELECT * FROM profiles WHERE scope = :scope AND inVault = 0 ORDER BY id")
    fun observeSearch(scope: String): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles WHERE scope = :scope AND inVault = 1 ORDER BY isFavorite DESC, pingMs IS NULL, pingMs < 0, pingMs")
    fun observeVault(scope: String): Flow<List<ProfileEntity>>

    @Query("UPDATE profiles SET inVault = 1 WHERE id IN (:ids)")
    suspend fun moveToVault(ids: List<Long>)

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun getById(id: Long): ProfileEntity?

    @Query("SELECT * FROM profiles WHERE id = :id")
    fun observeById(id: Long): Flow<ProfileEntity?>

    @Query("SELECT * FROM profiles WHERE isSelected LIMIT 1")
    suspend fun getSelected(): ProfileEntity?

    @Query("SELECT * FROM profiles WHERE isSelected LIMIT 1")
    fun observeSelected(): Flow<ProfileEntity?>

    @Query("SELECT COUNT(*) FROM profiles WHERE scope = :scope")
    suspend fun count(scope: String): Int

    @Query("SELECT * FROM profiles WHERE scope = :scope AND fingerprintHash = :hash LIMIT 1")
    suspend fun findByFingerprint(scope: String, hash: String): ProfileEntity?

    @Query("INSERT OR REPLACE INTO profiles(scope,name,protocol,address,port,uuidEnc,method,alterId,`flow`,encryption,network,security,sni,host,path,serviceName,alpn,fingerprint,publicKeyEnc,shortId,spiderX,allowInsecure,source,discoveredAt,fingerprintHash,pingMs,speedDownKbps,speedUpKbps,lastTestedAt,country,isFavorite,isSelected,isFromSearch,inVault,subscriptionId,rawJsonEnc) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
    suspend fun insert(profile: ProfileEntity): Long

    @Query("INSERT OR REPLACE INTO profiles(id,scope,name,protocol,address,port,uuidEnc,method,alterId,`flow`,encryption,network,security,sni,host,path,serviceName,alpn,fingerprint,publicKeyEnc,shortId,spiderX,allowInsecure,source,discoveredAt,fingerprintHash,pingMs,speedDownKbps,speedUpKbps,lastTestedAt,country,isFavorite,isSelected,isFromSearch,inVault,subscriptionId,rawJsonEnc) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
    suspend fun insertAll(profiles: List<ProfileEntity>): List<Long>

    @Query("UPDATE profiles SET scope=?,name=?,protocol=?,address=?,port=?,uuidEnc=?,method=?,alterId=?,`flow`=?,encryption=?,network=?,security=?,sni=?,host=?,path=?,serviceName=?,alpn=?,fingerprint=?,publicKeyEnc=?,shortId=?,spiderX=?,allowInsecure=?,source=?,discoveredAt=?,fingerprintHash=?,pingMs=?,speedDownKbps=?,speedUpKbps=?,lastTestedAt=?,country=?,isFavorite=?,isSelected=?,isFromSearch=?,inVault=?,subscriptionId=?,rawJsonEnc=? WHERE id=?")
    suspend fun update(profile: ProfileEntity)

    @Query("UPDATE profiles SET isSelected = CASE WHEN ? IS NULL THEN 0 ELSE (id = ?) END")
    suspend fun selectById(id: Long?)

    @Query("DELETE FROM profiles WHERE id = ? AND scope = ?")
    suspend fun deleteScoped(id: Long, scope: String): Int

    @Query("DELETE FROM profiles WHERE scope = ? AND isFavorite = 0 AND (pingMs IS NULL OR pingMs < 0)")
    suspend fun deleteDeadScoped(scope: String): Int

    @Query("DELETE FROM profiles WHERE scope = ? AND isFromSearch = 1 AND inVault = 0")
    suspend fun deleteSearchResults(scope: String): Int

    @Query("UPDATE profiles SET isFromSearch = 0 WHERE id IN (?) AND scope = ?")
    suspend fun markFromSearchCleared(ids: List<Long>, scope: String)

    @Query("DELETE FROM profiles WHERE id IN (?) AND scope = ?")
    suspend fun deleteByIds(ids: List<Long>, scope: String): Int

    @Query("UPDATE profiles SET pingMs = NULL, lastTestedAt = NULL WHERE id IN (?)")
    suspend fun clearPingByIds(ids: List<Long>)

    @Query("DELETE FROM profiles WHERE scope = ? AND subscriptionId = ?")
    suspend fun deleteBySubscription(scope: String, subId: Long): Int

    @Query("UPDATE profiles SET pingMs = NULL, speedDownKbps = NULL, speedUpKbps = NULL, lastTestedAt = NULL")
    suspend fun resetAllTestResults()

    @Query("UPDATE profiles SET pingMs = ?, lastTestedAt = ? WHERE id = ?")
    suspend fun markTested(id: Long, pingMs: Int, testedAt: Long)

    @Query("UPDATE profiles SET speedDownKbps = ?, speedUpKbps = ?, lastTestedAt = ? WHERE id = ?")
    suspend fun markSpeed(id: Long, down: Double, up: Double, testedAt: Long)

    @Query("UPDATE profiles SET isFavorite = ? WHERE id = ? AND scope = ?")
    suspend fun setFavorite(id: Long, fav: Boolean, scope: String)

    @Query("UPDATE profiles SET isFromSearch = 1 WHERE id IN (?)")
    suspend fun markFromSearch(ids: List<Long>)

    @Query("UPDATE profiles SET isFromSearch = 0 WHERE scope = ?")
    suspend fun clearFromSearch(scope: String)
}

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions ORDER BY pinned DESC, id ASC")
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions ORDER BY pinned DESC, id ASC")
    suspend fun getAll(): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions WHERE id = ?")
    suspend fun getById(id: Long): SubscriptionEntity?

    @Query("INSERT OR REPLACE INTO subscriptions(name,urlEnc,lastUpdated,configCount,lastError,uploadBytes,downloadBytes,totalBytes,expireEpochSec,autoUpdate,pinned) VALUES(?,?,?,?,?,?,?,?,?,?,?)")
    suspend fun insert(sub: SubscriptionEntity): Long

    @Query("UPDATE subscriptions SET name=?,urlEnc=?,lastUpdated=?,configCount=?,lastError=?,uploadBytes=?,downloadBytes=?,totalBytes=?,expireEpochSec=?,autoUpdate=?,pinned=? WHERE id=?")
    suspend fun update(sub: SubscriptionEntity)

    @Query("DELETE FROM subscriptions WHERE id = ?")
    suspend fun delete(id: Long)

    @Query("UPDATE subscriptions SET lastUpdated = ?, configCount = ?, lastError = NULL, uploadBytes = ?, downloadBytes = ?, totalBytes = ?, expireEpochSec = ? WHERE id = ?")
    suspend fun markUpdated(id: Long, ts: Long, count: Int, up: Long?, down: Long?, total: Long?, expire: Long?)

    @Query("UPDATE subscriptions SET lastError = ? WHERE id = ?")
    suspend fun markError(id: Long, err: String)
}

@Dao
interface ConnectionHistoryDao {
    @Query("SELECT * FROM connection_history ORDER BY startedAt DESC LIMIT ?")
    fun observeRecent(limit: Int = 50): Flow<List<ConnectionHistoryEntity>>

    @Query("INSERT INTO connection_history(profileName,serverAddress,protocol,startedAt) VALUES(?,?,?,?)")
    suspend fun insert(entry: ConnectionHistoryEntity): Long

    @Query("UPDATE connection_history SET endedAt = ?, totalDownBytes = ?, totalUpBytes = ?, exitIp = ?, country = ? WHERE id = ?")
    suspend fun finish(id: Long, endedAt: Long, down: Long, up: Long, exitIp: String?, country: String?)

    @Query("DELETE FROM connection_history")
    suspend fun clear()
}

/** Desktop database: the Android schema v3 created verbatim on xerial SQLite. */
class KuvaDatabase(private val db: KuvaSqlite) {
    val profileDao = DesktopProfileDao(db)
    val subscriptionDao = DesktopSubscriptionDao(db)
    val connectionHistoryDao = DesktopHistoryDao(db)

    companion object {
        fun create(name: String): KuvaDatabase {
            val sql = KuvaSqlite(name)
            sql.exec(SCHEMA_V3)
            return KuvaDatabase(sql)
        }

        const val SCHEMA_V3 = """
CREATE TABLE IF NOT EXISTS profiles (
  id INTEGER PRIMARY KEY AUTOINCREMENT, scope TEXT NOT NULL, name TEXT NOT NULL,
  protocol TEXT NOT NULL, address TEXT NOT NULL, port INTEGER NOT NULL,
  uuidEnc TEXT, method TEXT, alterId INTEGER NOT NULL DEFAULT 0, flow TEXT,
  encryption TEXT, network TEXT NOT NULL DEFAULT 'tcp', security TEXT NOT NULL DEFAULT 'none',
  sni TEXT, host TEXT, path TEXT, serviceName TEXT, alpn TEXT, fingerprint TEXT,
  publicKeyEnc TEXT, shortId TEXT, spiderX TEXT, allowInsecure INTEGER NOT NULL DEFAULT 0,
  source TEXT, discoveredAt INTEGER NOT NULL, fingerprintHash TEXT NOT NULL,
  pingMs INTEGER, speedDownKbps REAL, speedUpKbps REAL, lastTestedAt INTEGER,
  country TEXT, isFavorite INTEGER NOT NULL DEFAULT 0, isSelected INTEGER NOT NULL DEFAULT 0,
  isFromSearch INTEGER NOT NULL DEFAULT 0, inVault INTEGER NOT NULL DEFAULT 0,
  subscriptionId INTEGER, rawJsonEnc TEXT);
CREATE TABLE IF NOT EXISTS subscriptions (
  id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, urlEnc TEXT NOT NULL,
  lastUpdated INTEGER, configCount INTEGER NOT NULL DEFAULT 0, lastError TEXT,
  uploadBytes INTEGER, downloadBytes INTEGER, totalBytes INTEGER, expireEpochSec INTEGER,
  autoUpdate INTEGER NOT NULL DEFAULT 1, pinned INTEGER NOT NULL DEFAULT 0);
CREATE TABLE IF NOT EXISTS connection_history (
  id INTEGER PRIMARY KEY AUTOINCREMENT, profileName TEXT NOT NULL, serverAddress TEXT NOT NULL,
  protocol TEXT NOT NULL, startedAt INTEGER NOT NULL, endedAt INTEGER,
  totalDownBytes INTEGER NOT NULL DEFAULT 0, totalUpBytes INTEGER NOT NULL DEFAULT 0,
  exitIp TEXT, country TEXT);
CREATE INDEX IF NOT EXISTS idx_profiles_scope ON profiles(scope);
CREATE INDEX IF NOT EXISTS idx_profiles_fp ON profiles(fingerprintHash);
"""
    }
}
