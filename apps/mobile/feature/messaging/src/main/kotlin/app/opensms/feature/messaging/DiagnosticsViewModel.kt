package app.opensms.feature.messaging

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
internal class DiagnosticsViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val file: DiagnosticFile,
    ) : ViewModel() {
        private val _text = MutableStateFlow<String?>(null)

        /** What the file says, or `null` while it is written. It is from the moment when the screen opened. */
        val text: StateFlow<String?> = _text

        init {
            viewModelScope.launch { _text.value = file.create() }
        }

        /**
         * Writes the file where the user chose.
         *
         * @return whether it was saved.
         */
        suspend fun save(destination: Uri): Boolean {
            val content = text.value ?: return false
            return withContext(Dispatchers.IO) {
                try {
                    val output = context.contentResolver.openOutputStream(destination)
                    output?.use { it.write(content.encodeToByteArray()) } != null
                } catch (e: IOException) {
                    Log.w("OpenSMS", "The diagnostic file could not be saved: ${e.javaClass.simpleName}")
                    false
                } catch (e: SecurityException) {
                    Log.w("OpenSMS", "The diagnostic file could not be saved: ${e.javaClass.simpleName}")
                    false
                }
            }
        }
    }
