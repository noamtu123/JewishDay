// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.reader

import android.content.Context
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.noamtu.jewishday.core.model.OfflineLearningTrack
import com.noamtu.jewishday.core.reader.TextLibrary
import com.noamtu.jewishday.core.reader.TextStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** The bundled texts, read from the APK's assets (tools/learning-texts writes them). */
class AssetTextStore @Inject constructor(@ApplicationContext private val context: Context) : TextStore {
    override fun read(path: String): String? = try {
        context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (_: FileNotFoundException) {
        null
    }

    // A book's blocks are stored uncompressed in the APK (noCompress), so one block is read where it lies.
    override fun bytes(path: String, offset: Long, length: Int): ByteArray? = try {
        context.assets.openFd(path).use { file ->
            FileInputStream(file.fileDescriptor).channel.use { channel ->
                val buffer = ByteBuffer.allocate(length)
                var at = file.startOffset + offset
                while (buffer.hasRemaining()) {
                    val read = channel.read(buffer, at)
                    if (read < 0) throw IOException("$path ends before ${offset + length}")
                    at += read
                }
                buffer.array()
            }
        }
    } catch (_: FileNotFoundException) {
        null
    }
}

/**
 * How much room the reader leaves between lines ([lineHeight], in ems of the text) and between one verse of Nach
 * ([verseGap]) or one paragraph ([paragraphGap]) and the next. The same in the commentary sheet.
 */
enum class LineSpacing(val lineHeight: Float, val verseGap: Dp, val paragraphGap: Dp) {
    Compact(1.45f, 2.dp, 8.dp),
    Normal(1.6f, 5.dp, 12.dp),
    Airy(1.85f, 10.dp, 18.dp),
}

/** Where the reader was left in one day's portion: the first item showing, and how far into it. */
data class ReaderScroll(val date: LocalDate, val item: Int, val offset: Int)

/** The reader's remembered choices, and where each track's portion was left. */
interface ReaderPreferences {
    var textScale: Float
    var showPoints: Boolean
    var lineSpacing: LineSpacing
    fun scroll(track: OfflineLearningTrack): ReaderScroll?
    fun saveScroll(track: OfflineLearningTrack, scroll: ReaderScroll)
}

// Plain SharedPreferences: these are this phone's reading habits, not settings worth a backup.
@Singleton
class SharedPreferencesReaderPreferences @Inject constructor(
    @ApplicationContext context: Context,
) : ReaderPreferences {
    private val preferences = context.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)

    override var textScale: Float
        get() = preferences.getFloat(TextScaleKey, 1f).coerceIn(MinTextScale, MaxTextScale)
        set(value) = preferences.edit { putFloat(TextScaleKey, value.coerceIn(MinTextScale, MaxTextScale)) }

    override var showPoints: Boolean
        get() = preferences.getBoolean(ShowPointsKey, true)
        set(value) = preferences.edit { putBoolean(ShowPointsKey, value) }

    override var lineSpacing: LineSpacing
        get() = LineSpacing.entries.firstOrNull { it.name == preferences.getString(LineSpacingKey, null) } ?: LineSpacing.Normal
        set(value) = preferences.edit { putString(LineSpacingKey, value.name) }

    // One remembered place per track: "date|item|offset". Another day's portion starts at the top.
    override fun scroll(track: OfflineLearningTrack): ReaderScroll? {
        val stored = preferences.getString(scrollKey(track), null)?.split('|') ?: return null
        if (stored.size != 3) return null
        val date = runCatching { LocalDate.parse(stored[0]) }.getOrNull() ?: return null
        return ReaderScroll(date, stored[1].toIntOrNull() ?: return null, stored[2].toIntOrNull() ?: return null)
    }

    override fun saveScroll(track: OfflineLearningTrack, scroll: ReaderScroll) =
        preferences.edit { putString(scrollKey(track), "${scroll.date}|${scroll.item}|${scroll.offset}") }

    private fun scrollKey(track: OfflineLearningTrack) = "scroll_${track.type.storageValue}"

    private companion object {
        const val PreferencesName = "reader"
        const val TextScaleKey = "text_scale"
        const val ShowPointsKey = "show_points"
        const val LineSpacingKey = "line_spacing"
    }
}

const val MinTextScale = 0.7f
const val MaxTextScale = 2.2f

@Module
@InstallIn(SingletonComponent::class)
abstract class ReaderModule {
    @Binds
    @Singleton
    abstract fun bindReaderPreferences(preferences: SharedPreferencesReaderPreferences): ReaderPreferences

    @Binds
    abstract fun bindTextStore(store: AssetTextStore): TextStore

    companion object {
        @Provides
        @Singleton
        fun provideTextLibrary(store: TextStore): TextLibrary = TextLibrary(store)
    }
}
