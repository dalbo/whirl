package au.howesthat.whirl.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The key and account moved out of the settings store (v1.9), and the settings into a file no version that stored the
 * key wrote (after v1.10), so the settings file can be backed up. The app's three stores, on temp files.
 */
class AccountStoreTest {

    @get:Rule val tmp = TemporaryFolder()

    private val legacyFile by lazy { File(tmp.root, "settings.preferences_pb") }
    private val settingsFile by lazy { File(tmp.root, "settings_v2.preferences_pb") }
    private val accountFile by lazy { File(tmp.root, "account.preferences_pb") }
    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() = runBlocking { scopes.forEach { it.coroutineContext.job.cancelAndJoin() } }

    /** Opens the files as the app does; [close] before opening them again (one DataStore per file at a time). */
    private inner class Stores(wrapLegacy: (DataStore<Preferences>) -> DataStore<Preferences> = { it }) {
        private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also(scopes::add)
        val legacy = wrapLegacy(PreferenceDataStoreFactory.create(emptyOnCorruption(), scope = scope) { legacyFile })
        val settings = PreferenceDataStoreFactory.create(emptyOnCorruption(), listOf(MoveSettingsOver(legacy), DropStoredDefaults), scope) { settingsFile }
        val account = PreferenceDataStoreFactory.create(emptyOnCorruption(), listOf(MoveAccountOut(legacy)), scope) { accountFile }
        val repo = SettingsRepository(settings, account)

        suspend fun close() = scope.coroutineContext.job.cancelAndJoin()
    }

    /** What v1.8 stored after setup and a change of theme: settings and account in one file. */
    private suspend fun v18Store() {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        PreferenceDataStoreFactory.create(scope = scope) { legacyFile }.edit {
            it[stringPreferencesKey("theme")] = ThemeMode.DARK.name
            it[booleanPreferencesKey("stored_defaults_dropped")] = true
            it[stringPreferencesKey("api_key")] = "1234-5678"
            it[longPreferencesKey("user_id")] = 216903
            it[stringPreferencesKey("user_name")] = "d@llin"
            it[booleanPreferencesKey("setup_done")] = true
        }
        scope.coroutineContext.job.cancelAndJoin()
    }

    private suspend fun keys(store: DataStore<Preferences>) = store.data.first().asMap().keys.map { it.name }.toSet()

    @Test
    fun `v1_8's key and account move to the account file and leave the settings file`() = runBlocking {
        v18Store()
        val s = Stores()
        withTimeout(5_000) {
            assertEquals("1234-5678", s.repo.apiKey())
            assertEquals(Account(216903, "d@llin"), s.repo.account.first())
            assertTrue(s.repo.isSetupDone.first())
            assertEquals(ThemeMode.DARK, s.repo.settings.first().theme)
            assertEquals(setOf("theme", "stored_defaults_dropped", "moved_from_legacy_settings"), keys(s.settings))
            assertEquals(setOf("api_key", "user_id", "user_name", "setup_done", "moved_from_settings"), keys(s.account))
            assertEquals(emptySet(), keys(s.legacy), "the old file ends empty")
        }
    }

    @Test
    fun `the move runs once and never brings back an account signed out since`() = runBlocking {
        v18Store()
        val first = Stores()
        withTimeout(5_000) {
            first.repo.signOut()
            assertNull(first.repo.apiKey())
            assertEquals(ThemeMode.DARK, first.repo.settings.first().theme, "signing out keeps the settings")
        }
        first.close()

        val again = Stores()
        withTimeout(5_000) {
            assertNull(again.repo.apiKey())
            assertFalse(again.repo.isSetupDone.first())
            assertEquals(setOf("moved_from_settings"), keys(again.account))
        }
    }

    @Test
    fun `a fresh install starts with an empty account`() = runBlocking {
        val s = Stores()
        withTimeout(5_000) {
            assertNull(s.repo.account.first())
            s.repo.signIn("key", Account(1, "me"))
            s.repo.setSetupDone()
            assertTrue(s.repo.isSetupDone.first())
            assertEquals(setOf("stored_defaults_dropped", "moved_from_legacy_settings"), keys(s.settings), "nothing of the account in the settings file")
            assertFalse(legacyFile.exists(), "the old file is never written")
        }
    }

