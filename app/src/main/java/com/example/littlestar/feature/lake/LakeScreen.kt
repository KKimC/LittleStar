package com.example.littlestar.feature.lake

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import com.example.littlestar.domain.lake.*
import com.example.littlestar.domain.model.*
import com.example.littlestar.feature.study.LocalStudyNav
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight

internal fun LocalDate.label() = format(DateTimeFormatter.ofPattern("M월 d일 EEEE", Locale.KOREAN))
internal fun YearMonth.label() = "${year}년 ${monthValue}월"
internal fun Long.clockTime() = Instant.ofEpochMilli(this).atZone(lakeZone).format(DateTimeFormatter.ofPattern("HH:mm"))

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = rounded, color = surface, contentColor = ink, border = BorderStroke(1.dp, rim)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}
@Composable
internal fun Heading(text: String) = Text(text, Modifier.semantics { heading() }, color = ink,
    fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
@Composable
internal fun Detail(text: String) = Text(text, color = mist, style = MaterialTheme.typography.bodyMedium)

@Composable
internal fun Action(text: String, onClick: () -> Unit) {
    TextButton(onClick, Modifier.heightIn(min = 48.dp)) { Text(text, color = frost) }
}

@Composable
internal fun LakeScreen(initial: String) {
    val vm = lakeViewModel()
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) vm.stop()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); vm.stop() }
    }
    val current by vm.archive.collectAsState()
    val message by vm.message.collectAsState()
    val level by vm.lake.level.collectAsState()
    val nav = LocalStudyNav.current
    MaterialTheme(colorScheme = darkColorScheme(primary = frost, onPrimary = night, surface = night,
        onSurface = ink, onSurfaceVariant = mist, primaryContainer = rim, onPrimaryContainer = frost,
        outline = mist, outlineVariant = rim, background = night, onBackground = ink)) {
        Surface(Modifier.fillMaxSize(), color = night) {
            val a = current
            if (a == null) Box(contentAlignment = Alignment.Center) { Text("기록을 불러오는 중이에요") }
            else LakePages(vm, a, level, initial, nav::back)
        }
        if (message != null) AlertDialog({ vm.message.value = null }, title = { Text("별빛 호수") },
            text = { Text(message.orEmpty()) }, confirmButton = { Action("확인") { vm.message.value = null } })
    }
}

