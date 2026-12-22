package ap.panini.procrastaint.ui.tag

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderDelete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ap.panini.procrastaint.resources.Res
import ap.panini.procrastaint.resources.delete_all_confirm
import ap.panini.procrastaint.resources.delete_tag_confirm
import ap.panini.procrastaint.resources.delete_tag_title
import ap.panini.procrastaint.resources.delete_with_tasks_title
import ap.panini.procrastaint.ui.MainActivityViewModel
import ap.panini.procrastaint.ui.components.EmptyPage
import ap.panini.procrastaint.ui.components.GroupedItemGap
import ap.panini.procrastaint.ui.components.ScreenScaffold
import ap.panini.procrastaint.ui.components.TaskView
import ap.panini.procrastaint.ui.components.groupedItemShape
import ap.panini.procrastaint.ui.navigation.Route
import ap.panini.procrastaint.ui.tag.components.DeleteConfirmationDialog
import org.jetbrains.compose.resources.stringResource
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TagScreen(
    args: Route.Tag,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TagViewModel = koinViewModel { parametersOf(args.tagId) },
) {
    val incompleteTasks = viewModel.incompleteTasks.collectAsStateWithLifecycle(emptyList()).value
    val completedTasks = viewModel.completedTasks.collectAsStateWithLifecycle(emptyList()).value
    val tag = viewModel.tag.collectAsStateWithLifecycle().value
    val tagTitle = tag?.title.orEmpty()
    var showMenu by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showDeleteWithTasksDialog by remember { mutableStateOf(false) }

    val activityViewModel = koinViewModel<MainActivityViewModel>(
        viewModelStoreOwner = LocalActivity.current as ComponentActivity
    )

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    ScreenScaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                scrollBehavior = scrollBehavior,
                title = {
                    Text(
                        tag?.displayTitle?.ifBlank { tagTitle } ?: tagTitle
                    )
                },
                subtitle = {
                    Text("${incompleteTasks.size} to do \u00B7 ${completedTasks.size} completed")
                },
                navigationIcon = {
                    IconButton(onClick = { onNavigateBack() }, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    IconButton(
                        shapes = IconButtonDefaults.shapes(),
                        onClick = { showMenu = true },
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More options")
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            text = { Text("Delete Tag", color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                showDeleteDialog = true
                                showMenu = false
                            }
                        )
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.FolderDelete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            text = {
                                Text(
                                    "Delete Tag & Tasks",
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                showDeleteWithTasksDialog = true
                                showMenu = false
                            }
                        )
                    }
                }
            )
        }
    ) { padding ->
        if (incompleteTasks.isEmpty() && completedTasks.isEmpty()) {
            EmptyPage(
                icon = Icons.Outlined.CheckCircleOutline,
                text = "No tasks for this tag yet!\nAdd tasks using #$tagTitle",
                modifier = Modifier.padding(padding)
            )
        } else {
            val itemFadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            val itemPlacementSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
            val itemFadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(bottom = 88.dp)
            ) {
                if (incompleteTasks.isNotEmpty()) {
                    item(key = "header_todo") {
                        Text(
                            text = "To Do (${incompleteTasks.size})",
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .animateItem()
                        )
                    }
                    itemsIndexed(incompleteTasks, key = { _, task -> task.taskId }) { index, task ->
                        TaskView(
                            task = task,
                            onCheck = viewModel::checkTask,
                            onEdit = activityViewModel::editCreatedTask,
                            showFullDate = true,
                            shape = groupedItemShape(index, incompleteTasks.size),
                            modifier = Modifier
                                .padding(vertical = GroupedItemGap / 2)
                                .animateItem(
                                    fadeInSpec = itemFadeInSpec,
                                    placementSpec = itemPlacementSpec,
                                    fadeOutSpec = itemFadeOutSpec
                                )
                        )
                    }
                }

                if (completedTasks.isNotEmpty()) {
                    item(key = "header_completed") {
                        Text(
                            text = "Completed (${completedTasks.size})",
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .animateItem()
                        )
                    }

                    val completedReversed = completedTasks.asReversed()
                    itemsIndexed(completedReversed, key = { _, task -> task.taskId }) { index, task ->
                        TaskView(
                            task = task,
                            onCheck = viewModel::checkTask,
                            onEdit = activityViewModel::editCreatedTask,
                            showFullDate = true,
                            shape = groupedItemShape(index, completedReversed.size),
                            modifier = Modifier
                                .padding(vertical = GroupedItemGap / 2)
                                .animateItem(
                                    fadeInSpec = itemFadeInSpec,
                                    placementSpec = itemPlacementSpec,
                                    fadeOutSpec = itemFadeOutSpec
                                )
                        )
                    }
                }
            }
        }
    }

    if (showDeleteDialog) {
        DeleteConfirmationDialog(
            title = stringResource(Res.string.delete_tag_title),
            text = "Are you sure you want to delete #$tagTitle? Associated tasks will not be deleted.",
            confirmButtonText = stringResource(Res.string.delete_tag_confirm),
            onConfirm = {
                viewModel.onDelete()
                showDeleteDialog = false
                onNavigateBack()
            },
            onDismiss = { showDeleteDialog = false }
        )
    }

    if (showDeleteWithTasksDialog) {
        DeleteConfirmationDialog(
            title = stringResource(Res.string.delete_with_tasks_title),
            text = "Are you sure you want to delete #$tagTitle " +
                "and all associated tasks? This action cannot be undone.",
            confirmButtonText = stringResource(Res.string.delete_all_confirm),
            onConfirm = {
                viewModel.onDeleteWithTasks()
                showDeleteWithTasksDialog = false
                onNavigateBack()
            },
            onDismiss = { showDeleteWithTasksDialog = false }
        )
    }
}
