package com.kuva.vpn.data.db

import androidx.room.KuvaSqlite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

// Desktop DAO implementations - the exact same SQL as the Android Room
// queries, executed on xerial SQLite. Boolean maps to 0/1 like Room does.

private fun rsProfile(rs: java.sql.ResultSet) = ProfileEntity(
    id = rs.getLong("id"),
    scope = rs.getString("scope"),
    name = rs.getString("name"),
    protocol = rs.getString("protocol"),
    address = rs.getString("address"),
    port = rs.getInt("port"),
    uuidEnc = rs.getString("uuidEnc"),
    method = rs.getString("method"),
    alterId = rs.getInt("alterId"),
    flow = rs.getString("flow"),
    encryption = rs.getString("encryption"),
    network = rs.getString("network"),
    security = rs.getString("security"),
    sni = rs.getString("sni"),
    host = rs.getString("host"),
    path = rs.getString("path"),
    serviceName = rs.getString("serviceName"),
    alpn = rs.getString("alpn"),
    fingerprint = rs.getString("fingerprint"),
    publicKeyEnc = rs.getString("publicKeyEnc"),
    shortId = rs.getString("shortId"),
    spiderX = rs.getString("spiderX"),
    allowInsecure = rs.getInt("allowInsecure") != 0,
    source = rs.getString("source"),
    discoveredAt = rs.getLong("discoveredAt"),
    fingerprintHash = rs.getString("fingerprintHash"),
    pingMs = rs.getObject("pingMs")?.let { rs.getInt("pingMs") },
    speedDownKbps = rs.getObject("speedDownKbps")?.let { rs.getDouble("speedDownKbps") },
    speedUpKbps = rs.getObject("speedUpKbps")?.let { rs.getDouble("speedUpKbps") },
    lastTestedAt = rs.getObject("lastTestedAt")?.let { rs.getLong("lastTestedAt") },
    country = rs.getString("country"),
    isFavorite = rs.getInt("isFavorite") != 0,
    isSelected = rs.getInt("isSelected") != 0,
    isFromSearch = rs.getInt("isFromSearch") != 0,
    inVault = rs.getInt("inVault") != 0,
    subscriptionId = rs.getObject("subscriptionId")?.let { rs.getLong("subscriptionId") },
    rawJsonEnc = rs.getString("rawJsonEnc"),
)

private fun rsSub(rs: java.sql.ResultSet) = SubscriptionEntity(
    id = rs.getLong("id"),
    name = rs.getString("name"),
    urlEnc = rs.getString("urlEnc"),
    lastUpdated = rs.getObject("lastUpdated")?.let { rs.getLong("lastUpdated") },
    configCount = rs.getInt("configCount"),
    lastError = rs.getString("lastError"),
    uploadBytes = rs.getObject("uploadBytes")?.let { rs.getLong("uploadBytes") },
    downloadBytes = rs.getObject("downloadBytes")?.let { rs.getLong("downloadBytes") },
    totalBytes = rs.getObject("totalBytes")?.let { rs.getLong("totalBytes") },
    expireEpochSec = rs.getObject("expireEpochSec")?.let { rs.getLong("expireEpochSec") },
    autoUpdate = rs.getInt("autoUpdate") != 0,
    pinned = rs.getInt("pinned") != 0,
)

private fun rsHistory(rs: java.sql.ResultSet) = ConnectionHistoryEntity(
    id = rs.getLong("id"),
    profileName = rs.getString("profileName"),
    serverAddress = rs.getString("serverAddress"),
    protocol = rs.getString("protocol"),
    startedAt = rs.getLong("startedAt"),
    endedAt = rs.getObject("endedAt")?.let { rs.getLong("endedAt") },
    totalDownBytes = rs.getLong("totalDownBytes"),
    totalUpBytes = rs.getLong("totalUpBytes"),
    exitIp = rs.getString("exitIp"),
    country = rs.getString("country"),
)

class DesktopProfileDao(private val db: KuvaSqlite) : ProfileDao {
    private fun observe(sql: String, vararg args: Any?): Flow<List<ProfileEntity>> =
        db.observe(sql, *args) { rsProfile(it) }

