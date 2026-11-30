package au.howesthat.whirl.core.data

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.io.IOException
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The settings: [SETTING_FIELDS] and nothing secret, so it can be backed up and exported. Its file name is one no version
 * up to v1.10 wrote, so it never holds the key: see [legacySettingsStore].
 */
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = SETTINGS_STORE,
    corruptionHandler = emptyOnCorruption(),
    produceMigrations = { context -> listOf(MoveSettingsOver(context.legacySettingsStore), DropStoredDefaults) },
)

/**
 * Up to v1.10 the settings file, and up to v1.8 the API key and account were in it too. An update from v1.8 leaves them
 * there until the app first runs (Auto Backup does not run the app's code), so this file is backed up only end-to-end
 * encrypted, as the account file is. Read only to move its contents out: [MoveSettingsOver] and [MoveAccountOut] each
 * remove what they copied, which leaves it empty.
 */
private val Context.legacySettingsStore: DataStore<Preferences> by preferencesDataStore(
    name = LEGACY_SETTINGS_STORE,
    corruptionHandler = emptyOnCorruption(),
)

/** The API key and its account, apart from the settings so the backup rules can treat them differently. */
private val Context.accountStore: DataStore<Preferences> by preferencesDataStore(
    name = ACCOUNT_STORE,
    corruptionHandler = emptyOnCorruption(),
    produceMigrations = { context -> listOf(MoveAccountOut(context.legacySettingsStore)) },
)

/**
 * A file that cannot be parsed is replaced with an empty one (defaults, or signed out) rather than failing every read:
 * otherwise the app could not start until its data was cleared.
 */
internal fun emptyOnCorruption() = ReplaceFileCorruptionHandler { emptyPreferences() }

/** The DataStore files (`files/datastore/<name>.preferences_pb`); the backup rules name each one. */
const val SETTINGS_STORE = "settings_v2"
const val LEGACY_SETTINGS_STORE = "settings"
const val ACCOUNT_STORE = "account"

/** Every DataStore file, so a test can check the backup rules classify each one. */
val DATASTORE_FILES: List<String> get() = listOf(SETTINGS_STORE, LEGACY_SETTINGS_STORE, ACCOUNT_STORE, LIBRARY_STORE)

/** What the account store holds. Up to v1.8 these were in the settings store. */
private object AccountKeys {
    val apiKey = stringPreferencesKey("api_key")
    val userId = longPreferencesKey("user_id")
    val userName = stringPreferencesKey("user_name")
    val setupDone = booleanPreferencesKey("setup_done")
    val all = listOf(apiKey, userId, userName, setupDone)
}

/** What the settings store holds besides [Settings]: v1.0's colour switch. */
private object Keys {
    /** v1.0's "Use wallpaper colours"; read only, to choose the first palette. */
    val dynamicColor = booleanPreferencesKey("dynamic_color")
}

/**
 * One setting in the store: its key, its [Settings] field, and how it is stored. Its default is the field's value in
 * `Settings()`; a value equal to the default is not stored. A settings file ([SettingsFile]) holds the same stored
 * form under the same name, as a JSON value.
 */
internal class SettingField<T, S : Any>(
    val key: Preferences.Key<S>,
    private val get: (Settings) -> T,
    private val set: Settings.(T) -> Settings,
    private val encode: (T) -> S,
    /** Null for a value this version does not know (an enum constant since removed): the default is used. */
    private val decode: (S) -> T?,
    private val toJson: (S) -> JsonPrimitive,
    /** Null for a JSON value of the wrong type. */
    private val fromJson: (JsonPrimitive) -> S?,
    /** What a settings file may set; the app's own choices are always valid. */
    private val valid: (T) -> Boolean = { true },
) {
    fun read(p: Preferences, s: Settings): Settings = p[key]?.let(decode)?.let { s.set(it) } ?: s

    fun write(p: MutablePreferences, s: Settings) {
        val value = get(s)
        if (value == get(DEFAULTS)) p.remove(key) else p[key] = encode(value)
    }

    /** The value in [s], typed, to compare and to show. */
    fun valueIn(s: Settings): Any = get(s) as Any

    fun json(s: Settings): JsonPrimitive = toJson(encode(get(s)))

    /** [s] with this setting taken from [element], or null when [element] is not a value this version can apply. */
    fun applyJson(element: JsonElement, s: Settings): Settings? =
        (element as? JsonPrimitive)?.let(fromJson)?.let(decode)?.takeIf(valid)?.let { s.set(it) }
}

