package com.nexusai.ui.chat

import com.nexusai.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexusai.app.AppGraph
import com.nexusai.chat.Conversation
import com.nexusai.proactive.NudgeAction
import com.nexusai.proactive.NudgeLog
import com.nexusai.proactive.SentNudge
import com.nexusai.today.TodayTile
import com.nexusai.ui.home.NudgeCards
import com.nexusai.ui.theme.MonoStyle
import com.nexusai.ui.theme.PuIcons
import com.nexusai.ui.theme.pu
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId

/** A home quick action: tapping it puts [prompt] into the input. */
data class QuickAction(
    val label: String,
    val prompt: String,
    val icon: () -> ImageVector,
    val accent: Boolean = false,
    /** Board UnfoldedHome's one-row label. */
    val short: String = label,
)

val QUICK_ACTIONS get() = listOf(
    QuickAction(tr("Find nearby", "근처 찾기"), tr("Find a pharmacy that's open nearby", "근처에 문 연 약국 찾아줘"), { PuIcons.Pin }, accent = true, short = tr("Nearby", "근처")),
    QuickAction(tr("When to go?", "언제 나가?"), tr("I'm meeting at Gangnam Station at 7. When should I leave?", "7시에 강남역 약속인데 언제 나가야 돼?"), { PuIcons.Route }, short = tr("Directions", "길찾기")),
    QuickAction(tr("Find photos", "사진 찾기"), tr("Sort today's photos into folders by date", "오늘 찍은 사진 날짜별 폴더로 정리해줘"), { PuIcons.Photo }, short = tr("Photos", "사진")),
    QuickAction(tr("Sum up alerts", "알림 요약"), tr("Summarize my unread notifications", "안 읽은 알림 요약해줘"), { PuIcons.Lines }, short = tr("Alerts", "알림")),
    QuickAction(tr("Add event", "일정 넣기"), tr("Add a dentist appointment tomorrow at 3 PM", "내일 오후 3시 치과 일정 넣어줘"), { PuIcons.Calendar }, short = tr("Events", "일정")),
    QuickAction(tr("Tidy files", "파일 정리"), tr("Tidy up my Downloads folder", "다운로드 폴더 정리해줘"), { PuIcons.Folder }, short = tr("Files", "파일")),
)

/** From this width the home takes board UnfoldedHome's layout (the unfolded two-pane chat column). */
private val WIDE_HOME = 520.dp

/**
 * Board Main (and UnfoldedHome when wide): date line, title, the nudge cards, the "오늘 챙길 것" tiles, 바로 해보기, and
 * the latest conversation. Without nudges and tiles it is the plain home.
 */
@Composable
fun HomeContent(
    latest: Conversation?,
    onQuickAction: (QuickAction) -> Unit,
    onContinue: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** TodaySummary's tiles; empty draws none. */
    tiles: List<TodayTile> = emptyList(),
    tileActions: TodayTileActions = TodayTileActions(),
    /** The nudge log ("알아서 챙기기"); the pending, unexpired ones show as cards above the tiles. */
    nudgeLog: List<SentNudge> = emptyList(),
    onNudgeAction: (SentNudge, NudgeAction) -> Unit = { _, _ -> },
    onNudgeClose: (SentNudge) -> Unit = {},
    onOpenHub: (() -> Unit)? = null,
    onOpenVoice: (() -> Unit)? = null,
) {
    val c = pu
    val scope = rememberCoroutineScope()
    val appLanguage by AppGraph.settings.appLanguage.collectAsState(initial = "auto")
    val zone = remember { ZoneId.systemDefault() }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000L - value % 60_000L)
        }
    }
    BoxWithConstraints(modifier) {
        val wide = maxWidth >= WIDE_HOME
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (wide) 18.dp else 22.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = if (wide) 18.dp else 30.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(homeDateLine(now, zone), style = MonoStyle, fontSize = 12.5.sp, color = c.textSub)
                Text(
                    tr("What can I do for you?", "무엇을 도와드릴까요?", "O que posso fazer por você?"),
                    fontSize = if (wide) 30.sp else 28.sp,
                    lineHeight = if (wide) 38.sp else 36.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.4).sp,
                    color = c.text,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                )
                Text(
                    tr("Ask a question, start a project or set up an automation.", "질문하거나 프로젝트를 시작하거나 자동화를 설정해 보세요.", "Faça uma pergunta, comece um projeto ou configure uma automação."),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = c.textSub,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                )
                if (onOpenHub != null && onOpenVoice != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onOpenHub, modifier = Modifier.weight(2f)) {
                            Text(tr("Open tools hub", "도구 허브 열기", "Abrir central de ferramentas"), textAlign = TextAlign.Center)
                        }
                        OutlinedButton(onClick = onOpenVoice, modifier = Modifier.weight(1f)) {
                            Icon(PuIcons.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(tr("Voice", "음성", "Voz"), Modifier.padding(start = 6.dp))
                        }
                    }
                }
                Text(
                    tr("Interface language", "앱 언어", "Idioma da interface"),
                    fontSize = 12.sp,
                    color = c.textSub,
                    textAlign = TextAlign.Center,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "auto" to tr("Automatic", "자동", "Automático"),
                        "pt" to "Português",
                        "en" to "English",
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = appLanguage == value,
                            onClick = { scope.launch { AppGraph.settings.setAppLanguage(value) } },
                            label = { Text(label) },
                        )
                    }
                }
            }

            val nudges = remember(nudgeLog, now) { NudgeLog.active(nudgeLog, now) }
            if (nudges.isNotEmpty() || tiles.isNotEmpty()) {
                Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("Today", "오늘 챙길 것", "Hoje"), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                }
            }

            if (nudges.isNotEmpty()) NudgeCards(nudges, now, onNudgeAction, onNudgeClose)

            if (tiles.isNotEmpty()) {
                if (wide) TodayTilesWide(tiles, tileActions) else TodayTiles(tiles, tileActions)
            }

            if (wide) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (qa in QUICK_ACTIONS) QuickTile(qa, Modifier.weight(1f).fillMaxHeight(), label = qa.short) { onQuickAction(qa) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("Suggestions", "바로 해보기", "Sugestões"), Modifier.padding(horizontal = 4.dp), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = c.textSub)
                    for (row in QUICK_ACTIONS.chunked(3)) {
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (qa in row) QuickTile(qa, Modifier.weight(1f).fillMaxHeight()) { onQuickAction(qa) }
                        }
                    }
                }
            }

            if (latest != null) {
                Column {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clickable(role = Role.Button) { onContinue(latest.id) }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            buildAnnotatedString {
                                withStyle(androidx.compose.ui.text.SpanStyle(color = c.textSub)) { append(tr("Continue · ", "이어서 · ")) }
                                append(latest.title.ifBlank { tr("New chat", "새 대화") })
                            },
                            Modifier.weight(1f),
                            fontSize = 14.sp,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(relativeDay(latest.updatedAt, now, zone), style = MonoStyle, fontSize = 12.5.sp, color = c.textSub)
                    }
                }
            }
        }
    }
}

/** 78dp tall while its label fits on one line; a label that does not fit wraps and the tile grows, never clips. */
@Composable
private fun QuickTile(qa: QuickAction, modifier: Modifier, label: String = qa.label, onClick: () -> Unit) {
    val c = pu
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .heightIn(min = 78.dp)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape)
            .clickable(role = Role.Button, onClickLabel = tr("Put an example in the input", "입력창에 예시 넣기"), onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(qa.icon(), null, tint = if (qa.accent) c.accent else c.text, modifier = Modifier.size(22.dp))
        Text(label, Modifier.padding(top = 4.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.text)
    }
}