    override fun observeByScope(scope: String) = observe(
        "SELECT * FROM profiles WHERE scope = ? ORDER BY isFavorite DESC, CASE WHEN pingMs IS NULL THEN 1 ELSE 0 END, CASE WHEN pingMs < 0 THEN 1 ELSE 0 END, pingMs", scope)
    override suspend fun getByScope(scope: String) = withContext(Dispatchers.IO) {
        db.select("SELECT * FROM profiles WHERE scope = ? ORDER BY isFavorite DESC, pingMs IS NULL, pingMs < 0, pingMs", scope) { rsProfile(it) }
    }
    override fun observeSearch(scope: String) = observe(
        "SELECT * FROM profiles WHERE scope = ? AND inVault = 0 ORDER BY id", scope)
    override fun observeVault(scope: String) = observe(
        "SELECT * FROM profiles WHERE scope = ? AND inVault = 1 ORDER BY isFavorite DESC, pingMs IS NULL, pingMs < 0, pingMs", scope)
    override suspend fun moveToVault(ids: List<Long>) = withContext(Dispatchers.IO) {
        ids.forEach { db.exec("UPDATE profiles SET inVault = 1 WHERE id = ?", it) }
    }
    override suspend fun getById(id: Long) = withContext(Dispatchers.IO) {
        db.select("SELECT * FROM profiles WHERE id = ?", id) { rsProfile(it) }.firstOrNull()
    }
    override fun observeById(id: Long): Flow<ProfileEntity?> =
        db.observe("SELECT * FROM profiles WHERE id = ?", id) { rsProfile(it) }.map { it.firstOrNull() }
    override suspend fun getSelected() = withContext(Dispatchers.IO) {
        db.select("SELECT * FROM profiles WHERE isSelected LIMIT 1") { rsProfile(it) }.firstOrNull()
    }
    override fun observeSelected(): Flow<ProfileEntity?> =
        db.observe("SELECT * FROM profiles WHERE isSelected LIMIT 1") { rsProfile(it) }.map { it.firstOrNull() }
    override suspend fun count(scope: String) = withContext(Dispatchers.IO) {
        db.select("SELECT COUNT(*) AS c FROM profiles WHERE scope = ?", scope) { it.getInt("c") }.first()
    }
    override suspend fun findByFingerprint(scope: String, hash: String) = withContext(Dispatchers.IO) {
        db.select("SELECT * FROM profiles WHERE scope = ? AND fingerprintHash = ? LIMIT 1", scope, hash) { rsProfile(it) }.firstOrNull()
    }

    private val INSERT_ALL_COLUMNS = "scope,name,protocol,address,port,uuidEnc,method,alterId,`flow`,encryption,network,security,sni,host,path,serviceName,alpn,fingerprint,publicKeyEnc,shortId,spiderX,allowInsecure,source,discoveredAt,fingerprintHash,pingMs,speedDownKbps,speedUpKbps,lastTestedAt,country,isFavorite,isSelected,isFromSearch,inVault,subscriptionId,rawJsonEnc"
    private val INSERT_ALL_PH = "(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"