private val DEFAULTS = Settings()

// JSON as strictly as the store: a boolean is true or false, a number is not "60", a string is quoted.
private fun jsonBool(j: JsonPrimitive) = if (j.isString) null else j.booleanOrNull
private fun jsonInt(j: JsonPrimitive) = if (j.isString) null else j.intOrNull
private fun jsonString(j: JsonPrimitive) = if (j.isString) j.content else null

private fun bool(name: String, get: (Settings) -> Boolean, set: Settings.(Boolean) -> Settings) =
    SettingField(booleanPreferencesKey(name), get, set, { it }, { it }, { JsonPrimitive(it) }, ::jsonBool)

private fun int(name: String, get: (Settings) -> Int, allowed: List<Int>, set: Settings.(Int) -> Settings) =
    SettingField(intPreferencesKey(name), get, set, { it }, { it }, { JsonPrimitive(it) }, ::jsonInt, valid = { it in allowed })

private fun string(name: String, get: (Settings) -> String, set: Settings.(String) -> Settings) =
    SettingField(stringPreferencesKey(name), get, set, { it }, { it }, { JsonPrimitive(it) }, ::jsonString, valid = { it.length <= 64 })

private fun time(name: String, get: (Settings) -> LocalTime, set: Settings.(LocalTime) -> Settings) =
    SettingField(stringPreferencesKey(name), get, set, LocalTime::toString, { runCatching { LocalTime.parse(it) }.getOrNull() }, { JsonPrimitive(it) }, ::jsonString)

private inline fun <reified E : Enum<E>> enum(name: String, noinline get: (Settings) -> E, noinline set: Settings.(E) -> Settings) =
    SettingField(
        stringPreferencesKey(name), get, set, { it.name }, { stored -> enumValues<E>().firstOrNull { it.name == stored } },
        { JsonPrimitive(it) }, ::jsonString,
    )

/** Every setting, once: the stored names are fixed, since they are in users' stores. */
internal val SETTING_FIELDS: List<SettingField<*, *>> = listOf(
    enum("homepage", Settings::homepage) { copy(homepage = it) },
    enum("theme", Settings::theme) { copy(theme = it) },
    // With no palette stored, v1.0's switch (if it was turned off) chooses the first one: see toSettings().
    string("palette", Settings::palette) { copy(palette = it) },
    string("layout", Settings::layout) { copy(layout = it) },
    time("night_start", Settings::nightStart) { copy(nightStart = it) },
    time("night_end", Settings::nightEnd) { copy(nightEnd = it) },
    enum("post_font_size", Settings::postFontSize) { copy(postFontSize = it) },
    enum("text_scale", Settings::textScale) { copy(textScale = it) },
    bool("screen_animations", Settings::screenAnimations) { copy(screenAnimations = it) },
    bool("two_pane", Settings::twoPane) { copy(twoPane = it) },
    bool("two_pane_landscape_only", Settings::twoPaneLandscapeOnly) { copy(twoPaneLandscapeOnly = it) },
    bool("browser_app", Settings::browserApp) { copy(browserApp = it) },
    bool("watched_notify", Settings::watchedNotify) { copy(watchedNotify = it) },
    int("notify_interval", Settings::notifyIntervalMinutes, Settings.NOTIFY_INTERVALS) { copy(notifyIntervalMinutes = it) },
    enum("notify_style", Settings::notifyStyle) { copy(notifyStyle = it) },
    bool("notify_keep_until_read", Settings::notifyKeepUntilRead) { copy(notifyKeepUntilRead = it) },
    enum("notify_posts", Settings::notifyPosts) { copy(notifyPosts = it) },
    bool("open_threads_in_browser", Settings::openThreadsInBrowser) { copy(openThreadsInBrowser = it) },
    bool("load_public_at_bottom", Settings::loadPublicAtBottom) { copy(loadPublicAtBottom = it) },
    bool("load_private_at_bottom", Settings::loadPrivateAtBottom) { copy(loadPrivateAtBottom = it) },
    bool("read_threads_as_scroll", Settings::readThreadsAsScroll) { copy(readThreadsAsScroll = it) },
    int("recent_days", Settings::recentHistoryDays, Settings.RECENT_DAYS) { copy(recentHistoryDays = it) },
    bool("load_recent_at_top", Settings::loadRecentAtTop) { copy(loadRecentAtTop = it) },
    bool("ignore_own_replies_recent", Settings::ignoreOwnRepliesRecent) { copy(ignoreOwnRepliesRecent = it) },
    bool("load_watched_at_top", Settings::loadWatchedAtTop) { copy(loadWatchedAtTop = it) },
    bool("ignore_own_replies_watched", Settings::ignoreOwnRepliesWatched) { copy(ignoreOwnRepliesWatched = it) },
    bool("watched_auto_mark_read", Settings::watchedAutoMarkAsRead) { copy(watchedAutoMarkAsRead = it) },
    bool("watched_back_to_list", Settings::watchedBackToList) { copy(watchedBackToList = it) },
    bool("watch_undo", Settings::watchUndo) { copy(watchUndo = it) },
    int("undo_seconds", Settings::undoSeconds, Settings.UNDO_SECONDS) { copy(undoSeconds = it) },
)

