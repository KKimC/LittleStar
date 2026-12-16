package com.example.littlestar.feature.study

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.*
import androidx.navigation.compose.composable
import com.example.littlestar.core.design.components.PianoTopBar
import com.example.littlestar.core.navigation.Routes
import com.example.littlestar.domain.model.Stage
import com.example.littlestar.feature.scanner.ScannerScreen

enum class Tab(val title: String, val icon: ImageVector) {
    HOME("홈", Icons.Default.Home), MUSIC("악보", Icons.Default.LibraryMusic),
    LESSON("레슨", Icons.AutoMirrored.Filled.MenuBook), AUDIO("녹음", Icons.Default.GraphicEq),
    STATS("통계", Icons.Default.BarChart)
}

class StudyNavigation(private val nav: NavHostController, val phone: Boolean) {
    private val root = if (phone) Routes.PHONE_HOME else Routes.DASHBOARD
    fun go(tab: Tab) {
        if (tab == Tab.HOME) nav.popBackStack(root, false)
        else nav.navigate("study/${tab.name}") { popUpTo(root); launchSingleTop = true }
    }
    fun writeLesson() {
        go(Tab.LESSON)
        nav.currentBackStackEntry?.savedStateHandle?.set(OPEN_LESSON, true)
    }
    fun open(id: Long) = nav.navigate(if (phone) Routes.phoneSong(id) else Routes.sheetDetail(id))
    fun practice(id: Long) = nav.navigate(if (phone) Routes.phoneSong(id, true) else Routes.practiceViewer(id, true))
    // 시작 시 순서를 고정한다. 개별 곡 연습에는 루틴 정보를 넘기지 않는다.
    fun routine(ids: LongArray) {
        if (ids.isEmpty() || nav.currentDestination?.route != root) return
        practice(ids.first())
        nav.currentBackStackEntry?.savedStateHandle?.set(ROUTINE_IDS, ids)
    }
    fun scan() = nav.navigate(Routes.SCANNER)
    fun onScanned(id: Long) {
        val caller = nav.previousBackStackEntry
        if (caller?.arguments?.getString("section") == Tab.LESSON.name) {
            // 기존 레슨의 ViewModel을 유지한 채 새로 등록한 악보만 전달한다.
            caller.savedStateHandle[NEW_LESSON_SHEET] = id
            nav.popBackStack()
        } else {
            nav.navigate(if (phone) Routes.phoneSong(id) else Routes.sheetDetail(id)) {
                popUpTo(Routes.SCANNER) { inclusive = true }
            }
        }
    }
    fun append(id: Long) = nav.navigate(Routes.scannerAppend(id))
    fun replace(id: Long, page: Long) = nav.navigate("page/$id/$page")
    fun read(id: Long) = nav.navigate(Routes.practiceViewer(id))
    fun switchPaperSong(id: Long, ids: LongArray?) {
        nav.navigate(Routes.phoneSong(id, true)) { popUpTo(Routes.PHONE_SONG) { inclusive = true } }
        if (ids != null) nav.currentBackStackEntry?.savedStateHandle?.set(ROUTINE_IDS, ids)
    }
    fun switchSong(id: Long, ids: LongArray?) {
        nav.navigate(Routes.practiceViewer(id, true)) { popUpTo(Routes.PRACTICE_VIEWER) { inclusive = true } }
        if (ids != null) nav.currentBackStackEntry?.savedStateHandle?.set(ROUTINE_IDS, ids)
    }
    fun lake(view: String = "current") {
        nav.navigate(Routes.LAKE) { launchSingleTop = true }
        nav.currentBackStackEntry?.savedStateHandle?.set("lakeView", view)
    }
    fun settings() = nav.navigate(Routes.SETTINGS)
    fun syncSettings() {
        settings()
        nav.currentBackStackEntry?.savedStateHandle?.set(OPEN_SYNC, true)
    }
    fun trash() {
        nav.navigate("study/${Tab.MUSIC.name}")
        nav.currentBackStackEntry?.savedStateHandle?.set("openTrash", true)
    }
    fun back() { nav.popBackStack() }
}

