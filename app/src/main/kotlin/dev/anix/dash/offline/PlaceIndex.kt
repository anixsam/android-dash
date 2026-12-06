package dev.anix.dash.offline

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import dev.anix.dash.protocol.IndexedPlace
import dev.anix.dash.protocol.LatLon
import dev.anix.dash.protocol.Place
import dev.anix.dash.protocol.SearchText
import java.io.File

/**
 * The offline search index: an SQLite full-text table of named places pulled out of the
 * downloaded map tiles. Words match by prefix ("lulu ma" finds "Lulu Mall"); the caller
 * ranks the rows by text and distance with SearchRank.
 */
class PlaceIndex(context: Context) {
    private val file = File(context.filesDir, "offline/places.db").apply { parentFile?.mkdirs() }
    @Volatile private var db: SQLiteDatabase? = null

    fun exists() = file.isFile

    /** Builds a fresh index from [places] and swaps it in. Returns the row count. */
    fun rebuild(places: Sequence<IndexedPlace>, onRow: (Int) -> Unit = {}): Int {
        val tmp = File(file.parentFile, "places.tmp.db").apply { delete() }
        var n = 0
        SQLiteDatabase.openOrCreateDatabase(tmp, null).use { w ->
            w.execSQL(
                "CREATE VIRTUAL TABLE places USING fts4(name, alt, kind, lat, lon, " +
                    "notindexed=kind, notindexed=lat, notindexed=lon, tokenize=unicode61)"
            )
            w.beginTransaction()
            try {
                val insert = w.compileStatement("INSERT INTO places(name, alt, kind, lat, lon) VALUES (?, ?, ?, ?, ?)")
                for (p in places) {
                    insert.bindString(1, p.name); insert.bindString(2, p.alt); insert.bindString(3, p.kind)
                    insert.bindDouble(4, p.location.lat); insert.bindDouble(5, p.location.lon)
                    insert.executeInsert()
                    if (++n % 500 == 0) onRow(n)
                }
                w.setTransactionSuccessful()
            } finally {
                w.endTransaction()
            }
            w.execSQL("INSERT INTO places(places) VALUES('optimize')")
        }
        close()
        if (!tmp.renameTo(file)) error("couldn't save the search index")
        return n
    }

    /** Up to [limit] rows whose words start with every word of [query]. */
    fun search(query: String, limit: Int = 300): List<Place> {
        val words = SearchText.tokens(query).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val d = open() ?: return emptyList()
        val match = words.joinToString(" ") { "$it*" }
        return d.rawQuery("SELECT name, alt, kind, lat, lon FROM places WHERE places MATCH ? LIMIT $limit", arrayOf(match)).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val alt = c.getString(1)
                    val kind = c.getString(2)
                    val detail = listOf(alt, label(kind)).filter { it.isNotBlank() }.joinToString(" · ")
                    add(Place(c.getString(0), detail, LatLon(c.getDouble(3), c.getDouble(4)), kind))
                }
            }
        }
    }

    fun delete() {
        close()
        file.delete()
    }

    private fun open(): SQLiteDatabase? {
        db?.let { return it }
        if (!file.isFile) return null
        return runCatching { SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY) }
            .getOrNull()?.also { db = it }
    }

    @Synchronized private fun close() {
        db?.close(); db = null
    }

    private fun label(kind: String) = kind.replace('_', ' ')
}
