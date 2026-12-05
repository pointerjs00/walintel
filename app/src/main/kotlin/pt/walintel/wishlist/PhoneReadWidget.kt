package pt.walintel.wishlist

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import pt.walintel.R

/** The home-screen widget: how many prices wait for a read on the phone; a tap opens «Atualizar preços». */
object PhoneReadWidget {
    /** Shows [count] on every placed widget: «N preços por confirmar», or «Preços em dia» for 0. */
    fun update(context: Context, count: Int) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, PhoneReadWidgetReceiver::class.java))
        if (ids.isEmpty()) return
        manager.updateAppWidget(ids, views(context, count))
    }

    internal fun views(context: Context, count: Int): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_phone_read).apply {
            val text = if (count > 0) {
                context.resources.getQuantityString(R.plurals.wishlist_phone_due, count, count)
            } else {
                context.getString(R.string.wishlist_phone_due_none)
            }
            setTextViewText(R.id.widget_text, text)
            setViewVisibility(R.id.widget_action, if (count > 0) View.VISIBLE else View.GONE)
            setOnClickPendingIntent(R.id.widget_root, phoneReadPendingIntent(context, WIDGET_REQUEST))
        }

    private const val WIDGET_REQUEST = -8
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface PhoneReadWidgetEntryPoint {
    fun repository(): WishlistRepository
}

/** Reads the count from Room when the system asks for an update (placed, rebooted). */
class PhoneReadWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val app = context.applicationContext
        // Null when the system did not deliver a broadcast (Robolectric placing a widget).
        val pending: PendingResult? = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repository = EntryPointAccessors.fromApplication(app, PhoneReadWidgetEntryPoint::class.java).repository()
                val count = repository.phoneTargets(emptyList()).size
                appWidgetManager.updateAppWidget(appWidgetIds, PhoneReadWidget.views(app, count))
            } catch (e: Exception) {
                Log.e("WalIntel", "Widget update failed", e)
            } finally {
                pending?.finish()
            }
        }
    }
}