    private fun bind(ps: java.sql.PreparedStatement, p: ProfileEntity, withId: Boolean) {
        var i = 1
        if (withId) ps.setLong(i++, p.id)
        ps.setString(i++, p.scope); ps.setString(i++, p.name)
        ps.setString(i++, p.protocol); ps.setString(i++, p.address); ps.setInt(i++, p.port)
        ps.setString(i++, p.uuidEnc); ps.setString(i++, p.method); ps.setInt(i++, p.alterId)
        ps.setString(i++, p.flow); ps.setString(i++, p.encryption)
        ps.setString(i++, p.network); ps.setString(i++, p.security)
        ps.setString(i++, p.sni); ps.setString(i++, p.host); ps.setString(i++, p.path)
        ps.setString(i++, p.serviceName); ps.setString(i++, p.alpn); ps.setString(i++, p.fingerprint)
        ps.setString(i++, p.publicKeyEnc); ps.setString(i++, p.shortId); ps.setString(i++, p.spiderX)
        ps.setInt(i++, if (p.allowInsecure) 1 else 0); ps.setString(i++, p.source)
        ps.setLong(i++, p.discoveredAt); ps.setString(i++, p.fingerprintHash)
        if (p.pingMs != null) ps.setInt(i++, p.pingMs!!) else ps.setNull(i++, java.sql.Types.INTEGER)
        if (p.speedDownKbps != null) ps.setDouble(i++, p.speedDownKbps!!) else ps.setNull(i++, java.sql.Types.REAL)
        if (p.speedUpKbps != null) ps.setDouble(i++, p.speedUpKbps!!) else ps.setNull(i++, java.sql.Types.REAL)
        if (p.lastTestedAt != null) ps.setLong(i++, p.lastTestedAt!!) else ps.setNull(i++, java.sql.Types.INTEGER)
        ps.setString(i++, p.country)
        ps.setInt(i++, if (p.isFavorite) 1 else 0); ps.setInt(i++, if (p.isSelected) 1 else 0)
        ps.setInt(i++, if (p.isFromSearch) 1 else 0); ps.setInt(i++, if (p.inVault) 1 else 0)
        if (p.subscriptionId != null) ps.setLong(i++, p.subscriptionId!!) else ps.setNull(i++, java.sql.Types.INTEGER)
        ps.setString(i++, p.rawJsonEnc)
    }

    override suspend fun insert(profile: ProfileEntity): Long = withContext(Dispatchers.IO) {
        db.conn.prepareStatement("INSERT OR REPLACE INTO profiles ($INSERT_ALL_COLUMNS) VALUES$INSERT_ALL_PH").use { ps ->
            bind(ps, profile, withId = false)
            ps.executeUpdate()
            ps.generatedKeys.use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }
    }

    override suspend fun insertAll(profiles: List<ProfileEntity>): List<Long> = withContext(Dispatchers.IO) {
        val ids = mutableListOf<Long>()
        // PATCH 068: INSERT_ALL_PH already carries its own parentheses, so
        // the old VALUES(?,$INSERT_ALL_PH) produced VALUES(?,(?,?,...)) -
        // SQLite parsed the nested row-value as ONE value -> "2 values for
        // 37 columns" on every batched import (the whole free-config search
        // died at insert). Drop the leading paren instead of wrapping.
        // PATCH 069b: search results carry id=0. INSERT OR REPLACE with an
        // explicit id=0 REPLACED the same row on every insert - a 50-config
        // batch left exactly ONE row (id=0, the last config). New rows omit
        // the id column so SQLite autoincrement assigns a real id.
        profiles.forEach { p ->
            val sql = if (p.id == 0L)
                "INSERT OR REPLACE INTO profiles ($INSERT_ALL_COLUMNS) VALUES$INSERT_ALL_PH"
            else
                "INSERT OR REPLACE INTO profiles (id,$INSERT_ALL_COLUMNS) VALUES(?," + INSERT_ALL_PH.substring(1)
            db.conn.prepareStatement(sql).use { ps ->
                bind(ps, p, withId = p.id != 0L)
                ps.executeUpdate()
                ps.generatedKeys.use { rs -> ids.add(if (rs.next()) rs.getLong(1) else 0L) }
            }
        }
        ids
    }

    override suspend fun update(profile: ProfileEntity): Unit = withContext(Dispatchers.IO) {
        
        db.conn.prepareStatement("UPDATE profiles SET scope=?,name=?,protocol=?,address=?,port=?,uuidEnc=?,method=?,alterId=?,`flow`=?,encryption=?,network=?,security=?,sni=?,host=?,path=?,serviceName=?,alpn=?,fingerprint=?,publicKeyEnc=?,shortId=?,spiderX=?,allowInsecure=?,source=?,discoveredAt=?,fingerprintHash=?,pingMs=?,speedDownKbps=?,speedUpKbps=?,lastTestedAt=?,country=?,isFavorite=?,isSelected=?,isFromSearch=?,inVault=?,subscriptionId=?,rawJsonEnc=? WHERE id=?").use { ps ->
            bind(ps, profile, withId = false)
            ps.setLong(37, profile.id)
            ps.executeUpdate()
        }
    }

