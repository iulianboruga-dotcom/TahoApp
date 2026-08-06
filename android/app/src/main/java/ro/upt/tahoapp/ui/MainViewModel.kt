package ro.upt.tahoapp.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ro.upt.tahoapp.data.AppDatabase
import ro.upt.tahoapp.data.Segment
import ro.upt.tahoapp.export.CsvExporter
import ro.upt.tahoapp.tracking.TrackingService
import java.io.File

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val context: Context = app
    private val db = AppDatabase.get(app)

    val segments: StateFlow<List<Segment>> = db.segmentDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pointCount: StateFlow<Int> = db.locationPointDao().observeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val isRunning: StateFlow<Boolean> = TrackingService.isRunning

    private val _exportFiles = MutableStateFlow<List<File>>(emptyList())
    val exportFiles: StateFlow<List<File>> = _exportFiles

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    init {
        refreshExports()
    }

    fun startTracking() {
        TrackingService.start(context)
    }

    fun stopTracking() {
        TrackingService.stop(context)
    }

    fun refreshExports() {
        _exportFiles.value = CsvExporter.existingFiles(context)
    }

    fun exportSegments() = export { CsvExporter.exportSegments(context) }

    fun exportPoints() = export { CsvExporter.exportPoints(context) }

    private fun export(block: suspend () -> CsvExporter.ExportResult) {
        viewModelScope.launch {
            val result = block()
            refreshExports()
            _message.value = if (result.savedToDownloads) {
                "Salvat in Descarcari: ${result.fileName}"
            } else {
                "Generat: ${result.fileName} (nu s-a putut scrie in Descarcari)"
            }
        }
    }

    fun open(file: File) {
        CsvExporter.open(context, file)
    }

    fun share(file: File) {
        CsvExporter.share(context, file)
    }

    fun clearData() {
        viewModelScope.launch {
            db.segmentDao().deleteAll()
            db.locationPointDao().deleteAll()
            _message.value = "Istoricul a fost sters"
        }
    }

    fun consumeMessage() {
        _message.value = null
    }
}
