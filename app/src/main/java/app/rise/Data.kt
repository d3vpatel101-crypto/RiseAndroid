package app.rise

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.room.*
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@Entity data class State(@PrimaryKey val id: Int = 0, val level: Int = 0, val streak: Int = 0, val last: String,
    val touched: Boolean = false, val hardOnForgot: Boolean = false, val decayStreak: Boolean = false)
@Entity data class Item(@PrimaryKey(autoGenerate = true) val id: Long = 0, val text: String, val avoid: Boolean, val done: Boolean = false)
@Entity data class Stage(@PrimaryKey(autoGenerate = true) val id: Long = 0, val pos: Int, val name: String, val version: Int = 0)
@Entity data class Log(@PrimaryKey(autoGenerate = true) val id: Long = 0, val date: String, val outcome: String,
    val before: Int, val after: Int, val streak: Int)

@Dao interface RiseDao {
    @Query("SELECT * FROM State") fun stateFlow(): Flow<State?>
    @Query("SELECT * FROM State") suspend fun state(): State?
    @Upsert suspend fun putState(s: State)
    @Query("SELECT * FROM Item ORDER BY id") fun itemsFlow(): Flow<List<Item>>
    @Query("SELECT * FROM Item") suspend fun items(): List<Item>
    @Upsert suspend fun putItem(i: Item)
    @Delete suspend fun deleteItem(i: Item)
    @Query("UPDATE Item SET done = 0") suspend fun clear()
    @Query("SELECT * FROM Stage ORDER BY pos") fun stagesFlow(): Flow<List<Stage>>
    @Query("SELECT * FROM Stage ORDER BY pos") suspend fun stages(): List<Stage>
    @Upsert suspend fun putStage(s: Stage)
    @Delete suspend fun deleteStage(s: Stage)
    @Query("SELECT * FROM Log ORDER BY id DESC") fun logs(): Flow<List<Log>>
    @Insert suspend fun add(l: Log)
}

@Database(entities = [State::class, Item::class, Stage::class, Log::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() { abstract fun dao(): RiseDao }

fun imageFile(c: Context, id: Long, widget: Boolean = false) =
    File(c.filesDir, "stages/$id${if (widget) "_w" else ""}.jpg")

class Repo(private val context: Context, private val db: Db) {
    val dao = db.dao()

    /** Seeds and catches up inside one transaction, so a date can never be judged twice. */
    suspend fun sync(): Boolean = db.withTransaction {
        val today = LocalDate.now()
        var s = dao.state() ?: State(last = today.toString()).also { first ->
            dao.putState(first)
            listOf("Weakest", "Struggling", "Steady", "Strong", "King").forEachIndexed { i, n -> dao.putStage(Stage(pos = i, name = n)) }
            dao.putItem(Item(text = "Exercise", avoid = false))
            dao.putItem(Item(text = "No junk food", avoid = true))
        }
        var date = LocalDate.parse(s.last)
        val changed = date < today
        while (date < today) {
            s = judge(s, date.toString())
            date = date.plusDays(1)
            s = s.copy(last = date.toString())
            dao.putState(s)
        }
        changed
    }

    private suspend fun judge(s: State, date: String): State {
        val items = dao.items()
        if (items.isEmpty()) return s
        val max = dao.stages().lastIndex
        val forgot = !s.touched
        val broke = items.any { it.avoid && !it.done }
        val missed = items.any { !it.avoid && !it.done }
        val down = (s.level - 1).coerceAtLeast(0)
        val soft = if (s.decayStreak) (s.streak - 1).coerceAtLeast(0) else 0
        val (outcome, level, streak) = when {
            forgot && s.hardOnForgot -> Triple("Forgotten: hard reset", 0, 0)
            forgot -> Triple("Forgotten: soft drop", down, soft)
            broke -> Triple("Avoid rule broken: hard reset", 0, 0)
            missed -> Triple("Task missed: drop", down, soft)
            else -> Triple("Perfect day", (s.level + 1).coerceAtMost(max), s.streak + 1)
        }
        dao.add(Log(date = date, outcome = outcome, before = s.level + 1, after = level + 1, streak = streak))
        dao.clear()
        return s.copy(level = level, streak = streak, touched = false)
    }

    /** Runs a user action after catching up. Returns without acting if the day just changed. */
    suspend fun act(block: suspend RiseDao.(State) -> Unit) {
        if (sync()) return
        db.withTransaction { dao.block(checkNotNull(dao.state())) }
    }

    suspend fun simulate() = act { s -> putState(judge(s, "${s.last} (test)")) }

    suspend fun deleteStage(stage: Stage) = act { s ->
        val all = stages()
        if (all.size < 2) return@act
        this.deleteStage(stage)
        all.filter { it.id != stage.id }.forEachIndexed { i, x -> putStage(x.copy(pos = i)) }
        val level = if (stage.pos < s.level) s.level - 1 else s.level
        putState(s.copy(level = level.coerceAtMost(all.size - 2)))
        listOf(false, true).forEach { imageFile(context, stage.id, it).delete() }
    }

    suspend fun setImage(stage: Stage, uri: Uri) = withContext(Dispatchers.IO) {
        runCatching {
            save(uri, imageFile(context, stage.id), 1080)
            save(uri, imageFile(context, stage.id, true), 360)
            dao.putStage(stage.copy(version = stage.version + 1))
        }.isSuccess
    }

    private fun save(uri: Uri, out: File, max: Int) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val scale = minOf(1f, max.toFloat() / maxOf(w, h))
            decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        out.parentFile?.mkdirs()
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bitmap.recycle()
    }
}