    @Test
    fun `a removal that keeps failing does not stop the app, and is done on a later start`() = runBlocking {
        v18Store()
        val s = Stores { real -> FailingEdits(real) { true } } // a full disk, for the whole run
        withTimeout(5_000) {
            assertEquals("1234-5678", s.repo.apiKey())
            assertTrue(s.repo.isSetupDone.first())
            assertEquals(ThemeMode.DARK, s.repo.settings.first().theme)
            assertTrue("api_key" in keys(s.legacy) && "theme" in keys(s.legacy), "still in the old file")
            s.repo.update { it.copy(theme = ThemeMode.LIGHT) }
        }
        s.close()

        val again = Stores()
        withTimeout(5_000) {
            assertEquals("1234-5678", again.repo.apiKey())
            assertEquals(ThemeMode.LIGHT, again.repo.settings.first().theme, "the old file's settings are not copied again")
            assertEquals(emptySet(), keys(again.legacy))
        }
    }

    @Test
    fun `keys left in the settings file are never copied again over a sign-out`() = runBlocking {
        v18Store()
        val s = Stores { real -> FailingEdits(real) { true } }
        withTimeout(5_000) {
            s.repo.signOut()
            assertNull(s.repo.apiKey())
            assertTrue("api_key" in keys(s.legacy), "the removal failed")
        }
        s.close()

        val again = Stores()
        withTimeout(5_000) {
            assertNull(again.repo.apiKey(), "the old key does not come back")
            assertFalse(again.repo.isSetupDone.first())
            assertEquals(setOf("theme", "stored_defaults_dropped"), keys(again.legacy), "the account is gone; the settings wait for their store")
        }
    }

    @Test
    fun `a backup taken by v1_9 or v1_10 restores its settings, and the old file ends empty`() = runBlocking {
        // Their settings file had no account; the account file was restored (or not) on its own.
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        PreferenceDataStoreFactory.create(scope = scope) { legacyFile }.edit {
            it[stringPreferencesKey("theme")] = ThemeMode.DARK.name
            it[intPreferencesKey("notify_interval")] = 30
            it[booleanPreferencesKey("stored_defaults_dropped")] = true
            it[stringPreferencesKey("gone_setting")] = "from an old version"
        }
        scope.coroutineContext.job.cancelAndJoin()

        val s = Stores()
        withTimeout(5_000) {
            assertEquals(ThemeMode.DARK, s.repo.settings.first().theme)
            assertEquals(30, s.repo.settings.first().notifyIntervalMinutes)
            assertNull(s.repo.account.first())
            assertEquals(setOf("theme", "notify_interval", "stored_defaults_dropped", "moved_from_legacy_settings"), keys(s.settings), "only settings are copied")
            assertEquals(emptySet(), keys(s.legacy))
        }
    }

    @Test
    fun `the key never reaches the new settings file, whichever store is read first`() = runBlocking {
        v18Store()
        val s = Stores()
        withTimeout(5_000) {
            assertEquals(ThemeMode.DARK, s.repo.settings.first().theme) // the settings store first
            assertEquals(setOf("theme", "stored_defaults_dropped", "moved_from_legacy_settings"), keys(s.settings))
            assertEquals(setOf("api_key", "user_id", "user_name", "setup_done"), keys(s.legacy), "the account waits for its own store")
            assertEquals("1234-5678", s.repo.apiKey())
            assertEquals(emptySet(), keys(s.legacy))
        }
        s.close()
        assertFalse("1234-5678" in settingsFile.readText(Charsets.ISO_8859_1))
        assertFalse("1234-5678" in legacyFile.readText(Charsets.ISO_8859_1))
    }

    @Test
    fun `corrupt files start empty instead of stopping the app`() = runBlocking {
        v18Store()
        listOf(legacyFile, settingsFile, accountFile).forEach { it.writeBytes(byteArrayOf(0x7f, 0x13, 0x00, 0x42, 0x55)) }
        val s = Stores()
        withTimeout(5_000) {
            assertEquals(Settings(), s.repo.settings.first())
            assertNull(s.repo.account.first())
            assertFalse(s.repo.isSetupDone.first())
            s.repo.update { it.copy(theme = ThemeMode.DARK) }
            assertEquals(ThemeMode.DARK, s.repo.settings.first().theme, "and can be written again")
        }
    }

    @Test
    fun `a read that keeps failing gives the defaults and no account, not a crash`() = runBlocking {
        val broken = object : DataStore<Preferences> {
            override val data = flow<Preferences> { throw IOException("unreadable") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) = throw IOException("unreadable")
        }
        val repo = SettingsRepository(broken, broken)
        withTimeout(5_000) {
            assertEquals(Settings(), repo.settings.first())
            assertNull(repo.account.first())
            assertFalse(repo.isSetupDone.first())
            assertNull(repo.apiKey())
        }
    }

    /** A store whose writes throw while [fail] says so, as a full disk would. */
    private class FailingEdits(private val real: DataStore<Preferences>, private val fail: () -> Boolean) : DataStore<Preferences> {
        override val data = real.data
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            if (fail()) throw IOException("disk full")
            return real.updateData(transform)
        }
    }
}