    override suspend fun selectById(id: Long?): Unit = withContext(Dispatchers.IO) {
        
        db.exec("UPDATE profiles SET isSelected = CASE WHEN ? IS NULL THEN 0 ELSE (id = ?) END", id, id)
    }
    override suspend fun deleteScoped(id: Long, scope: String) = withContext(Dispatchers.IO) {
        db.exec("DELETE FROM profiles WHERE id = ? AND scope = ?", id, scope)
    }
    override suspend fun deleteDeadScoped(scope: String) = withContext(Dispatchers.IO) {
        db.exec("DELETE FROM profiles WHERE scope = ? AND isFavorite = 0 AND (pingMs IS NULL OR pingMs < 0)", scope)
    }
    override suspend fun deleteSearchResults(scope: String) = withContext(Dispatchers.IO) {
        db.exec("DELETE FROM profiles WHERE scope = ? AND isFromSearch = 1 AND inVault = 0", scope)
    }
    override suspend fun markFromSearchCleared(ids: List<Long>, scope: String) = withContext(Dispatchers.IO) {
        ids.forEach { db.exec("UPDATE profiles SET isFromSearch = 0 WHERE id = ? AND scope = ?", it, scope) }
    }
    override suspend fun deleteByIds(ids: List<Long>, scope: String) = withContext(Dispatchers.IO) {
        var n = 0
        ids.forEach { n += db.exec("DELETE FROM profiles WHERE id = ? AND scope = ?", it, scope) }
        n
    }
    override suspend fun clearPingByIds(ids: List<Long>) = withContext(Dispatchers.IO) {
        ids.forEach { db.exec("UPDATE profiles SET pingMs = NULL, lastTestedAt = NULL WHERE id = ?", it) }
    }
    override suspend fun deleteBySubscription(scope: String, subId: Long) = withContext(Dispatchers.IO) {
        db.exec("DELETE FROM profiles WHERE scope = ? AND subscriptionId = ?", scope, subId)
    }
    override suspend fun resetAllTestResults(): Unit = withContext(Dispatchers.IO) {
        
        db.exec("UPDATE profiles SET pingMs = NULL, speedDownKbps = NULL, speedUpKbps = NULL, lastTestedAt = NULL")
    }
    override suspend fun markTested(id: Long, pingMs: Int, testedAt: Long): Unit = withContext(Dispatchers.IO) {
        
        db.exec("UPDATE profiles SET pingMs = ?, lastTestedAt = ? WHERE id = ?", pingMs, testedAt, id)
    }
    override suspend fun markSpeed(id: Long, down: Double, up: Double, testedAt: Long): Unit = withContext(Dispatchers.IO) {
        
        db.exec("UPDATE profiles SET speedDownKbps = ?, speedUpKbps = ?, lastTestedAt = ? WHERE id = ?", down, up, testedAt, id)
    }
    override suspend fun setFavorite(id: Long, fav: Boolean, scope: String): Unit = withContext(Dispatchers.IO) {
        
        db.exec("UPDATE profiles SET isFavorite = ? WHERE id = ? AND scope = ?", if (fav) 1 else 0, id, scope)
    }
    override suspend fun markFromSearch(ids: List<Long>) = withContext(Dispatchers.IO) {
        ids.forEach { db.exec("UPDATE profiles SET isFromSearch = 1 WHERE id = ?", it) }
    }
    override suspend fun clearFromSearch(scope: String): Unit = withContext(Dispatchers.IO) {
        
        db.exec("UPDATE profiles SET isFromSearch = 0 WHERE scope = ?", scope)
    }
}

