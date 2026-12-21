package app.rise

import android.app.*
import android.appwidget.*
import android.content.*
import android.graphics.BitmapFactory
import android.os.*
import android.widget.RemoteViews
import androidx.room.Room
import androidx.work.*
import kotlinx.coroutines.*
import java.time.*
import java.util.concurrent.TimeUnit

class App : Application() {
    val repo by lazy { Repo(this, Room.databaseBuilder(this, Db::class.java, "rise.db").build()) }
    override fun onCreate() {
        super.onCreate()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("check", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<Check>(1, TimeUnit.HOURS).build())
    }
}

fun midnight(): Long = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Catch up, redraw widgets, set the next midnight alarm. */
suspend fun refreshWidgets(c: Context) {
    val repo = (c.applicationContext as App).repo
    repo.sync()
    val s = repo.dao.state() ?: return
    val stages = repo.dao.stages()
    val items = repo.dao.items()
    val stage = stages.getOrNull(s.level) ?: return
    val manager = AppWidgetManager.getInstance(c)
    val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    for (id in manager.getAppWidgetIds(ComponentName(c, Widget::class.java))) {
        val wide = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= 220
        val v = RemoteViews(c.packageName, if (wide) R.layout.w_wide else R.layout.w_small)
        val bitmap = BitmapFactory.decodeFile(imageFile(c, stage.id, true).path)
        if (bitmap != null) v.setImageViewBitmap(R.id.img, bitmap) else v.setImageViewResource(R.id.img, R.drawable.ic)
        v.setTextViewText(R.id.info, "Stage ${s.level + 1}/${stages.size}  🔥 ${s.streak}")
        v.setTextViewText(R.id.risk, risk(items))
        v.setChronometer(R.id.left, android.os.SystemClock.elapsedRealtime() + (midnight() - java.lang.System.currentTimeMillis()), "%s left", true)
        v.setChronometerCountDown(R.id.left, true)
        v.setOnClickPendingIntent(R.id.root, open)
        manager.updateAppWidget(id, v)
    }
    val alarms = c.getSystemService(AlarmManager::class.java)
    val alarm = PendingIntent.getBroadcast(c, 1, Intent(c, Events::class.java), PendingIntent.FLAG_IMMUTABLE)
    if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, midnight() + 1000, alarm)
    else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, midnight() + 1000, alarm)
}

fun risk(items: List<Item>) = when {
    items.any { it.avoid && !it.done } -> "Avoid Risk"
    items.any { !it.done } -> "Tasks Left"
    else -> "Safe"
}

private fun BroadcastReceiver.background(c: Context) {
    val pending = goAsync()
    CoroutineScope(Dispatchers.IO).launch { try { refreshWidgets(c) } finally { pending.finish() } }
}

class Events : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = background(context)
}

class Widget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) = background(context)
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        background(context)
}

class Check(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        refreshWidgets(applicationContext)
        return Result.success()
    }
}
