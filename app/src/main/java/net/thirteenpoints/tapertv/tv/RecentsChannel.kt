package net.thirteenpoints.tapertv.tv

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import android.util.Log
import androidx.tvprovider.media.tv.Channel
import androidx.tvprovider.media.tv.ChannelLogoUtils
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import net.thirteenpoints.tapertv.MainActivity
import net.thirteenpoints.tapertv.R
import net.thirteenpoints.tapertv.data.Recording
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * TaperTV's "Recently Played" row for the TV's home screen: a card per show you've played,
 * newest first, each with its tape-label picture. Picking a card opens that show in the app.
 *
 * Launchers that show app channels (Projectivy, the stock Android TV home) read the row from
 * the system's TV provider. In Projectivy it is switched on under Edit channels.
 */
object RecentsChannel {
    private const val TAG = "RecentsChannel"
    private const val CARDS = 15

    private val worker = Executors.newSingleThreadExecutor()
    private val queued = AtomicReference<List<Recording>?>(null)

    /** Rebuilds the row from [shows], newest first. Cheap to call often: the work happens off the main thread. */
    fun sync(context: Context, shows: List<Recording>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val app = context.applicationContext
        // If a rebuild is already waiting, it picks up this newer list instead of running twice.
        if (queued.getAndSet(shows.take(CARDS)) != null) return
        worker.execute {
            val list = queued.getAndSet(null) ?: return@execute
            try {
                write(app, list)
            } catch (e: Exception) {
                // No TV provider on this device, or the launcher said no. The app works the same without the row.
                Log.w(TAG, "Couldn't update the home screen row", e)
            }
        }
    }

    private fun write(context: Context, shows: List<Recording>) {
        val resolver = context.contentResolver
        val channelId = channel(context)
        val prefs = context.getSharedPreferences("home_row", Context.MODE_PRIVATE)

        val existing = mutableListOf<Long>()
        resolver.query(
            TvContractCompat.buildPreviewProgramsUriForChannel(channelId),
            arrayOf(BaseColumns._ID), null, null, null,
        )?.use { cur -> while (cur.moveToNext()) existing += cur.getLong(0) }

        // Same shows as last time, drawn the same way, all still on the row: nothing to do.
        val signature = channelId.toString() + "|" + Art.STYLE + "|" + shows.joinToString("|") { it.id }
        if (prefs.getString("signature", null) == signature && existing.size == shows.size) return

        // Otherwise start the row over: drop the old cards, then add the shows newest first.
        existing.forEach { resolver.delete(TvContractCompat.buildPreviewProgramUri(it), null, null) }
        shows.forEachIndexed { i, rec ->
            val title = listOf(rec.artist, Art.prettyDate(rec.date)).filter { it.isNotBlank() }
                .joinToString(" · ").ifBlank { rec.title }
            val open = MainActivity.showIntent(context, rec.id).toUri(Intent.URI_INTENT_SCHEME)
            val card = PreviewProgram.Builder()
                .setChannelId(channelId)
                .setType(TvContractCompat.PreviewPrograms.TYPE_ALBUM)
                .setTitle(title)
                .setDescription(rec.place)
                // 3:2 shows the whole cassette at its true shape.
                .setPosterArtUri(Art.uri(context, rec, wide = true))
                .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_3_2)
                .setIntentUri(Uri.parse(open))
                .setInternalProviderId(rec.id)
                .setWeight(shows.size - i)
                .build()
            resolver.insert(TvContractCompat.PreviewPrograms.CONTENT_URI, card.toContentValues())
        }
        prefs.edit().putString("signature", signature).apply()
    }

    /** The row itself, made the first time. An app only ever sees its own rows here, and this app makes one. */
    private fun channel(context: Context): Long {
        val resolver = context.contentResolver
        val mine = mutableListOf<Long>()
        resolver.query(TvContractCompat.Channels.CONTENT_URI, arrayOf(BaseColumns._ID), null, null, null)
            ?.use { cur -> while (cur.moveToNext()) mine += cur.getLong(0) }
        mine.drop(1).forEach { resolver.delete(TvContractCompat.buildChannelUri(it), null, null) }
        mine.firstOrNull()?.let { return it }

        val open = MainActivity.recentsIntent(context).toUri(Intent.URI_INTENT_SCHEME)
        val row = Channel.Builder()
            .setType(TvContractCompat.Channels.TYPE_PREVIEW)
            .setDisplayName("TaperTV · Recently Played")
            .setDescription("Shows you've played in TaperTV, newest first")
            .setAppLinkIntentUri(Uri.parse(open))
            .build()
        val uri = resolver.insert(TvContractCompat.Channels.CONTENT_URI, row.toContentValues())
            ?: throw IllegalStateException("The TV provider didn't take the row")
        val id = ContentUris.parseId(uri)
        BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
            ?.let { ChannelLogoUtils.storeChannelLogo(context, id, it) }
        // An app's first row is its default row, which home screens show without asking.
        runCatching { TvContractCompat.requestChannelBrowsable(context, id) }
        return id
    }
}
