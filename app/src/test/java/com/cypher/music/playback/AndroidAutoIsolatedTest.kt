package com.cypher.music.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.test.core.app.ApplicationProvider
import com.cypher.music.R
import com.cypher.music.data.room.CypherDatabase
import com.cypher.music.data.room.PlaylistEntity
import com.cypher.music.data.room.PlaylistTrackCrossRef
import com.cypher.music.data.room.RecentlyPlayedEntity
import com.cypher.music.data.room.TrackEntity
import com.cypher.music.data.room.dbRead
import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import com.cypher.music.service.PlaybackService
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Pruebas aisladas de cada función de Android Auto en Cypher (sin dispositivo físico).
 *
 * Ejecuta directamente:
 * - Manifest y descubrimiento (`automotive_app_desc.xml`, `PlaybackService`)
 * - `CypherMediaLibraryCallback` (conexión, raíz, suscripción, navegación, paginación,
 *   búsqueda, resolución de ítems, reproducción y reanudación)
 * - `CypherForwardingPlayer` (controles de transporte, seek, play/pause en modo IFrame)
 * - `IFramePlaybackController` en arranque en frío sin `MainActivity` (headless Android Auto)
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidAutoIsolatedTest {

    private lateinit var context: Context
    private lateinit var db: CypherDatabase
    private lateinit var scope: CoroutineScope
    private var exoPlayer: ExoPlayer? = null
    private var session: MediaLibrarySession? = null

    @Before
    fun setUp() {
        resetCypherDatabaseSingleton()
        context = ApplicationProvider.getApplicationContext()
        scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        db = CypherDatabase.getInstance(context)
        dbRead { db.clearAllTables() }
    }

    @After
    fun tearDown() {
        session?.release()
        session = null
        exoPlayer?.release()
        exoPlayer = null
        if (::scope.isInitialized) scope.cancel()
        if (::db.isInitialized) {
            runCatching { dbRead { db.clearAllTables() } }
            runCatching { db.close() }
        }
        resetCypherDatabaseSingleton()
    }

    private fun resetCypherDatabaseSingleton() {
        runCatching {
            val field = CypherDatabase::class.java.getDeclaredField("INSTANCE")
            field.isAccessible = true
            (field.get(null) as? CypherDatabase)?.close()
            field.set(null, null)
        }
    }

    private fun createAndroidAutoController(): MediaSession.ControllerInfo {
        return MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            "com.google.android.projection.gearhead",
            /* pid = */ 1234,
            /* uid = */ 10123,
            /* libraryVersion = */ 1,
            /* interfaceVersion = */ 1,
            /* trusted = */ true,
            /* connectionHints = */ Bundle.EMPTY,
            /* isMaxCommandsForMediaItemsSupported = */ false
        )
    }

    private fun buildSessionAndCallback(
        onPlayTracks: (Track, List<Track>) -> Unit = { _, _ -> }
    ): Pair<MediaLibrarySession, CypherMediaLibraryCallback> {
        val player = ExoPlayer.Builder(context).build().also { exoPlayer = it }
        val callback = CypherMediaLibraryCallback(
            context = context,
            scope = scope,
            onPlayTracks = onPlayTracks
        )
        val libSession = MediaLibrarySession.Builder(context, player, callback)
            .setId("aa-test-${UUID.randomUUID()}")
            .build()
            .also { session = it }
        return libSession to callback
    }

    private fun seedSampleLibrary() = dbRead {
        db.trackDao().insertTracks(
            listOf(
                TrackEntity(
                    id = "yt_1",
                    title = "Neon Drive",
                    artist = "Synthwave Artist",
                    album = "Night Ride",
                    durationMs = 210_000L,
                    artworkUrl = "https://img.example.com/yt1.jpg",
                    streamUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                    sourceType = "YOUTUBE",
                    isLiked = true,
                    updatedAt = 2000L
                ),
                TrackEntity(
                    id = "yt_2",
                    title = "Midnight City",
                    artist = "M83",
                    album = "Hurry Up",
                    durationMs = 243_000L,
                    artworkUrl = "https://img.example.com/yt2.jpg",
                    streamUrl = "https://www.youtube.com/watch?v=abcdefghijk",
                    sourceType = "YOUTUBE",
                    isLiked = true,
                    updatedAt = 3000L
                ),
                TrackEntity(
                    id = "local_in_room",
                    title = "Local FLAC",
                    artist = "Studio Master",
                    album = "Lossless",
                    durationMs = 180_000L,
                    streamUrl = "content://media/external/audio/media/42",
                    sourceType = "LOCAL",
                    isLiked = false,
                    updatedAt = 1000L
                )
            )
        )
        db.playlistDao().insertPlaylist(
            PlaylistEntity(id = "pl_small", name = "Corta", updatedAt = 100L)
        )
        db.playlistDao().insertPlaylist(
            PlaylistEntity(id = "pl_big", name = "Carretera", coverUri = "https://img.example.com/car.jpg", updatedAt = 200L)
        )
        db.playlistDao().insertCrossRefs(
            listOf(
                PlaylistTrackCrossRef("pl_small", "local_in_room", position = 0, addedAt = 10L),
                PlaylistTrackCrossRef("pl_big", "yt_2", position = 0, addedAt = 11L),
                PlaylistTrackCrossRef("pl_big", "yt_1", position = 1, addedAt = 12L)
            )
        )
        db.recentlyPlayedDao().insertRecentlyPlayed(
            RecentlyPlayedEntity(
                id = "rec_1",
                itemType = "TRACK",
                title = "Neon Drive",
                subtitle = "Synthwave Artist",
                artworkUrl = "https://img.example.com/yt1.jpg",
                streamUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                sourceType = "YOUTUBE",
                extraId = "yt_1",
                timestamp = 5000L
            )
        )
        db.recentlyPlayedDao().insertRecentlyPlayed(
            RecentlyPlayedEntity(
                id = "rec_untracked",
                itemType = "TRACK",
                title = "Only In Recents",
                subtitle = "Radio Artist",
                artworkUrl = "https://img.example.com/rec.jpg",
                streamUrl = "https://www.youtube.com/watch?v=zzz99988877",
                sourceType = "YOUTUBE",
                extraId = "yt_only_recent",
                timestamp = 6000L
            )
        )
    }

    // =========================================================================
    // 1. MANIFEST & DISCOVERY
    // =========================================================================

    @Test
    fun t01_manifest_declares_android_auto_metadata_and_automotive_app_desc() {
        val appInfo = context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.GET_META_DATA
        )
        val metaData = appInfo.metaData
        assertNotNull("Falta meta-data en <application>", metaData)
        val resId = metaData.getInt("com.google.android.gms.car.application", 0)
        assertEquals(
            "com.google.android.gms.car.application debe apuntar a @xml/automotive_app_desc",
            R.xml.automotive_app_desc,
            resId
        )

        val parser = context.resources.getXml(resId)
        var foundMediaUse = false
        var event = parser.eventType
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (event == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "uses") {
                if (parser.getAttributeValue(null, "name") == "media") {
                    foundMediaUse = true
                }
            }
            event = parser.next()
        }
        assertTrue("automotive_app_desc.xml debe declarar <uses name=\"media\" />", foundMediaUse)
    }

    @Test
    fun t02_manifest_declares_playback_service_with_media_browser_and_library_actions() {
        val pm = context.packageManager
        val component = ComponentName(context, PlaybackService::class.java)
        val serviceInfo = pm.getServiceInfo(component, PackageManager.GET_META_DATA)
        assertTrue("PlaybackService debe estar exported=true para Android Auto", serviceInfo.exported)
        assertTrue(
            "PlaybackService debe declarar foregroundServiceType=mediaPlayback",
            (serviceInfo.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) != 0
        )

        val requiredActions = listOf(
            "androidx.media3.session.MediaLibraryService",
            "androidx.media3.session.MediaSessionService",
            "android.media.browse.MediaBrowserService"
        )
        for (action in requiredActions) {
            val resolved = pm.queryIntentServices(Intent(action).setPackage(context.packageName), 0)
            assertTrue(
                "PlaybackService debe responder al intent-filter $action",
                resolved.any { it.serviceInfo.name == PlaybackService::class.java.name }
            )
        }
    }

    // =========================================================================
    // 2. SESSION CONNECTION & COMMANDS
    // =========================================================================

    @Test
    fun t03_onConnect_accepts_android_auto_and_grants_library_and_player_commands() {
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val result = callback.onConnect(libSession, controller)
        assertTrue("onConnect debe aceptar a Android Auto", result.isAccepted)

        val sessionCmds = result.availableSessionCommands
        assertTrue(sessionCmds.contains(SessionCommand.COMMAND_CODE_LIBRARY_GET_LIBRARY_ROOT))
        assertTrue(sessionCmds.contains(SessionCommand.COMMAND_CODE_LIBRARY_SUBSCRIBE))
        assertTrue(sessionCmds.contains(SessionCommand.COMMAND_CODE_LIBRARY_UNSUBSCRIBE))
        assertTrue(sessionCmds.contains(SessionCommand.COMMAND_CODE_LIBRARY_GET_CHILDREN))
        assertTrue(sessionCmds.contains(SessionCommand.COMMAND_CODE_LIBRARY_GET_ITEM))

        val playerCmds = result.availablePlayerCommands
        assertTrue(playerCmds.contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue(playerCmds.contains(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(playerCmds.contains(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertTrue(playerCmds.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
    }

    @Test
    fun t04_search_advertised_in_onConnect_must_actually_work_in_onSearch_and_onGetSearchResult() {
        seedSampleLibrary()
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val conn = callback.onConnect(libSession, controller)
        val advertisesSearch = conn.availableSessionCommands.contains(SessionCommand.COMMAND_CODE_LIBRARY_SEARCH)
        assertTrue("onConnect anuncia COMMAND_CODE_LIBRARY_SEARCH", advertisesSearch)

        val advertisesGetSearchResult = conn.availableSessionCommands.contains(
            SessionCommand.COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT
        )
        assertTrue(
            "Si se anuncia LIBRARY_SEARCH también debe anunciarse COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT",
            advertisesGetSearchResult
        )

        val searchResult = callback.onSearch(libSession, controller, "Neon", null).get(5, TimeUnit.SECONDS)
        assertEquals(
            "onSearch devuelve ERROR_NOT_SUPPORTED (${searchResult.resultCode}) aunque onConnect anuncia soporte de búsqueda",
            LibraryResult.RESULT_SUCCESS,
            searchResult.resultCode
        )

        val itemsResult = callback.onGetSearchResult(libSession, controller, "Neon", 0, 10, null)
            .get(5, TimeUnit.SECONDS)
        assertEquals(LibraryResult.RESULT_SUCCESS, itemsResult.resultCode)
        assertTrue("La búsqueda de 'Neon' debería devolver resultados", itemsResult.value?.isNotEmpty() == true)
    }

    // =========================================================================
    // 3. LIBRARY ROOT & SUBSCRIPTIONS
    // =========================================================================

    @Test
    fun t05_onGetLibraryRoot_returns_browsable_root_with_content_style_hints() {
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val result = callback.onGetLibraryRoot(libSession, controller, null).get(5, TimeUnit.SECONDS)
        assertEquals(LibraryResult.RESULT_SUCCESS, result.resultCode)
        val root = result.value
        assertNotNull(root)
        assertEquals("root", root!!.mediaId)
        assertEquals("Cypher", root.mediaMetadata.title.toString())
        assertEquals(true, root.mediaMetadata.isBrowsable)
        assertEquals(false, root.mediaMetadata.isPlayable)

        val extras = result.params?.extras
        assertNotNull(extras)
        assertTrue(extras!!.getBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", false))
        assertEquals(1, extras.getInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", -1))
        assertEquals(1, extras.getInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", -1))
    }

    @Test
    fun t06_onSubscribe_and_onUnsubscribe_succeed() {
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val sub = callback.onSubscribe(libSession, controller, "root", null).get(5, TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(LibraryResult.RESULT_SUCCESS, sub.resultCode)

        val unsub = callback.onUnsubscribe(libSession, controller, "root").get(5, TimeUnit.SECONDS)
        assertEquals(LibraryResult.RESULT_SUCCESS, unsub.resultCode)
    }

    // =========================================================================
    // 4. BROWSING CATEGORIES & PAGINATION
    // =========================================================================

    @Test
    fun t07_onGetChildren_root_returns_four_browsable_categories() {
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val res = callback.onGetChildren(libSession, controller, "root", 0, 20, null).get(5, TimeUnit.SECONDS)
        assertEquals(LibraryResult.RESULT_SUCCESS, res.resultCode)
        val items = res.value!!
        assertEquals(listOf("cat_playlists", "cat_favorites", "cat_local", "cat_recents"), items.map { it.mediaId })
        assertTrue(items.all { it.mediaMetadata.isBrowsable == true && it.mediaMetadata.isPlayable == false })
    }

    @Test
    fun t08_onGetChildren_playlists_returns_sorted_by_track_count_descending() {
        seedSampleLibrary()
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val res = callback.onGetChildren(libSession, controller, "cat_playlists", 0, 20, null).get(5, TimeUnit.SECONDS)
        val items = res.value!!
        assertEquals(listOf("pl_pl_big", "pl_pl_small"), items.map { it.mediaId })
        assertEquals("Carretera", items[0].mediaMetadata.title.toString())
        assertEquals("2 canciones", items[0].mediaMetadata.subtitle.toString())
        assertEquals(Uri.parse("https://img.example.com/car.jpg"), items[0].mediaMetadata.artworkUri)
    }

    @Test
    fun t09_onGetChildren_playlist_tracks_preserves_order_and_marks_playable() {
        seedSampleLibrary()
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val res = callback.onGetChildren(libSession, controller, "pl_pl_big", 0, 20, null).get(5, TimeUnit.SECONDS)
        val items = res.value!!
        assertEquals(listOf("yt_2", "yt_1"), items.map { it.mediaId })
        assertTrue(items.all { it.mediaMetadata.isPlayable == true && it.mediaMetadata.isBrowsable == false })
    }

    @Test
    fun t10_onGetChildren_favorites_returns_only_liked_tracks() {
        seedSampleLibrary()
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val res = callback.onGetChildren(libSession, controller, "cat_favorites", 0, 20, null).get(5, TimeUnit.SECONDS)
        val items = res.value!!
        assertEquals(listOf("yt_2", "yt_1"), items.map { it.mediaId })
    }

    @Test
    fun t11_onGetChildren_recents_returns_both_room_and_untracked_recents() {
        seedSampleLibrary()
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val res = callback.onGetChildren(libSession, controller, "cat_recents", 0, 20, null).get(5, TimeUnit.SECONDS)
        val items = res.value!!
        assertEquals(listOf("yt_only_recent", "yt_1"), items.map { it.mediaId })
        assertEquals("Only In Recents", items[0].mediaMetadata.title.toString())
    }

    @Test
    fun t12_onGetChildren_empty_section_returns_non_playable_placeholder() {
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val res = callback.onGetChildren(libSession, controller, "cat_favorites", 0, 20, null).get(5, TimeUnit.SECONDS)
        val items = res.value!!
        assertEquals(1, items.size)
        assertEquals("empty_cat_favorites", items[0].mediaId)
        assertEquals(false, items[0].mediaMetadata.isPlayable)
        assertEquals(false, items[0].mediaMetadata.isBrowsable)
    }

    @Test
    fun t13_onGetChildren_pagination_slices_properly_and_guards_int_overflow() {
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val page0 = callback.onGetChildren(libSession, controller, "root", 0, 2, null).get(5, TimeUnit.SECONDS).value!!
        val page1 = callback.onGetChildren(libSession, controller, "root", 1, 2, null).get(5, TimeUnit.SECONDS).value!!
        val page2 = callback.onGetChildren(libSession, controller, "root", 2, 2, null).get(5, TimeUnit.SECONDS).value!!

        assertEquals(listOf("cat_playlists", "cat_favorites"), page0.map { it.mediaId })
        assertEquals(listOf("cat_local", "cat_recents"), page1.map { it.mediaId })
        assertTrue(page2.isEmpty())

        // Overflow check: page=1, pageSize=Int.MAX_VALUE - 1 -> 1 * (MAX-1) stays positive,
        // page=2, pageSize=Int.MAX_VALUE - 1 -> overflows Int to negative!
        val overflowPage = callback.onGetChildren(libSession, controller, "root", 2, Int.MAX_VALUE - 1, null)
            .get(5, TimeUnit.SECONDS).value!!
        assertTrue(
            "Un overflow en page * pageSize devolvió ${overflowPage.size} ítems en lugar de lista vacía",
            overflowPage.isEmpty()
        )
    }

    // =========================================================================
    // 5. ITEM LOOKUP (onGetItem)
    // =========================================================================

    @Test
    fun t14_onGetItem_resolves_root_category_playlist_and_room_track() {
        seedSampleLibrary()
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        assertEquals("Cypher", callback.onGetItem(libSession, controller, "root").get().value!!.mediaMetadata.title.toString())
        assertEquals("Carretera", callback.onGetItem(libSession, controller, "pl_pl_big").get().value!!.mediaMetadata.title.toString())
        assertEquals("Neon Drive", callback.onGetItem(libSession, controller, "yt_1").get().value!!.mediaMetadata.title.toString())
    }

    // =========================================================================
    // 6. PLAYBACK TRIGGERING (onAddMediaItems & onPlaybackResumption)
    // =========================================================================

    @Test
    fun t15_onAddMediaItems_room_track_triggers_onPlayTracks_with_playlist_queue() {
        seedSampleLibrary()
        var playedTrack: Track? = null
        var playedQueue: List<Track> = emptyList()
        val (libSession, callback) = buildSessionAndCallback { track, queue ->
            playedTrack = track
            playedQueue = queue
        }
        val controller = createAndroidAutoController()

        val request = mutableListOf(MediaItem.Builder().setMediaId("yt_1").build())
        callback.onAddMediaItems(libSession, controller, request).get(5, TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()

        assertNotNull("onPlayTracks debe ejecutarse para una pista existente en Room", playedTrack)
        assertEquals("yt_1", playedTrack!!.id)
        assertEquals(listOf("yt_2", "yt_1"), playedQueue.map { it.id })
    }

    @Test
    fun t16_onAddMediaItems_youtube_track_must_not_pass_unplayable_cypher_uri_to_exoplayer() {
        seedSampleLibrary()
        // Track de YouTube sin streamUrl http (ej. solo videoId como suele guardarse en Room)
        dbRead {
            db.trackDao().insertTrack(
                TrackEntity(
                    id = "dQw4w9WgXcQ",
                    title = "YouTube Track No HTTP",
                    artist = "Artist",
                    album = "Album",
                    durationMs = 200_000L,
                    streamUrl = "dQw4w9WgXcQ",
                    sourceType = "YOUTUBE",
                    isLiked = true
                )
            )
        }
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val returned = callback.onAddMediaItems(
            libSession,
            controller,
            mutableListOf(MediaItem.Builder().setMediaId("dQw4w9WgXcQ").build())
        ).get(5, TimeUnit.SECONDS)

        val uri = returned.first().localConfiguration?.uri
        assertNotEquals(
            "Media3 pasará esta URI directamente a ExoPlayer.setMediaItems(); el esquema ficticio cypher:// provoca error de reproducción en ExoPlayer",
            "cypher",
            uri?.scheme
        )
    }

    @Test
    fun t17_onAddMediaItems_playlist_id_starts_playlist_from_first_track() {
        seedSampleLibrary()
        var playedTrack: Track? = null
        var playedQueue: List<Track> = emptyList()
        val (libSession, callback) = buildSessionAndCallback { track, queue ->
            playedTrack = track
            playedQueue = queue
        }
        val controller = createAndroidAutoController()

        callback.onAddMediaItems(
            libSession,
            controller,
            mutableListOf(MediaItem.Builder().setMediaId("pl_pl_big").build())
        ).get(5, TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(playedTrack)
        assertEquals("yt_2", playedTrack!!.id)
        assertEquals(2, playedQueue.size)
    }

    @Test
    fun t18_onAddMediaItems_recent_track_not_in_trackDao_must_trigger_onPlayTracks() {
        seedSampleLibrary()
        var playedTrack: Track? = null
        val (libSession, callback) = buildSessionAndCallback { track, _ ->
            playedTrack = track
        }
        val controller = createAndroidAutoController()

        // 'yt_only_recent' aparece en onGetChildren("cat_recents"), así que Android Auto lo enviará al pulsarlo
        callback.onAddMediaItems(
            libSession,
            controller,
            mutableListOf(MediaItem.Builder().setMediaId("yt_only_recent").build())
        ).get(5, TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(
            "Al pulsar una pista de 'Escuchadas Recientemente' que no está en tabla tracks, onPlayTracks NUNCA se llama",
            playedTrack
        )
    }

    @Test
    fun t19_onAddMediaItems_local_track_not_in_room_must_trigger_onPlayTracks() {
        var playedTrack: Track? = null
        val (libSession, callback) = buildSessionAndCallback { track, _ ->
            playedTrack = track
        }
        val controller = createAndroidAutoController()

        // Android Auto solo reenvía mediaId (strippea localConfiguration.uri por seguridad en Media3)
        callback.onAddMediaItems(
            libSession,
            controller,
            mutableListOf(MediaItem.Builder().setMediaId("local_99999").build())
        ).get(5, TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(
            "Al pulsar una pista de 'Música en el Dispositivo' (local_99999) que no está en Room, onPlayTracks NUNCA se llama",
            playedTrack
        )
    }

    @Test
    fun t20_onPlaybackResumption_must_be_supported_for_android_auto_quick_resume() {
        seedSampleLibrary()
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        var failedWithUnsupported = false
        try {
            val result = callback.onPlaybackResumption(libSession, controller).get(5, TimeUnit.SECONDS)
            assertTrue("onPlaybackResumption debería devolver al menos un MediaItem", result.mediaItems.isNotEmpty())
        } catch (e: Exception) {
            if (e.cause is UnsupportedOperationException || e is UnsupportedOperationException) {
                failedWithUnsupported = true
            } else {
                throw e
            }
        }
        assertFalse(
            "onPlaybackResumption lanzó UnsupportedOperationException: Android Auto no puede reanudar la reproducción al subir al coche",
            failedWithUnsupported
        )
    }

    // =========================================================================
    // 7. FORWARDING PLAYER (TRANSPORT CONTROLS IN IFRAME MODE)
    // =========================================================================

    @Test
    fun t21_forwardingPlayer_basic_transport_and_state_in_iframe_mode() {
        val player = ExoPlayer.Builder(context).build().also { exoPlayer = it }
        val sampleTrack = Track(
            id = "yt_1",
            title = "Neon Drive",
            artist = "Synthwave",
            album = "Night",
            durationMs = 200_000L,
            streamUrl = "dQw4w9WgXcQ",
            sourceType = AudioSourceType.YOUTUBE
        )
        var currentState = PlayerState(
            currentTrack = sampleTrack,
            isPlaying = true,
            isBuffering = false,
            currentPositionMs = 50_000L,
            durationMs = 200_000L
        )
        var seekFraction = -1f
        var nextCount = 0
        var prevCount = 0
        var toggleCount = 0

        val forwarding = CypherForwardingPlayer(
            exoPlayer = player,
            getState = { currentState },
            isExoOwningAudio = { false },
            getPlaybackPositionMs = { currentState.currentPositionMs },
            hasPendingRestore = { false },
            onSeekToFraction = { seekFraction = it },
            onPlayNext = { nextCount++ },
            onPlayPrevious = { prevCount++ },
            onTogglePlayPause = {
                toggleCount++
                currentState = currentState.copy(isPlaying = !currentState.isPlaying)
            }
        )

        assertEquals(200_000L, forwarding.duration)
        assertEquals(50_000L, forwarding.currentPosition)
        assertTrue(forwarding.isPlaying)
        assertEquals(Player.STATE_READY, forwarding.playbackState)

        forwarding.seekTo(100_000L)
        assertEquals(0.5f, seekFraction, 0.001f)

        forwarding.seekToNext()
        forwarding.seekToPrevious()
        assertEquals(1, nextCount)
        assertEquals(1, prevCount)

        forwarding.pause()
        assertEquals(1, toggleCount)
        assertFalse(forwarding.isPlaying)

        forwarding.play()
        assertEquals(2, toggleCount)
        assertTrue(forwarding.isPlaying)
    }

    @Test
    fun t22_forwardingPlayer_setPlayWhenReady_and_twoArg_seekTo_must_route_to_iframe_callbacks() {
        val player = ExoPlayer.Builder(context).build().also { exoPlayer = it }
        val sampleTrack = Track(
            id = "yt_1",
            title = "Neon Drive",
            artist = "Synthwave",
            album = "Night",
            durationMs = 200_000L,
            streamUrl = "dQw4w9WgXcQ",
            sourceType = AudioSourceType.YOUTUBE
        )
        var currentState = PlayerState(
            currentTrack = sampleTrack,
            isPlaying = true,
            isBuffering = false,
            currentPositionMs = 20_000L,
            durationMs = 200_000L
        )
        var seekFraction = -1f
        var toggleCount = 0

        val forwarding = CypherForwardingPlayer(
            exoPlayer = player,
            getState = { currentState },
            isExoOwningAudio = { false },
            getPlaybackPositionMs = { currentState.currentPositionMs },
            hasPendingRestore = { false },
            onSeekToFraction = { seekFraction = it },
            onPlayNext = {},
            onPlayPrevious = {},
            onTogglePlayPause = {
                toggleCount++
                currentState = currentState.copy(isPlaying = !currentState.isPlaying)
            }
        )

        // Media3 MediaSession puede invocar setPlayWhenReady(false) y seekTo(index, positionMs)
        forwarding.setPlayWhenReady(false)
        forwarding.seekTo(0, 100_000L)

        assertEquals(
            "setPlayWhenReady(false) en modo IFrame no está sobrescrito y se escapa a ExoPlayer sin pausar el IFrame",
            1,
            toggleCount
        )
        assertEquals(
            "seekTo(mediaItemIndex, positionMs) en modo IFrame no está sobrescrito y no mueve el IFrame",
            0.5f,
            seekFraction,
            0.001f
        )
    }

    @Test
    fun t23_forwardingPlayer_pending_restore_resumes_on_play() {
        val player = ExoPlayer.Builder(context).build().also { exoPlayer = it }
        var toggleCount = 0
        val forwarding = CypherForwardingPlayer(
            exoPlayer = player,
            getState = { PlayerState() },
            isExoOwningAudio = { false },
            getPlaybackPositionMs = { 0L },
            hasPendingRestore = { true },
            onSeekToFraction = {},
            onPlayNext = {},
            onPlayPrevious = {},
            onTogglePlayPause = { toggleCount++ }
        )

        forwarding.play()
        assertEquals(1, toggleCount)
    }

    // =========================================================================
    // 8. HEADLESS COLD START (ANDROID AUTO SIN MAINACTIVITY / WEBVIEW)
    // =========================================================================

    @Test
    fun t24_iframeController_without_attached_webview_cannot_start_or_fallback() {
        val ytTrack = Track(
            id = "yt_1",
            title = "Neon Drive",
            artist = "Synthwave",
            album = "Night",
            durationMs = 200_000L,
            streamUrl = "dQw4w9WgXcQ",
            sourceType = AudioSourceType.YOUTUBE
        )
        var started = false
        var fellBackToExo = false
        val controller = IFramePlaybackController(
            getCurrentTrack = { ytTrack },
            getState = { PlayerState(currentTrack = ytTrack) },
            isExoOwningAudio = { false },
            getLastSeekTimestamp = { 0L },
            getMasterVolume = { 1f },
            onPlayingStarted = { started = true },
            onPaused = {},
            onBuffering = {},
            onVideoCued = {},
            onEnded = {},
            onPositionSeconds = {},
            onDurationSeconds = {},
            onErrorFallbackToExo = { _, _, _ -> fellBackToExo = true },
            onLoadFailed = { _, _ -> }
        )

        // Simula Android Auto arrancando PlaybackService en segundo plano sin MainActivity abierta
        controller.loadVideo("dQw4w9WgXcQ", 0L)

        assertTrue(
            "Sin WebView adjunto (arranque en frío desde Android Auto), IFramePlaybackController no arranca ni dispara fallback a ExoPlayer",
            started || fellBackToExo
        )
    }

    @Test
    fun t25_forwardingPlayer_exposes_full_queue_timeline_and_jumps_on_seekTo() {
        val player = ExoPlayer.Builder(context).build().also { exoPlayer = it }
        val q = listOf(
            Track(id = "t1", title = "Uno", artist = "A", album = "Al", durationMs = 120_000L, streamUrl = "u1", sourceType = AudioSourceType.YOUTUBE),
            Track(id = "t2", title = "Dos", artist = "B", album = "Al", durationMs = 150_000L, streamUrl = "u2", sourceType = AudioSourceType.YOUTUBE),
            Track(id = "t3", title = "Tres", artist = "C", album = "Al", durationMs = 180_000L, streamUrl = "u3", sourceType = AudioSourceType.YOUTUBE)
        )
        var jumpedTo = -1
        val forwarding = CypherForwardingPlayer(
            exoPlayer = player,
            getState = { PlayerState(currentTrack = q[0], queue = q, queueIndex = 0, isPlaying = true, durationMs = 120_000L) },
            isExoOwningAudio = { false },
            getPlaybackPositionMs = { 10_000L },
            hasPendingRestore = { false },
            onSeekToFraction = {},
            onPlayNext = {},
            onPlayPrevious = {},
            onTogglePlayPause = {},
            onJumpToQueueIndex = { jumpedTo = it }
        )

        assertEquals(3, forwarding.mediaItemCount)
        assertEquals(3, forwarding.currentTimeline.windowCount)
        assertEquals("t2", forwarding.getMediaItemAt(1).mediaId)
        assertTrue(forwarding.hasNextMediaItem())
        assertFalse(forwarding.hasPreviousMediaItem())

        forwarding.seekTo(2, 0L)
        assertEquals(2, jumpedTo)
    }

    @Test
    fun t26_custom_favorite_action_button_toggles_favorite() {
        var liked = false
        val player = ExoPlayer.Builder(context).build().also { exoPlayer = it }
        val callback = CypherMediaLibraryCallback(
            context = context,
            scope = scope,
            onPlayTracks = { _, _ -> },
            isCurrentTrackFavorite = { liked },
            onToggleFavoriteCurrent = { liked = !liked; liked }
        )
        val libSession = MediaLibrarySession.Builder(context, player, callback)
            .setId("aa-fav-${UUID.randomUUID()}")
            .build()
            .also { session = it }
        val controller = createAndroidAutoController()

        val conn = callback.onConnect(libSession, controller)
        assertTrue(conn.availableSessionCommands.contains(SessionCommand(CypherMediaLibraryCallback.CUSTOM_ACTION_TOGGLE_FAVORITE, Bundle.EMPTY)))

        val res = callback.onCustomCommand(
            libSession,
            controller,
            SessionCommand(CypherMediaLibraryCallback.CUSTOM_ACTION_TOGGLE_FAVORITE, Bundle.EMPTY),
            Bundle.EMPTY
        ).get(5, TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(androidx.media3.session.SessionResult.RESULT_SUCCESS, res.resultCode)
        assertTrue("El comando personalizado debe alternar el estado de favorito", liked)
    }

    @Test
    fun t27_search_is_accent_insensitive() {
        dbRead {
            db.trackDao().insertTrack(
                TrackEntity(
                    id = "accent_1",
                    title = "Música Electrónica",
                    artist = "José Núñez",
                    album = "Éxitos",
                    durationMs = 190_000L,
                    streamUrl = "https://www.youtube.com/watch?v=accent12345",
                    sourceType = "YOUTUBE",
                    isLiked = true
                )
            )
        }
        val (libSession, callback) = buildSessionAndCallback()
        val controller = createAndroidAutoController()

        val items = callback.onGetSearchResult(libSession, controller, "musica", 0, 10, null)
            .get(5, TimeUnit.SECONDS).value!!
        assertTrue("La búsqueda sin tildes ('musica') debe encontrar 'Música Electrónica'", items.any { it.mediaId == "accent_1" })
    }

    @Test
    fun t28_mediaLibrarySession_with_restored_queue_at_nonzero_index_does_not_crash() {
        val player = ExoPlayer.Builder(context).build().also { exoPlayer = it }
        val q = listOf(
            Track(id = "t1", title = "Uno", artist = "A", album = "Al", durationMs = 120_000L, streamUrl = "u1", sourceType = AudioSourceType.YOUTUBE),
            Track(id = "t2", title = "Dos", artist = "B", album = "Al", durationMs = 150_000L, streamUrl = "u2", sourceType = AudioSourceType.YOUTUBE),
            Track(id = "t3", title = "Tres", artist = "C", album = "Al", durationMs = 180_000L, streamUrl = "u3", sourceType = AudioSourceType.YOUTUBE)
        )
        val forwarding = CypherForwardingPlayer(
            exoPlayer = player,
            getState = { PlayerState(currentTrack = q[2], queue = q, queueIndex = 2, isPlaying = false, durationMs = 180_000L) },
            isExoOwningAudio = { false },
            getPlaybackPositionMs = { 15_000L },
            hasPendingRestore = { true },
            onSeekToFraction = {},
            onPlayNext = {},
            onPlayPrevious = {},
            onTogglePlayPause = {}
        )
        val callback = CypherMediaLibraryCallback(context = context, scope = scope, onPlayTracks = { _, _ -> })
        val libSession = MediaLibrarySession.Builder(context, forwarding, callback)
            .setId("aa-restored-${UUID.randomUUID()}")
            .build()
            .also { session = it }

        assertEquals(2, forwarding.currentMediaItemIndex)
        assertEquals(2, forwarding.currentPeriodIndex)
        assertEquals("t3", forwarding.currentMediaItem?.mediaId)
        assertNotNull(libSession.player)
    }
}
