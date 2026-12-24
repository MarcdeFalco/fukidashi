package dev.marc.japanesehelper

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.marc.japanesehelper.core.study.Schedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

/**
 * Mot à apprendre, avec la phrase où il a été rencontré.
 * [entryId] : entrée JMdict (stable d'une version du dictionnaire à l'autre) ; les définitions
 * sont relues dans le dictionnaire. [span] : place du mot dans [sentence].
 */
data class StudyCard(
    val entryId: Long,
    val written: String,
    val reading: String,
    val sentence: String,
    val span: IntRange,
    val added: Instant,
    val schedule: Schedule,
)

/**
 * Mots à apprendre, dans une base à part du dictionnaire (remplacé à chaque mise à jour).
 * Rangée dans no_backup : les phrases lues ne partent pas dans la sauvegarde en ligne d'Android,
 * l'appli promettant de ne rien envoyer (docs/privacy.html).
 */
class StudyStore(context: Context) {
    private val helper = object : SQLiteOpenHelper(context, File(context.noBackupFilesDir, "study.db").path, null, 1) {
        override fun onCreate(db: SQLiteDatabase) = db.execSQL(
            """CREATE TABLE card (
                   entry_id INTEGER PRIMARY KEY,
                   written TEXT NOT NULL, reading TEXT NOT NULL,
                   sentence TEXT NOT NULL, word_start INTEGER NOT NULL, word_end INTEGER NOT NULL, -- fin exclue
                   added INTEGER NOT NULL, due INTEGER NOT NULL,                                   -- ms
                   interval_days INTEGER NOT NULL, ease REAL NOT NULL, lapses INTEGER NOT NULL
               )""",
        )

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    // Une opération à la fois, dans l'ordre des demandes
    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(1)

    suspend fun all(): List<StudyCard> = withContext(io) {
        helper.readableDatabase.rawQuery(
            """SELECT entry_id, written, reading, sentence, word_start, word_end, added, due, interval_days, ease, lapses
               FROM card ORDER BY added DESC""",
            null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        StudyCard(
                            c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4) until c.getInt(5),
                            Instant.ofEpochMilli(c.getLong(6)),
                            Schedule(Instant.ofEpochMilli(c.getLong(7)), c.getInt(8), c.getDouble(9), c.getInt(10)),
                        ),
                    )
                }
            }
        }
    }

    // Écritures menées à leur terme même si l'écran se ferme
    suspend fun save(card: StudyCard) = withContext(NonCancellable + io) {
        val values = ContentValues().apply {
            put("entry_id", card.entryId)
            put("written", card.written)
            put("reading", card.reading)
            put("sentence", card.sentence)
            put("word_start", card.span.first)
            put("word_end", card.span.last + 1)
            put("added", card.added.toEpochMilli())
            put("due", card.schedule.due.toEpochMilli())
            put("interval_days", card.schedule.intervalDays)
            put("ease", card.schedule.ease)
            put("lapses", card.schedule.lapses)
        }
        helper.writableDatabase.insertWithOnConflict("card", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            .also { check(it != -1L) { "card ${card.entryId}" } }
        Unit
    }

    suspend fun delete(entryId: Long) = withContext(NonCancellable + io) {
        helper.writableDatabase.delete("card", "entry_id = ?", arrayOf(entryId.toString()))
        Unit
    }

    fun close() = helper.close()
}
