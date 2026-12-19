package com.kid.hookscope

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kid.hookscope.data.ExportMode
import com.kid.hookscope.data.LsposedReader
import com.kid.hookscope.data.ReportBuilder
import com.kid.hookscope.data.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface UiState {
    data object Loading : UiState
    data class Error(val message: String) : UiState
    data class Ready(val snapshot: Snapshot) : UiState
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val reader = LsposedReader(app)
    private val _state = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _state

    init {
        refresh()
    }

    fun refresh() {
        _state.value = UiState.Loading
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val snapshot = reader.readAll()
                _state.value = UiState.Ready(snapshot)
            } catch (t: Throwable) {
                _state.value = UiState.Error(t.message ?: t.javaClass.simpleName)
            }
        }
    }

    /** 按范围生成导出文件（写入应用缓存 exports/），失败或无数据时返回 null */
    suspend fun exportReport(mode: ExportMode = ExportMode.Full): File? = withContext(Dispatchers.IO) {
        val snap = (state.value as? UiState.Ready)?.snapshot ?: return@withContext null
        try {
            val content = ReportBuilder.build(mode, snap, reader.readRawLog())
            val dir = File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val prefix = when (mode) {
                is ExportMode.Full -> "HookScope-full"
                is ExportMode.AllLogs -> "HookScope-logs"
                is ExportMode.Module -> "HookScope-module-" + mode.pkg.substringAfterLast('.').take(24)
            }
            val file = File(dir, "$prefix-$stamp.txt")
            file.writeText(content)
            file
        } catch (_: Throwable) {
            null
        }
    }

}
