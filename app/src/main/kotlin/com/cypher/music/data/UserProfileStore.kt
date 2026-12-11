package com.cypher.music.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * Persistence for the single local Cypher profile.
 *
 * Uses SharedPreferences (same lightweight approach as [ThemePreferencesManager])
 * so no new dependency or database migration is needed. The exposed [StateFlow]
 * makes the saved name and avatar propagate to every screen immediately.
 */
class UserProfileStore(context: Context) {

    companion object {
        private const val PREFS_NAME = "cypher_user_prefs"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_USERNAME = "username"
        private const val KEY_AVATAR_COLOR = "avatar_color"
        private const val KEY_AVATAR_URI = "avatar_uri"
        private const val AVATARS_DIR = "profile_avatars"
        private const val MIN_AVATAR_BYTES = 512L
        private const val DEFAULT_AVATAR_COLOR = 0xFF9D7BB0L // Cypher Lavender
    }

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _user = MutableStateFlow(loadUser())
    val user: StateFlow<User> = _user.asStateFlow()

    /** True until the user has saved a name for the first time. */
    val needsOnboarding: Boolean
        get() = _user.value.displayName.isBlank()

    fun updateDisplayName(rawName: String) {
        val name = rawName.trim()
        if (name.isEmpty()) return

        val updated = _user.value.copy(
            username = slugify(name),
            displayName = name
        )
        prefs.edit()
            .putString(KEY_DISPLAY_NAME, updated.displayName)
            .putString(KEY_USERNAME, updated.username)
            .putLong(KEY_AVATAR_COLOR, updated.avatarColor)
            .apply()
        _user.value = updated
    }

    suspend fun saveAvatarFromUri(source: Uri?): String? = withContext(Dispatchers.IO) {
        if (source == null) {
            clearAvatar()
            return@withContext null
        }
        val dir = File(appContext.filesDir, AVATARS_DIR).apply { mkdirs() }
        val target = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
        val savedUri = try {
            appContext.contentResolver.openInputStream(source)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext null
            if (target.length() < MIN_AVATAR_BYTES) {
                target.delete()
                return@withContext null
            }
            Uri.fromFile(target).toString()
        } catch (e: Exception) {
            Log.e("UserProfileStore", "Could not save profile avatar", e)
            target.delete()
            return@withContext null
        }

        val keepPath = target.absolutePath
        dir.listFiles()?.forEach { candidate ->
            if (candidate.absolutePath != keepPath) {
                runCatching { candidate.delete() }
            }
        }
        prefs.edit().putString(KEY_AVATAR_URI, savedUri).apply()
        _user.value = _user.value.copy(avatarUri = savedUri)
        savedUri
    }

    fun clearAvatar() {
        val dir = File(appContext.filesDir, AVATARS_DIR)
        if (dir.isDirectory) {
            dir.listFiles()?.forEach { runCatching { it.delete() } }
        }
        prefs.edit().remove(KEY_AVATAR_URI).apply()
        _user.value = _user.value.copy(avatarUri = null)
    }

    private fun loadUser(): User {
        val displayName = prefs.getString(KEY_DISPLAY_NAME, "").orEmpty().trim()
        val storedUsername = prefs.getString(KEY_USERNAME, null)
        val storedAvatar = prefs.getString(KEY_AVATAR_URI, null)?.takeIf { uri ->
            uri.isNotBlank() && (!uri.startsWith("file://") ||
                runCatching { Uri.parse(uri).path?.let { File(it).exists() } == true }.getOrDefault(false))
        }
        return User(
            username = storedUsername?.takeIf { it.isNotBlank() }
                ?: if (displayName.isBlank()) "personal" else slugify(displayName),
            displayName = displayName,
            avatarColor = prefs.getLong(KEY_AVATAR_COLOR, DEFAULT_AVATAR_COLOR),
            avatarUri = storedAvatar
        )
    }

    private fun slugify(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifEmpty { "personal" }
}