val LocalStudyNav = staticCompositionLocalOf<StudyNavigation> { error("악보 탐색 경로가 없습니다.") }

@Composable
fun StudyBar(active: Tab = Tab.HOME) {
    val nav = LocalStudyNav.current
    val colors = MaterialTheme.colorScheme
    Column {
        HorizontalDivider(color = colors.outlineVariant)
        NavigationBar(containerColor = colors.surface, tonalElevation = 0.dp, windowInsets = WindowInsets(0)) {
            Tab.entries.forEach { tab ->
                NavigationBarItem(
                    colors = NavigationBarItemDefaults.colors(
                        indicatorColor = colors.primaryContainer,
                        selectedIconColor = colors.tertiary,
                        selectedTextColor = colors.tertiary,
                        unselectedIconColor = colors.onSurfaceVariant,
                        unselectedTextColor = colors.onSurfaceVariant,
                    ),
                    selected = active == tab,
                    onClick = { if (active != tab) nav.go(tab) },
                    icon = { Icon(tab.icon, null) },
                    label = { Text(tab.title) },
                )
            }
        }
    }
}

internal const val OPEN_SYNC = "openSync"
internal const val ROUTINE_IDS = "practiceRoutineIds"
private const val OPEN_LESSON = "openLessonEditor"
private const val NEW_LESSON_SHEET = "newLessonSheet"

fun NavGraphBuilder.studyGraph() {
    composable(Routes.LAKE) { entry ->
        com.example.littlestar.feature.lake.LakeScreen(entry.savedStateHandle["lakeView"] ?: "current")
    }
    composable(Routes.SCANNER) { entry ->
        val nav = LocalStudyNav.current
        ScannerScreen(onBack = nav::back, onSaved = nav::onScanned,
            sharedPdf = entry.savedStateHandle["sharedPdf"])
    }
    composable("page/{sheetId}/{page}", arguments = listOf(
        navArgument("sheetId") { type = NavType.LongType }, navArgument("page") { type = NavType.LongType },
    )) { entry ->
        val nav = LocalStudyNav.current
        ScannerScreen(onBack = nav::back, onSaved = { nav.back() },
            replaceSheetId = requireNotNull(entry.arguments).getLong("sheetId"),
            replacePageId = requireNotNull(entry.arguments).getLong("page"))
    }
    composable("study/{section}") { entry ->
        val tab = Tab.valueOf(requireNotNull(entry.arguments?.getString("section")))
        val nav = LocalStudyNav.current
        val vm = studyViewModel()
        val state by vm.state.collectAsState()
        val savedDraft by vm.draft.collectAsState()
        val draft = savedDraft.takeIf { tab == Tab.LESSON }
        if (tab == Tab.LESSON) {
            LaunchedEffect(entry) {
                if (entry.savedStateHandle.remove<Boolean>(OPEN_LESSON) == true) vm.startLesson()
            }
        }
        val pending by entry.savedStateHandle.getStateFlow(NEW_LESSON_SHEET, 0L).collectAsState()
        val scanned = state.byId[pending]
        LaunchedEffect(scanned?.id) {
            if (tab == Tab.LESSON && scanned != null) {
                vm.add(scanned, Stage.WORK)
                entry.savedStateHandle[NEW_LESSON_SHEET] = 0L
            }
        }
        Scaffold(
            topBar = { PianoTopBar(if (draft != null) "레슨 작성" else tab.title,
                onBack = if (draft != null) null else nav::back,
                onSettings = if (draft == null) nav::settings else null) },
            bottomBar = { if (draft == null) StudyBar(tab) },
        ) { inset ->
            Box(Modifier.padding(inset).fillMaxSize()) {
                when (tab) {
                    Tab.MUSIC -> StudyLibrary(state, vm, entry.savedStateHandle["openTrash"] ?: false)
                    Tab.LESSON -> LessonScreen(state, vm, draft)
                    Tab.AUDIO -> RecordingsScreen(state)
                    Tab.STATS -> StatisticsScreen(state)
                    Tab.HOME -> Unit
                }
            }
        }
    }
}
