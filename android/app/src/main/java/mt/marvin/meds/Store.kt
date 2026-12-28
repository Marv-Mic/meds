package mt.marvin.meds

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

/** Keeps the book in the app's private storage. Everything runs on the main thread. */
object Store {
    private var cached: Book? = null
    private fun file(c: Context) = AtomicFile(File(c.filesDir, "meds.json"))

    fun book(c: Context): Book = cached ?: try {
        Book.fromJson(String(file(c).readFully()))
    } catch (_: FileNotFoundException) {
        Book()
    } catch (_: Exception) {
        // Never overwrite a file we can't read: put it aside first.
        File(c.filesDir, "meds.json").renameTo(File(c.filesDir, "meds-unreadable-${System.currentTimeMillis()}.json"))
        Book()
    }.also { cached = it }

    fun save(c: Context) {
        val f = file(c)
        val out = f.startWrite()
        try {
            out.write(book(c).toJson().toByteArray())
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
    }
}