private val PALETTE = SETTING_FIELDS.single { it.key.name == "palette" }.key

private fun Preferences.toSettings(): Settings {
    val first = if (this[PALETTE] == null && this[Keys.dynamicColor] == false) DEFAULTS.copy(palette = "whirl") else DEFAULTS
    return SETTING_FIELDS.fold(first) { s, field -> field.read(this, s) }
}

/**
 * Stores [s], leaving out what equals the default, so a default changed in a later version reaches everyone who never
 * changed that setting.
 */
private fun MutablePreferences.writeSettings(s: Settings) {
    SETTING_FIELDS.forEach { it.write(this, s) }
    // v1.0's switch only chose the first palette; from now on the palette key (or its absence) says.
    remove(Keys.dynamicColor)
}

/**
 * Once (v1.7): up to v1.6 every settings change stored every setting, pinning the defaults of the time. Drops the
 * stored values that equal today's defaults, as [SettingsRepository.update] now leaves them out. Nothing reads
 * differently; a later change of default then reaches these users too.
 */
internal object DropStoredDefaults : DataMigration<Preferences> {
    val done = booleanPreferencesKey("stored_defaults_dropped")

    override suspend fun shouldMigrate(currentData: Preferences) = currentData[done] != true

    override suspend fun migrate(currentData: Preferences): Preferences = currentData.toMutablePreferences().apply {
        writeSettings(toSettings())
        this[done] = true
    }

    override suspend fun cleanUp() = Unit
}

/**
 * Once (after v1.10), on the settings store: copies the settings and their markers from the legacy file
 * ([LEGACY_SETTINGS_STORE]), never anything else, then removes from there all but the account (which [MoveAccountOut]
 * moves). As [MoveAccountOut]: the copy runs once (the marker), and a removal that failed is tried again on a later
 * start without copying again.
 */
internal class MoveSettingsOver(private val legacy: DataStore<Preferences>) : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences) =
        currentData[moved] != true || legacy.data.first().asMap().keys.any { it !in AccountKeys.all }

    override suspend fun migrate(currentData: Preferences): Preferences {
        if (currentData[moved] == true) return currentData
        val old = legacy.data.first()
        return currentData.toMutablePreferences().apply {
            old.asMap().forEach { (key, value) ->
                @Suppress("UNCHECKED_CAST")
                if (key.name in COPIED) this[key as Preferences.Key<Any>] = value
            }
            this[moved] = true
        }
    }

    override suspend fun cleanUp() {
        try {
            legacy.edit { p -> p.asMap().keys.filter { it !in AccountKeys.all }.forEach { p.remove(it) } }
        } catch (_: IOException) {
            // Retried on a later start.
        }
    }

    private companion object {
        val moved = booleanPreferencesKey("moved_from_legacy_settings")
        /** What the settings store holds: the settings, v1.0's colour switch and v1.7's marker. Never the account. */
        val COPIED = SETTING_FIELDS.map { it.key.name }.toSet() + Keys.dynamicColor.name + DropStoredDefaults.done.name
    }
}

