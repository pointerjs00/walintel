package pt.walintel.wishlist

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import pt.walintel.MainActivity
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatShortDay
import pt.walintel.core.wishlist.EventDto
import pt.walintel.core.wishlist.EventType
import pt.walintel.recap.hasNotificationPermission
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

/** Whether a wishlist notice would be shown: permission granted, and neither the app nor the channel blocked. */
internal fun canNotifyWishlist(context: Context): Boolean {
    if (!hasNotificationPermission(context)) return false
    val manager = context.getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return false
    // The channel only exists after the first notice.
    return manager.getNotificationChannel(WishlistNotifier.CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
}

/** Posts the wishlist's notices (price drops, stock, a failing store). */
class WishlistNotifier @Inject constructor(@param:ApplicationContext private val context: Context) {
    /** Whether a notice would be shown: see [canNotifyWishlist]. */
    fun canNotify(): Boolean = canNotifyWishlist(context)

    /**
     * Posts [event] about the product called [productName] (null for a store notice). False when the
     * event lacks what its text needs, so nothing was posted.
     */
    fun notify(event: EventDto, productName: String?, zone: ZoneId): Boolean {
        val text = text(event, productName, zone) ?: return false
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.wishlist_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.notify(
            TAG,
            event.id.toInt(),
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.wishlist_channel))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(
                    PendingIntent.getActivity(
                        context,
                        // Distinct per event, so two notices never share a PendingIntent.
                        event.id.toInt(),
                        tapIntent(event),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
                .setAutoCancel(true)
                .build(),
        )
        return true
    }

    /**
     * Reminds that [count] prices wait for a read on the phone; tapping opens «Atualizar preços».
     * One fixed id, so a new reminder replaces the previous. False when [count] is not positive.
     */
    fun notifyPhoneDue(count: Int): Boolean {
        if (count < 1) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.wishlist_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.notify(
            TAG,
            PHONE_DUE_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.resources.getQuantityString(R.plurals.wishlist_phone_due, count, count))
                .setContentText(context.getString(R.string.wishlist_phone_due_text))
                .setContentIntent(phoneReadPendingIntent(context, PHONE_DUE_ID))
                .setAutoCancel(true)
                .build(),
        )
        return true
    }

    private fun text(event: EventDto, name: String?, zone: ZoneId): String? {
        val store = event.store
        val price = event.priceCents
        return when (event.type) {
            EventType.PRICE_DROP -> {
                if (name == null || store == null || price == null) return null
                context.getString(R.string.wishlist_notice_drop, name, formatEuros(price), store)
            }
            EventType.BELOW_TARGET -> {
                if (name == null || store == null || price == null) return null
                context.getString(R.string.wishlist_notice_target, name, formatEuros(price), store)
            }
            EventType.BACK_IN_STOCK -> {
                if (name == null || store == null) return null
                context.getString(R.string.wishlist_notice_stock, name, store)
            }
            EventType.STORE_FAILING -> {
                if (store == null) return null
                val since = Instant.ofEpochMilli(event.at).atZone(zone).toLocalDate()
                context.getString(R.string.wishlist_notice_store_failing, store, formatShortDay(since))
            }
            EventType.OFFER_PROPOSED -> {
                if (name == null || store == null) return null
                context.getString(R.string.wishlist_notice_proposed, name, store)
            }
        }
    }

    private fun tapIntent(event: EventDto): Intent = Intent(context, MainActivity::class.java).apply {
        if (event.type == EventType.STORE_FAILING) {
            putExtra(EXTRA_OPEN_SERVER, true)
        } else {
            event.productId?.let { putExtra(EXTRA_PRODUCT_ID, it) }
        }
    }

    companion object {
        /** The reminder's notification id: fixed, so each replaces the last (event ids are positive). */
        const val PHONE_DUE_ID = -7

        const val CHANNEL_ID = "wishlist"

        /** Tags the notices, so their ids never collide with other notifications (the recap's). */
        const val TAG = "wishlist"

        /** Long: the product a notice is about; the activity opens its screen. */
        const val EXTRA_PRODUCT_ID = "wishlist_product_id"

        /** Boolean: open the wishlist server's settings (a failing store). */
        const val EXTRA_OPEN_SERVER = "wishlist_open_server"

        /** Boolean: open «Atualizar preços» for every offer due (prices to confirm). */
        const val EXTRA_PHONE_READ = "wishlist_phone_read"
    }
}

/** Opens «Atualizar preços» for every offer due. */
internal fun phoneReadPendingIntent(context: Context, requestCode: Int): PendingIntent = PendingIntent.getActivity(
    context,
    requestCode,
    Intent(context, MainActivity::class.java).putExtra(WishlistNotifier.EXTRA_PHONE_READ, true),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)
