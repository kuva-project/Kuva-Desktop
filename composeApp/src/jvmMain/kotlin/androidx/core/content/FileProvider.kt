package androidx.core.content

import android.content.Context
import android.net.Uri
import java.io.File

/** Desktop: URIs map to plain file paths (no authority indirection needed). */
object FileProvider {
    fun getUriForFile(context: Context, authority: String, file: File): Uri =
        Uri.parse(file.toURI().toString())
}
