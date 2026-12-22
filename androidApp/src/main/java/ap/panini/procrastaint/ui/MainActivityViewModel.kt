package ap.panini.procrastaint.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.data.entities.TaskTag
import ap.panini.procrastaint.data.repositories.TaskRepository
import ap.panini.procrastaint.util.Parsed
import ap.panini.procrastaint.util.Parser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainActivityViewModel(
    private val db: TaskRepository,
    private var parser: Parser
) : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    // kept in memory so tag autocomplete doesn't query the database on every keystroke
    private val tags: StateFlow<List<TaskTag>> =
        db.getTags().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @Immutable
    data class MainUiState(
        val task: String = "",
        val description: String = "",
        val parsed: Parsed? = null,
        val viewing: Int = -1,
        val visible: Boolean = false,

        val mode: Mode = Mode.Create
    ) {
        sealed interface Mode {
            data object Create : Mode
            data class Edit(val task: TaskSingle, val repeated: Boolean) : Mode
        }
    }

    /**
     * Edit created task launches the bottom sheet and puts you in the state to edit a task
     *
     * @param taskSingle the task
     */
    fun editCreatedTask(taskSingle: TaskSingle) {
        viewModelScope.launch {
            val task = db.getTask(taskSingle.taskId)

            _uiState.update {
                uiState.value.copy(
                    task = task.generateOriginalText(),
                    description = task.taskInfo.description,
                    mode = MainUiState.Mode.Edit(
                        taskSingle,
                        task.meta.any { it.repeatOften != null }
                    )
                )
            }

            updateTask(uiState.value.task)
            onShow()
        }
    }

    fun deleteEditTask() {
        if (uiState.value.mode !is MainUiState.Mode.Edit) return

        viewModelScope.launch {
            val id = (uiState.value.mode as? MainUiState.Mode.Edit)?.task?.taskId ?: return@launch
            db.deleteTask(id)
        }
        onHide()
    }

    fun removeFutureRepeatsEditTask() {
        val task = (uiState.value.mode as? MainUiState.Mode.Edit)?.task ?: return

        viewModelScope.launch {
            db.removeFutureRepeats(task = db.getTask(task.taskId), from = task.currentEventTime + 1)
        }
        onHide()
    }

    fun onShow(tagId: Long? = null) {
        val text = uiState.value.task
        if (tagId == null || text.isNotBlank()) {
            show(text)
            return
        }

        val cachedTag = tags.value.firstOrNull { it.tagId == tagId }
        if (cachedTag != null) {
            show("$text#${cachedTag.title} ")
        } else {
            viewModelScope.launch { show("$text#${db.getTag(tagId).title} ") }
        }
    }

    private fun show(text: String) {
        updateTask(text)
        _uiState.update { uiState.value.copy(visible = true) }
    }

    fun onHide() {
        _uiState.update {
            if (_uiState.value.mode is MainUiState.Mode.Edit) {
                MainUiState()
            } else {
                uiState.value.copy(visible = false)
            }
        }
    }

    fun save() {
        viewModelScope.launch {
            var task = with(uiState.value) {
                parsed?.toTask(
                    timeIndex = viewing,
                    description = description
                )
            }

            if (task == null) return@launch

            when (uiState.value.mode) {
                is MainUiState.Mode.Create -> {
                    val success = db.insertTask(task)

                    if (success) {
                        _uiState.update { MainUiState() }
                    }
                }

                is MainUiState.Mode.Edit -> {
                    val taskSingle = (uiState.value.mode as MainUiState.Mode.Edit).task

                    val oldTask = db.getTask(taskSingle.taskId)

                    // don't want to update meta if not needed
                    if (oldTask.taskInfo.extractedTimePhrase.trim() == task.taskInfo.extractedTimePhrase.trim()) {
                        task = task.copy(meta = oldTask.meta, completions = oldTask.completions)
                    }

                    val idCorrected = task.taskInfo.copy(
                        taskId = taskSingle.taskId
                    )

                    db.editTask(
                        task.copy(
                            taskInfo = idCorrected
                        )
                    )
                }
            }
        }

        onHide()
    }

    fun updateTask(title: String) {
        val parsed = parser.parse(title)
        _uiState.update {
            it.copy(
                task = title,
                parsed = parsed,
                viewing = if (parsed.times.isEmpty()) {
                    -1
                } else if (it.viewing == parsed.times.size) {
                    parsed.times.size
                } else if (it.viewing < parsed.times.size && it.viewing != -1) {
                    it.viewing
                } else {
                    0
                }
            )
        }
    }

    fun viewNextParsed() {
        if (uiState.value.viewing == -1) return

        _uiState.update {
            it.copy(
                viewing = (it.viewing + 1) % (it.parsed?.times?.size?.plus(1) ?: 0)
            )
        }
    }

    fun getTagsStarting(title: String): List<TaskTag> {
        val title = title.trim()
        if (title.isEmpty() || title.first() != '#') return emptyList()

        // same matching as the SQL `LIKE prefix%` it replaces, which ignores case
        val prefix = title.substring(1)
        return tags.value.filter { it.title.startsWith(prefix, ignoreCase = true) }
    }

    fun updateDescription(description: String) {
        _uiState.update {
            it.copy(
                description = description
            )
        }
    }
}
