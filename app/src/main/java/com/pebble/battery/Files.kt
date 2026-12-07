package com.pebble.battery

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reading and writing the files the person picks (Android's file picker, so no storage permission is needed). */
object Files {
    fun write(ctx: Context, uri: Uri, bytes: ByteArray): Boolean = try {
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes); true } ?: false
    } catch (e: Exception) { false }

    fun read(ctx: Context, uri: Uri, maxBytes: Int = 64 * 1024 * 1024): ByteArray? = try {
        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().takeIf { b -> b.size <= maxBytes } }
    } catch (e: Exception) { null }

    fun shareText(ctx: Context, subject: String, text: String) {
        try {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text)
            ctx.startActivity(Intent.createChooser(i, subject).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { }
    }
}

fun toast(ctx: Context, text: String) { try { Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show() } catch (e: Exception) { } }

/** Returns a function that opens the "save as" picker with a suggested file name; [onPicked] gets the chosen place. */
@Composable
fun rememberSaveFile(mime: String, onPicked: (Uri) -> Unit): (String) -> Unit {
    val cb = rememberUpdatedState(onPicked)
    val l = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { u -> if (u != null) cb.value(u) }
    return { name -> try { l.launch(name) } catch (e: Exception) { } }
}

/** Returns a function that opens the "pick a file" picker; [onPicked] gets the chosen file. */
@Composable
fun rememberPickFile(onPicked: (Uri) -> Unit): () -> Unit {
    val cb = rememberUpdatedState(onPicked)
    val l = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) cb.value(u) }
    return { try { l.launch(arrayOf("*/*")) } catch (e: Exception) { } }
}

/** Builds the file's bytes off the main thread (a long CSV or a PDF can take a moment), writes them to [uri], and says how it went. */
fun saveAsync(scope: CoroutineScope, ctx: Context, uri: Uri, produce: () -> ByteArray) {
    scope.launch {
        val ok = withContext(Dispatchers.IO) { try { Files.write(ctx, uri, produce()) } catch (e: Exception) { false } }
        toast(ctx, if (ok) "Saved" else "Could not save")
    }
}