/**
 * Once (v1.9), on the account store: copies the key and account out of the legacy settings store
 * ([LEGACY_SETTINGS_STORE]), then removes them there. The copy runs once (the marker); the removal is retried on a later start
 * if it failed, and never copies again, so it cannot bring back an account signed out since.
 */
internal class MoveAccountOut(private val legacy: DataStore<Preferences>) : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences) =
        currentData[moved] != true || AccountKeys.all.any { it in legacy.data.first() }

    override suspend fun migrate(currentData: Preferences): Preferences {
        if (currentData[moved] == true) return currentData
        val old = legacy.data.first()
        return currentData.toMutablePreferences().apply {
            AccountKeys.all.forEach { copy(old, it) }
            this[moved] = true
        }
    }

    /**
     * A failure here is swallowed: DataStore would otherwise fail every read and write of the account store until it
     * succeeded (a full disk would stop the app starting). [shouldMigrate] sees the keys still in the legacy file and
     * tries the removal again on a later start.
     */
    override suspend fun cleanUp() {
        try {
            legacy.edit { p -> AccountKeys.all.forEach { p.remove(it) } }
        } catch (_: IOException) {
            // Retried on a later start.
        }
    }

    private fun <T> MutablePreferences.copy(from: Preferences, key: Preferences.Key<T>) {
        from[key]?.let { this[key] = it }
    }

    private companion object {
        val moved = booleanPreferencesKey("moved_from_settings")
    }
}

/**
 * Settings, and the API key with its account, in two Preferences DataStores. The key is never logged; [apiKey] exists
 * for the network layer and nothing else should read it.
 */
@Singleton
class SettingsRepository internal constructor(
    private val store: DataStore<Preferences>,
    private val accountStore: DataStore<Preferences>,
) {

    @Inject constructor(@ApplicationContext context: Context) : this(context.dataStore, context.accountStore)

    /** The defaults while the file cannot be read (a corrupt one is replaced: [emptyOnCorruption]). */
    val settings: Flow<Settings> = store.data.emptyOnIoError().map { it.toSettings() }

    /**
     * The account store, its read retried a few times on a passing I/O error (a failed [MoveAccountOut] copy fails the
     * read until the next attempt), then read as signed out rather than crash the app.
     */
    private val accountData: Flow<Preferences> = accountStore.data.retryWhen { cause, attempt ->
        (cause is IOException && attempt < 3).also { if (it) delay(100L shl attempt.toInt()) }
    }.emptyOnIoError()

    /** The signed-in account, or null before setup / after log out. */
    val account: Flow<Account?> = accountData.map { p ->
        val id = p[AccountKeys.userId]
        if (p[AccountKeys.apiKey] != null && id != null) Account(id, p[AccountKeys.userName].orEmpty()) else null
    }

    /** True once the setup wizard has finished; the app starts in setup until then. */
    val isSetupDone: Flow<Boolean> = accountData.map { it[AccountKeys.setupDone] == true && it[AccountKeys.apiKey] != null }

    suspend fun apiKey(): String? = accountData.first()[AccountKeys.apiKey]

    suspend fun signIn(key: String, account: Account) {
        accountStore.edit {
            it[AccountKeys.apiKey] = key
            it[AccountKeys.userId] = account.userId
            it[AccountKeys.userName] = account.userName
        }
    }

    suspend fun signOut() {
        accountStore.edit { p -> AccountKeys.all.forEach { p.remove(it) } }
    }

    suspend fun setSetupDone() {
        accountStore.edit { it[AccountKeys.setupDone] = true }
    }

    /**
     * Applies [change] to the current settings and stores the result, as one read-modify-write: two updates at once
     * both take effect. Only settings that differ from the default are stored, so a default changed in a later version
     * reaches everyone who never changed that setting.
     */
    suspend fun update(change: (Settings) -> Settings) {
        store.edit { p -> p.writeSettings(change(p.toSettings())) }
    }
}

/** A read that keeps failing is read as empty (defaults, signed out), so its collectors do not crash the app. */
private fun Flow<Preferences>.emptyOnIoError(): Flow<Preferences> = catch { e ->
    if (e is IOException) emit(emptyPreferences()) else throw e
}