class DesktopSubscriptionDao(private val db: KuvaSqlite) : SubscriptionDao {
    override fun observeAll(): Flow<List<SubscriptionEntity>> =
        db.observe("SELECT * FROM subscriptions ORDER BY pinned DESC, id ASC") { rsSub(it) }
    override suspend fun getAll() = withContext(Dispatchers.IO) {
        db.select("SELECT * FROM subscriptions ORDER BY pinned DESC, id ASC") { rsSub(it) }
    }
    override suspend fun getById(id: Long) = withContext(Dispatchers.IO) {
        db.select("SELECT * FROM subscriptions WHERE id = ?", id) { rsSub(it) }.firstOrNull()
    }
    override suspend fun insert(sub: SubscriptionEntity): Long = withContext(Dispatchers.IO) {
        db.conn.prepareStatement("INSERT OR REPLACE INTO subscriptions(name,urlEnc,lastUpdated,configCount,lastError,uploadBytes,downloadBytes,totalBytes,expireEpochSec,autoUpdate,pinned) VALUES(?,?,?,?,?,?,?,?,?,?,?)").use { ps ->
            ps.setString(1, sub.name); ps.setString(2, sub.urlEnc)
            if (sub.lastUpdated != null) ps.setLong(3, sub.lastUpdated!!) else ps.setNull(3, java.sql.Types.INTEGER)
            ps.setInt(4, sub.configCount); ps.setString(5, sub.lastError)
            if (sub.uploadBytes != null) ps.setLong(6, sub.uploadBytes!!) else ps.setNull(6, java.sql.Types.INTEGER)
            if (sub.downloadBytes != null) ps.setLong(7, sub.downloadBytes!!) else ps.setNull(7, java.sql.Types.INTEGER)
            if (sub.totalBytes != null) ps.setLong(8, sub.totalBytes!!) else ps.setNull(8, java.sql.Types.INTEGER)
            if (sub.expireEpochSec != null) ps.setLong(9, sub.expireEpochSec!!) else ps.setNull(9, java.sql.Types.INTEGER)
            ps.setInt(10, if (sub.autoUpdate) 1 else 0); ps.setInt(11, if (sub.pinned) 1 else 0)
            ps.executeUpdate()
            ps.generatedKeys.use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }
    }
    override suspend fun update(sub: SubscriptionEntity): Unit = withContext(Dispatchers.IO) {
        
        db.exec("UPDATE subscriptions SET name=?,urlEnc=?,lastUpdated=?,configCount=?,lastError=?,uploadBytes=?,downloadBytes=?,totalBytes=?,expireEpochSec=?,autoUpdate=?,pinned=? WHERE id=?",
            sub.name, sub.urlEnc, sub.lastUpdated, sub.configCount, sub.lastError,
            sub.uploadBytes, sub.downloadBytes, sub.totalBytes, sub.expireEpochSec,
            if (sub.autoUpdate) 1 else 0, if (sub.pinned) 1 else 0, sub.id)
    }
    override suspend fun delete(id: Long): Unit = withContext(Dispatchers.IO) { db.exec("DELETE FROM subscriptions WHERE id = ?", id) }
    override suspend fun markUpdated(id: Long, ts: Long, count: Int, up: Long?, down: Long?, total: Long?, expire: Long?): Unit =
        withContext(Dispatchers.IO) {
            db.exec("UPDATE subscriptions SET lastUpdated = ?, configCount = ?, lastError = NULL, uploadBytes = ?, downloadBytes = ?, totalBytes = ?, expireEpochSec = ? WHERE id = ?",
                ts, count, up, down, total, expire, id)
        }
    override suspend fun markError(id: Long, err: String): Unit = withContext(Dispatchers.IO) {
        db.exec("UPDATE subscriptions SET lastError = ? WHERE id = ?", err, id)
    }
}

class DesktopHistoryDao(private val db: KuvaSqlite) : ConnectionHistoryDao {
    override fun observeRecent(limit: Int): Flow<List<ConnectionHistoryEntity>> =
        db.observe("SELECT * FROM connection_history ORDER BY startedAt DESC LIMIT $limit") { rsHistory(it) }
    override suspend fun insert(entry: ConnectionHistoryEntity): Long = withContext(Dispatchers.IO) {
        db.insertReturningId("INSERT INTO connection_history(profileName,serverAddress,protocol,startedAt) VALUES(?,?,?,?)",
            entry.profileName, entry.serverAddress, entry.protocol, entry.startedAt)
    }
    override suspend fun finish(id: Long, endedAt: Long, down: Long, up: Long, exitIp: String?, country: String?): Unit =
        withContext(Dispatchers.IO) {
            db.exec("UPDATE connection_history SET endedAt = ?, totalDownBytes = ?, totalUpBytes = ?, exitIp = ?, country = ? WHERE id = ?",
                endedAt, down, up, exitIp, country, id)
        }
    override suspend fun clear(): Unit = withContext(Dispatchers.IO) { db.exec("DELETE FROM connection_history") }
}