@Composable
private fun LakePages(vm: LakeViewModel, a: LakeArchive, level: Int, initial: String, exit: () -> Unit) {
    var monthKey by rememberSaveable { mutableStateOf((if (initial == "previous") a.month.minusMonths(1) else a.month).toString()) }
    val month = YearMonth.parse(monthKey)
    val sky = remember(a, month) { a.sky(month) }
    var page by rememberSaveable { mutableIntStateOf(if (initial == "week") 4 else 0) }
    var song by rememberSaveable { mutableStateOf<Long?>(null) }
    var selected by rememberSaveable(monthKey) { mutableStateOf<Long?>(null) }
    var candidates by remember { mutableStateOf(emptyList<LocalDate>()) }
    var naming by rememberSaveable { mutableStateOf(false) }
    val dates = remember(a, month) { a.calendar.filter { YearMonth.from(it) == month } }
    val date = selected?.let(LocalDate::ofEpochDay)?.takeIf { it in dates } ?: sky.dates.lastOrNull() ?: dates.firstOrNull()
    val tabs = listOf("밤하늘", "연간 보기", "컬렉션", "곡의 여정", "리포트")
    val allowed = when (level) { 1 -> listOf(0); 2 -> listOf(0, 3); 3 -> listOf(0, 1, 2, 3); else -> tabs.indices.toList() }
    val scroll = rememberScrollState()
    val left = rememberScrollState()
    fun openMonth(value: YearMonth) {
        monthKey = value.toString()
        selected = null
        song = null
        page = 0
    }
    fun openDate(value: LocalDate) {
        openMonth(YearMonth.from(value))
        selected = value.toEpochDay()
    }
    fun back() {
        when {
            song != null -> song = null
            page != 0 -> page = 0
            selected != null -> selected = null
            else -> exit()
        }
    }
    BackHandler { back() }
    DisposableEffect(page, monthKey, selected, song) { onDispose { vm.stop() } }
    LaunchedEffect(page, monthKey, selected, song) { scroll.scrollTo(0) }
    val wide = LocalConfiguration.current.screenWidthDp >= 840 && LocalDensity.current.fontScale < 1.7f
    Column(Modifier.safeDrawingPadding().padding(horizontal = if (wide) 24.dp else 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로가기") }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                for (i in allowed) {
                    val active = page == i && song == null
                    TextButton({ page = i; song = null; selected = null }, Modifier.heightIn(min = 48.dp)
                        .semantics { this.selected = active }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text(tabs[i], color = if (active) gold else mist)
                    }
                }
            }
        }
        HorizontalDivider(color = rim)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            val scene: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton({ openMonth(month.minusMonths(1)) }) { Icon(Icons.Default.ChevronLeft, "이전 달") }
                    Text(month.label(), fontWeight = FontWeight.Bold)
                    IconButton({ openMonth(month.plusMonths(1)) }, enabled = month < a.month) {
                        Icon(Icons.Default.ChevronRight, "다음 달")
                    }
                }
                if (level >= 2) {
                    Scene(sky, Modifier.fillMaxWidth().height((if (wide) 424.dp else 318.dp) +
                            140.dp * (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)),
                        when {
                            sky.count == 0 -> "이달의 호수"
                            sky.complete -> "열두 별이 이은 밤  ·  물결 ${sky.count - 12}개"
                            else -> "별을 눌러 그날의 연주를 열어 보세요"
                        }, date, select = { if (it.size == 1) openDate(it.first()) else candidates = it })
                    if (sky.count > 0) FlowRow {
                        Action("이름 붙이기") { naming = true }
                        if (a.months[month.minusYears(1)] != null) Action("작년 같은 달") { openMonth(month.minusYears(1)) }
                    }
                }
            }
            if (wide && page == 0) Column(Modifier.weight(.51f).verticalScroll(left)) { scene() }
            Column(Modifier.weight(if (wide && page == 0) .49f else 1f).verticalScroll(scroll).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val music = a.state.byId[song]
                when {
                    music != null -> Journey(vm, a, music, ::openDate)
                    page == 1 -> Yearbook(a, month, wide, ::openMonth)
                    page == 2 -> Collection(a, ::openMonth, ::openDate)
                    page == 3 -> Books(a, wide) { song = it }
                    page == 4 -> Reports(vm, a, initial == "week", ::openDate)
                    else -> {
                        if (!wide && selected == null) scene()
                        if (!wide && selected != null) Action("‹  ${month.label()} 밤하늘") { selected = null }
                        if (date != null) DayDetails(vm, a, date, { song = it }) { selected = null }
                        else {
                            Heading("이달의 호수")
                            if (a.calendar.isEmpty()) {
                                val sample = remember(month) {
                                    a.atlas.project(month, listOf(3, 12, 27).map {
                                        LakeDay(month.atDay(it), 60_000, emptyMap(), emptyList(), false, false)
                                    })
                                }
                                Panel {
                                    Stars(sample, Modifier.fillMaxWidth().height(100.dp))
                                    Detail("예시 · 연습한 세 날")
                                    Text("하루에 별 하나")
                                    Detail("피아노를 1분 이상 친 날마다 호수 위에 별이 떠요. 쉬는 날에도 지난 별은 그대로 남아요.")
                                    Action("내 루틴으로 돌아가기", exit)
                                }
                            } else Detail("이 달에는 아직 남긴 기록이 없어요.")
                        }
                        if (dates.isNotEmpty()) Heading("날짜 목록")
                        for (d in dates) {
                            val day = a.byDate[d]
                            val names = day?.songs?.keys?.mapNotNull { a.state.byId[it]?.title }?.joinToString(", ").orEmpty()
                            val description = "${d.year}년 ${d.label()}  ·  ${duration(day?.net ?: 0)}" +
                                if (a.audio[d] != null) "  ·  녹음 ${a.audio[d]?.size}개" else ""
                            Surface({ openDate(d) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics {
                                this.selected = date == d
                                contentDescription = "$description $names"
                            }, color = if (date == d) rim else surface, shape = rounded) {
                                Text((if (day?.star == true) "✦  " else "") + description, Modifier.padding(14.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
    if (candidates.isNotEmpty()) AlertDialog({ candidates = emptyList() }, title = { Text("날짜 선택") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            candidates.forEach { d -> Action(d.label()) { openDate(d); candidates = emptyList() } }
        } }, confirmButton = { Action("닫기") { candidates = emptyList() } })
    if (naming) {
        var text by rememberSaveable { mutableStateOf(a.meta["name-$month"]?.title.orEmpty()) }
        val valid = remember(text) {
            val it = android.icu.text.BreakIterator.getCharacterInstance()
            it.setText(text.trim())
            generateSequence { it.next().takeUnless { p -> p == android.icu.text.BreakIterator.DONE } }.take(25).count() <= 24
        }
        AlertDialog({ naming = false }, title = { Text("별자리 이름") }, text = {
            OutlinedTextField(text, { text = it }, label = { Text("${sky.shape} · 최대 24자") }, singleLine = true, isError = !valid)
        }, confirmButton = { TextButton({ vm.save { vm.lake.title(month, text) }; naming = false }, enabled = valid) {
            Text("저장")
        } }, dismissButton = { Action("그대로 간직하기") { naming = false } })
    }
}
