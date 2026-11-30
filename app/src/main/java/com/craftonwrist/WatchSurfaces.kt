package com.craftonwrist

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.LocalDate

internal fun screenIntent(context: Context, screen: String): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        data = Uri.Builder().scheme("craftwrist").authority("screen").appendPath(screen).build()
        putExtra("screen", screen)
    }
    return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

internal fun updateWatchSurfaces(context: Context) {
    for (service in listOf(PriorityTile::class.java, DeadlineTile::class.java, OverviewTile::class.java)) {
        runCatching { TileService.getUpdater(context).requestUpdate(service) }
    }
    for (service in listOf(PendingComplication::class.java, PriorityComplication::class.java, DeadlineComplication::class.java)) {
        runCatching { ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, service)).requestUpdateAll() }
    }
}

enum class SurfaceKind(val title: String, val screen: String, val accent: Int) {
    PRIORITY("Priority", "priority", 0xFFA49BFF.toInt()),
    DEADLINE("Upcoming", "deadlines", 0xFFFF7895.toInt()),
    OVERVIEW("Craft overview", "home", 0xFF71DEB5.toInt()),
}

abstract class CraftTile(private val kind: SurfaceKind) : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { completer ->
            val job = scope.launch {
                try {
                    val list = craftStore.local().snapshot?.tasks
                    val width = requestParams.deviceConfiguration.screenWidthDp
                    val timeline = TimelineBuilders.Timeline.fromLayoutElement(
                        CraftTileLayout(kind, width, launchAction()).render(list, LocalDate.now(craftZone))
                    )
                    completer.set(TileBuilders.Tile.Builder().setResourcesVersion("1")
                        .setFreshnessIntervalMillis(60 * 60 * 1000L).setTileTimeline(timeline).build())
                } catch (error: Exception) {
                    completer.setException(error)
                }
            }
            completer.addCancellationListener({ job.cancel() }, { it.run() })
            "Craft tile"
        }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { completer ->
            completer.set(ResourceBuilders.Resources.Builder().setVersion("1").build())
            "Craft tile resources"
        }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun launchAction(): ActionBuilders.LaunchAction = ActionBuilders.LaunchAction.Builder()
        .setAndroidActivity(
            ActionBuilders.AndroidActivity.Builder()
                .setPackageName(packageName)
                .setClassName(MainActivity::class.java.name)
                .addKeyToExtraMapping("screen", ActionBuilders.AndroidStringExtra.Builder().setValue(kind.screen).build())
                .build()
        ).build()
}

class PriorityTile : CraftTile(SurfaceKind.PRIORITY)
class DeadlineTile : CraftTile(SurfaceKind.DEADLINE)
class OverviewTile : CraftTile(SurfaceKind.OVERVIEW)

abstract class CraftComplication(private val kind: SurfaceKind) : SuspendingComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData {
        val list = craftStore.local().snapshot?.tasks ?: return NoDataComplicationData()
        val today = LocalDate.now(craftZone)
        val next = list.upcoming(today).firstOrNull()
        val (short, title, description) = when (kind) {
            SurfaceKind.PRIORITY -> {
                val count = list.priority?.pending?.size ?: 0
                Triple(count.toString(), "Prior.", "$count pending priority tasks")
            }
            SurfaceKind.OVERVIEW -> Triple(list.pendingCount.toString(), "Pending", "${list.pendingCount} pending tasks")
            SurfaceKind.DEADLINE -> {
                val days = next?.date?.toEpochDay()?.minus(today.toEpochDay())
                val shortText = when (days) { null -> "—"; 0L -> "Today"; else -> "${days}d" }
                Triple(shortText, "Due", next?.let { "${it.title}, ${countdown(requireNotNull(it.date), today)}" } ?: "No upcoming deadlines")
            }
        }
        val action = screenIntent(this, kind.screen)
        return when (request.complicationType) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(short.text(), description.text())
                .setTitle(title.text()).setTapAction(action).build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder((next?.title ?: "No upcoming deadlines").text(), description.text())
                .setTitle(short.text()).setTapAction(action).build()
            else -> NoDataComplicationData()
        }
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? = when (type) {
        ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
            (if (kind == SurfaceKind.DEADLINE) "2d" else "3").text(), kind.title.text()
        ).setTitle(if (kind == SurfaceKind.DEADLINE) "Due".text() else kind.title.take(7).text()).build()
        ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder("Submit project outline".text(), "Next deadline".text())
            .setTitle("2d".text()).build()
        else -> null
    }

    private fun String.text() = PlainComplicationText.Builder(this).build()
}

class PendingComplication : CraftComplication(SurfaceKind.OVERVIEW)
class PriorityComplication : CraftComplication(SurfaceKind.PRIORITY)
class DeadlineComplication : CraftComplication(SurfaceKind.DEADLINE)
