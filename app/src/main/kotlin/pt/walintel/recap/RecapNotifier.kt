package pt.walintel.recap

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import pt.walintel.MainActivity
import pt.walintel.R
import pt.walintel.core.analysis.Recap
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatMonthName
import pt.walintel.data.db.CategoryEntity
import java.time.YearMonth
import java.time.format.DateTimeParseException
import javax.inject.Inject

private const val CHANNEL_ID = "recap"
private const val NOTIFICATION_ID = 1
private const val ACTION_OPEN_RECAP = "pt.walintel.action.OPEN_RECAP"

/** The month ("yyyy-MM") whose recap the activity should open. */
private const val EXTRA_RECAP_MONTH = "pt.walintel.extra.RECAP_MONTH"

/** Posts the month recap. */
interface RecapNotifier {
    /**
     * Whether a recap would be shown: permission granted, and neither the app nor the channel
     * blocked.
     */
    fun canNotify(): Boolean

    fun notify(recap: Recap, categories: Map<Long, CategoryEntity>)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RecapModule {
    @Binds
    abstract fun notifier(impl: AndroidRecapNotifier): RecapNotifier
}

class AndroidRecapNotifier @Inject constructor(@param:ApplicationContext private val context: Context) : RecapNotifier {
    override fun canNotify(): Boolean = canNotifyRecap(context)

    override fun notify(recap: Recap, categories: Map<Long, CategoryEntity>) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.recap_title), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val text = recapText(context, recap, categories)
        manager.notify(
            NOTIFICATION_ID,
            builder(recap.month)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                // Where the lock screen hides sensitive content, it shows the version without amounts.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(builder(recap.month).build())
                .build(),
        )
    }

    private fun builder(month: YearMonth) = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(R.string.recap_of_month, formatMonthName(month)))
        .setContentIntent(
            PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                recapIntent(context, month),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .setAutoCancel(true)
}

/** Whether a recap notification would be shown now (see [RecapNotifier.canNotify]). */
internal fun canNotifyRecap(context: Context): Boolean {
    if (!hasNotificationPermission(context)) return false
    val manager = context.getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return false
    // The channel only exists after the first recap.
    return manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
}

/** Before Android 13 there is no permission to ask for. */
internal fun hasNotificationPermission(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/**
 * What the notification says. A month not fully imported has no final numbers: it asks for the
 * statement.
 */
internal fun recapText(context: Context, recap: Recap, categories: Map<Long, CategoryEntity>): String {
    val month = formatMonthName(recap.month)
    if (recap.needsImport) return context.getString(R.string.recap_needs_import, month)
    val totals = context.getString(
        R.string.recap_notification_totals,
        month.replaceFirstChar { it.uppercaseChar() },
        formatEuros(recap.inCents),
        formatEuros(recap.outCents),
        formatEuros(recap.savedCents),
    )
    val (id, percent) = recap.biggestRise ?: return totals
    val name = categories[id]?.name ?: return totals
    return totals + " " + context.getString(R.string.recap_notification_rise, name, percent)
}

/** Opens the app on the recap of [month]. */
internal fun recapIntent(context: Context, month: YearMonth): Intent = Intent(context, MainActivity::class.java)
    .setAction(ACTION_OPEN_RECAP)
    .putExtra(EXTRA_RECAP_MONTH, month.toString())

/** The month whose recap this intent asks for; null when it asks for none or is malformed. */
internal fun Intent.recapMonth(): YearMonth? {
    if (action != ACTION_OPEN_RECAP) return null
    // Reopened from Recents: the recap was already seen.
    if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val text = getStringExtra(EXTRA_RECAP_MONTH) ?: return null
    return try {
        YearMonth.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }
}

/** Takes the request out of the intent, so the same intent never opens the recap twice. */
internal fun Intent.takeRecapMonth(): YearMonth? = recapMonth().also { removeExtra(EXTRA_RECAP_MONTH) }
