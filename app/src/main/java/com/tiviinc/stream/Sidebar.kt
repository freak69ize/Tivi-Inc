package com.tiviinc.stream

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MenuIcon(id: Int, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(26.dp)) {
        val s = size.minDimension
        // Stroke width in proportion to size (like the outline icons in the design)
        val sw = Stroke(width = maxOf(1.4.dp.toPx(), s * 0.085f), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = sw.width
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(x1 * s, y1 * s), Offset(x2 * s, y2 * s), strokeWidth = w, cap = StrokeCap.Round)
        fun rect(x: Float, y: Float, rw: Float, rh: Float, r: Float) =
            drawRoundRect(color, topLeft = Offset(x * s, y * s), size = Size(rw * s, rh * s), cornerRadius = CornerRadius(r * s), style = sw)
        // Icons as in the design draft (outline style)
        when (id) {
            0 -> { // Home: house
                val p = Path().apply {
                    moveTo(.12f * s, .5f * s); lineTo(.5f * s, .15f * s); lineTo(.88f * s, .5f * s)
                    moveTo(.22f * s, .44f * s); lineTo(.22f * s, .86f * s); lineTo(.78f * s, .86f * s); lineTo(.78f * s, .44f * s)
                }
                drawPath(p, color, style = sw)
            }
            1 -> { // Movies: film strip
                rect(.14f, .14f, .72f, .72f, .1f)
                line(.32f, .14f, .32f, .86f); line(.68f, .14f, .68f, .86f)
                line(.14f, .38f, .32f, .38f); line(.14f, .62f, .32f, .62f)
                line(.68f, .38f, .86f, .38f); line(.68f, .62f, .86f, .62f)
            }
            2 -> { // Series: clapperboard
                rect(.12f, .38f, .76f, .48f, .08f)
                val p = Path().apply {
                    moveTo(.12f * s, .38f * s); lineTo(.16f * s, .2f * s); lineTo(.86f * s, .12f * s); lineTo(.88f * s, .3f * s); close()
                }
                drawPath(p, color, style = sw)
                line(.36f, .17f, .42f, .34f); line(.6f, .14f, .66f, .32f)
            }
            3 -> { // Live TV: television with antenna
                rect(.1f, .3f, .8f, .56f, .1f)
                line(.34f, .12f, .5f, .3f); line(.66f, .12f, .5f, .3f)
            }
            4 -> { // Search: magnifying glass
                drawCircle(color, radius = .26f * s, center = Offset(.44f * s, .44f * s), style = sw)
                line(.63f, .63f, .86f, .86f)
            }
            5 -> { // Settings: gear
                val c = Offset(.5f * s, .5f * s)
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0)
                    val cx = kotlin.math.cos(a).toFloat(); val cy = kotlin.math.sin(a).toFloat()
                    drawLine(color, Offset(c.x + cx * .3f * s, c.y + cy * .3f * s), Offset(c.x + cx * .4f * s, c.y + cy * .4f * s), strokeWidth = w * 1.5f, cap = StrokeCap.Round)
                }
                drawCircle(color, radius = .27f * s, center = c, style = sw)
                drawCircle(color, radius = .1f * s, center = c, style = sw)
            }
            6 -> { // EPG: list with dots
                for (y in listOf(.26f, .5f, .74f)) {
                    drawCircle(color, radius = .055f * s, center = Offset(.18f * s, y * s))
                    line(.34f, y, .88f, y)
                }
            }
            7 -> { // Favorites: heart
                val p = Path().apply {
                    moveTo(.5f * s, .84f * s)
                    cubicTo(.08f * s, .56f * s, .06f * s, .2f * s, .3f * s, .18f * s)
                    cubicTo(.42f * s, .17f * s, .48f * s, .26f * s, .5f * s, .32f * s)
                    cubicTo(.52f * s, .26f * s, .58f * s, .17f * s, .7f * s, .18f * s)
                    cubicTo(.94f * s, .2f * s, .92f * s, .56f * s, .5f * s, .84f * s)
                    close()
                }
                drawPath(p, color, style = sw)
            }
            8 -> { // My List: bookmark
                val p = Path().apply {
                    moveTo(.26f * s, .12f * s); lineTo(.74f * s, .12f * s); lineTo(.74f * s, .88f * s)
                    lineTo(.5f * s, .68f * s); lineTo(.26f * s, .88f * s); close()
                }
                drawPath(p, color, style = sw)
            }
            9 -> { // History: clock with hands
                drawCircle(color, radius = .38f * s, center = Offset(.5f * s, .5f * s), style = sw)
                line(.5f, .5f, .5f, .28f)
                line(.5f, .5f, .66f, .6f)
            }
            10 -> { // Sport: ball with seams
                val c = Offset(.5f * s, .5f * s)
                drawCircle(color, radius = .36f * s, center = c, style = sw)
                drawArc(color, 200f, 140f, false, topLeft = Offset(.14f * s, .02f * s), size = Size(.72f * s, .5f * s), style = sw)
                drawArc(color, 20f, 140f, false, topLeft = Offset(.14f * s, .48f * s), size = Size(.72f * s, .5f * s), style = sw)
            }
            11 -> { // Downloads: arrow down into a tray
                line(.5f, .12f, .5f, .6f)
                line(.3f, .42f, .5f, .62f); line(.7f, .42f, .5f, .62f)
                val p = Path().apply {
                    moveTo(.14f * s, .6f * s); lineTo(.14f * s, .86f * s); lineTo(.86f * s, .86f * s); lineTo(.86f * s, .6f * s)
                }
                drawPath(p, color, style = sw)
            }
            12 -> { // Archive: clock with a counter-clockwise arc
                drawArc(color, 60f, 280f, false, topLeft = Offset(.14f * s, .14f * s), size = Size(.72f * s, .72f * s), style = sw)
                line(.5f, .5f, .5f, .3f)
                line(.5f, .5f, .64f, .58f)
                line(.18f, .3f, .24f, .5f); line(.18f, .3f, .38f, .34f)
            }
            13 -> { // Discover (T-275e): a large and a small four-point sparkle, outline (as AIcon.Sparkle, drawn as a line)
                fun star(cx: Float, cy: Float, r: Float, k: Float) = Path().apply {
                    moveTo(cx * s, (cy - r) * s); lineTo((cx + k) * s, (cy - k) * s); lineTo((cx + r) * s, cy * s)
                    lineTo((cx + k) * s, (cy + k) * s); lineTo(cx * s, (cy + r) * s); lineTo((cx - k) * s, (cy + k) * s)
                    lineTo((cx - r) * s, cy * s); lineTo((cx - k) * s, (cy - k) * s); close()
                }
                drawPath(star(.42f, .44f, .32f, .09f), color, style = sw)
                drawPath(star(.78f, .78f, .12f, .035f), color, style = sw)
            }
            20 -> { // External movies: folder
                val p = Path().apply {
                    moveTo(.16f * s, .3f * s); lineTo(.38f * s, .3f * s); lineTo(.46f * s, .4f * s); lineTo(.84f * s, .4f * s)
                    lineTo(.84f * s, .78f * s); lineTo(.16f * s, .78f * s); close()
                }
                drawPath(p, color, style = sw)
            }
            else -> {
                for (y in listOf(.26f, .5f, .74f)) line(.12f, y, .88f, y)
            }
        }
    }
}

// Sidebar: with "always with text" the bar stays open. Otherwise the thin icon rail is not shown.
// Focus (Back, or Left on the Live TV groups column) opens the full bar with labels over the content.
private val SidebarBg: Color get() = lerp(Look.bg, Color.Black, 0.25f)
private val SidebarInk = Tok.TextMid

/** Position and style of the sidebar (round 20): left, right or top; icons only or always with text. */
object SidebarPrefs {
    const val LEFT = 0
    const val RIGHT = 1
    const val TOP = 2
    val POS_NAMES = listOf("Links", "Rechts", "Oben")
    var pos by mutableIntStateOf(LEFT)
        private set
    /** Always with text (otherwise icons only, texts when entering). */
    var labels by mutableStateOf(false)
        private set

    fun init(c: android.content.Context) {
        val p = Profiles.sp(c, "ipvio_side")
        pos = p.getInt("pos", LEFT).coerceIn(LEFT, TOP)
        labels = p.getBoolean("labels", false)
    }

    fun set(c: android.content.Context, pos: Int = this.pos, labels: Boolean = this.labels) {
        this.pos = pos.coerceIn(LEFT, TOP); this.labels = labels
        Profiles.sp(c, "ipvio_side").edit().putInt("pos", this.pos).putBoolean("labels", labels).apply()
    }

    /** Open width of the bar (issue #283), set by [Sidebar] from the longest entry. */
    var openW: androidx.compose.ui.unit.Dp by mutableStateOf(dpx(250))
        private set

    fun updateOpenW(w: androidx.compose.ui.unit.Dp) { openW = w }

    fun align(): Alignment = when (pos) { RIGHT -> Alignment.CenterEnd; TOP -> Alignment.TopCenter; else -> Alignment.CenterStart }
}

/**
 * Left bar, icons-only (the default): nothing is drawn until [revealed].
 * Left at the left edge of any page calls [open]. Right while the bar has focus calls [hide].
 */
object SidebarRail {
    var revealed by mutableStateOf(false)
        private set

    fun hidden(): Boolean = SidebarPrefs.pos == SidebarPrefs.LEFT && !SidebarPrefs.labels

    fun open() { if (hidden()) revealed = true }

    fun open(focus: FocusRequester) {
        if (hidden()) revealed = true else runCatching { focus.requestFocus() }
    }

    fun hide() { revealed = false }
}

/**
 * Hidden left rail, every page: Left opens the labeled sidebar when the cursor cannot move further left.
 * Left that still has a target inside the page is unchanged. Right closes the bar while it is open
 * (handled on the bar itself, so it does not steal Right from the page).
 */
@Composable
fun Modifier.sidebarDpad(): Modifier {
    val fm = LocalFocusManager.current
    return this.onKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown || e.nativeKeyEvent.repeatCount != 0) return@onKeyEvent false
        if (!SidebarRail.hidden() || ViewLive.active || SidebarRail.revealed) return@onKeyEvent false
        if (e.key != Key.DirectionLeft) return@onKeyEvent false
        if (fm.moveFocus(FocusDirection.Left)) true
        else {
            SidebarRail.open()
            true
        }
    }
}

/** Height of the bar at the top. */
val TopBarH: androidx.compose.ui.unit.Dp get() = dpx(68)

/** Space for the sidebar at the content (left, right or top). The hidden left icon rail reserves nothing. */
fun Modifier.sidebarPad(): Modifier = when (SidebarPrefs.pos) {
    SidebarPrefs.RIGHT -> this.padding(end = DS.SidebarW)
    SidebarPrefs.TOP -> this.padding(top = TopBarH)
    else -> if (SidebarPrefs.labels) this.padding(start = DS.SidebarW) else this
}

/** Distance from the left to the content (only with the labeled bar on the left). */
val SideStart: androidx.compose.ui.unit.Dp get() = if (SidebarPrefs.pos == SidebarPrefs.LEFT && SidebarPrefs.labels) DS.SidebarW else 0.dp

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Sidebar(tab: Int, onTab: (Int) -> Unit, modifier: Modifier, activeFocus: FocusRequester, onFocusIn: (Boolean) -> Unit) {
    var focusIn by remember { mutableStateOf(false) }   // = the sidebar has focus
    var heldFocus by remember { mutableStateOf(false) }
    val pos = SidebarPrefs.pos
    val fm = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    // Issue #283: the open width follows the longest entry (bold, the widest case), measured with the entries' font size
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = TextStyle(fontSize = spx(19), fontWeight = FontWeight.Bold)
    // Issue #331: right-to-left languages show translated labels, so their translations are measured (see SidebarWidthLogic)
    val langCode = Lang.code()
    val sideLabel = Devine.sidebarName()
    val longestLabelDp = remember(textMeasurer, density, Design.k, langCode, sideLabel) {
        val labels = SidebarWidthLogic.labelsToMeasure(MENU_LABELS + "Handy-Suche", langCode) { Lang.tr(it) } + sideLabel
        val px = labels.maxOf { textMeasurer.measure(it, labelStyle, maxLines = 1).size.width }
        with(density) { px.toDp().value }
    }
    LaunchedEffect(longestLabelDp, Design.k) {
        SidebarPrefs.updateOpenW(SidebarWidthLogic.openWidthDp(longestLabelDp, Design.k).dp)
    }
    val ctx = LocalContext.current
    val touch = isTouch()
    // T-275e: Discover has its own gate on top of menu_hidden (on: shown; off: hidden, or dimmed with "Off" by the user's
    // choice). Read again when a Discover switch changes, the profile changes or another area opens (e.g. after a key was added).
    val discover = remember(DiscoverGate.version, Profiles.active, tab) { discoverEntry(ctx) }
    // T-052a: the Downloads entry is shown only when at least one download exists
    val visible = DiscoverMenuLogic.gate(
        AppSettings.menuOrder.filter { it !in AppSettings.menuHidden && (it != MenuLogic.DOWNLOADS || DownloadStore.hasAny(ctx)) },
        discover
    )
    val entries = sidebarWithExternal(visible)
    val dimmedId = if (discover == DiscoverMenuLogic.Entry.DIMMED) MenuLogic.DISCOVER else -1
    val activeVisible = tab in entries
    val anchorId = if (tab in entries) tab else entries.firstOrNull()
    val railHidden = SidebarRail.hidden()
    val forceOpen = railHidden && SidebarRail.revealed
    // Hidden left rail: open straight to the labeled width. Other positions keep the 1.5.8 rule
    // (no self-open before the first key, and not while the View live preview is up).
    val opened = if (railHidden) (focusIn || forceOpen) && !ViewLive.active
        else focusIn && StartKeys.pressed && !ViewLive.active
    val expanded = SidebarPrefs.labels || opened
    // Back into the content: the direction away from the bar
    val outKey = when (pos) { SidebarPrefs.RIGHT -> Key.DirectionLeft; SidebarPrefs.TOP -> Key.DirectionDown; else -> Key.DirectionRight }
    val onPick: (Int) -> Unit = { id ->
        AppNav.focusTab = id
        HeaderFocus.returnTo = null
        SidebarReturn.memory.reset()   // T-228: a new screen or tab has nothing to go back to
        onTab(id)
        scope.launch {
            delay(200)
            // As long as the sidebar still has the focus, keep trying: first the content's target,
            // then "into the content". A single attempt fails if the list is still loading.
            var n = 0
            while (focusIn && n < 14) {
                val ok = ContentFocus.tab == id && runCatching { ContentFocus.req.requestFocus() }.getOrDefault(false)
                if (ok) AppNav.focusTab = -1
                if (!ok && n >= 4) runCatching {
                    fm.moveFocus(when (pos) { SidebarPrefs.RIGHT -> FocusDirection.Left; SidebarPrefs.TOP -> FocusDirection.Down; else -> FocusDirection.Right })
                }
                delay(100)
                n++
            }
        }
    }
    val group = Modifier
        .focusProperties { enterTo { if (activeVisible) activeFocus else FocusRequester.Default } }
        // Back to the last selected element in the content (not to the element next to the menu entry).
        // T-228 (A6): first the element the cursor came from (lists, grids, rows, settings pages: SidebarReturn), then the
        // element remembered by trackFocus(), then the screen's content target; else the key goes on to the default search.
        .onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key == outKey && ev.nativeKeyEvent.repeatCount == 0) {
                val moved = SidebarReturnLogic.firstThatWorks(
                    listOf({ SidebarReturn.restore() }, { ContentMemory.restore() }, { runCatching { ContentFocus.req.requestFocus() }.getOrDefault(false) }),
                    cursorLeftSidebar = { !focusIn }
                )
                // Hidden left rail: Right always leaves the bar, on every page, even when the page has no target yet.
                if (railHidden) {
                    if (!moved) runCatching { fm.moveFocus(FocusDirection.Right) }
                    SidebarRail.hide()
                    true
                } else moved
            } else false
        }
        .focusGroup()
        .onFocusChanged {
            val has = it.hasFocus
            if (has && !focusIn) SidebarReturn.memory.sidebarEntered(Calm.keyCount)
            focusIn = has
            onFocusIn(has)
            // The hidden rail composes only while opening. Ignore the first hasFocus=false, before the request lands.
            if (has) heldFocus = true
            else if (heldFocus && railHidden) { heldFocus = false; SidebarRail.hide() }
        }

    // Revealed on this frame: the items exist after this composition, so focus can move onto the labeled bar.
    LaunchedEffect(forceOpen) {
        if (!forceOpen) return@LaunchedEffect
        var ok = false
        repeat(16) {
            ok = runCatching { activeFocus.requestFocus() }.getOrDefault(false)
            if (ok) return@LaunchedEffect
            delay(40)
        }
        if (!ok) SidebarRail.hide()
    }

    if (pos == SidebarPrefs.TOP) {
        // Bar at the top: icons with text side by side
        Row(
            modifier.fillMaxWidth().height(TopBarH).background(SidebarBg)
                .drawBehind { drawLine(DS.Hairline, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), 1f) }
                .then(group)
                // Many menu entries: the bar can be shifted sideways (the selected entry moves into view)
                .horizontalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(horizontal = dpx(28)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dpx(8))
        ) {
            Box(Modifier.size(dpx(40)), contentAlignment = Alignment.Center) { BrandMark(Modifier.fillMaxSize()) }
            Spacer(Modifier.width(dpx(18)))
            entries.forEach { id ->
                SideItem(id, if (id == Devine.TAB) Devine.sidebarName() else MENU_LABELS[id], id == tab, true, if (id == anchorId) Modifier.focusRequester(activeFocus) else Modifier, horizontal = true, dimmed = id == dimmedId) { onPick(id) }
            }
            if (!touch) PhoneSearchItem(true, Modifier, horizontal = true)   // T-224d: no phone-search entry on touch (H2)
        }
        return
    }

    // Default left bar: no always-visible icon rail. The labeled bar is composed only after it is opened.
    if (railHidden && !forceOpen && !focusIn) return

    val right = pos == SidebarPrefs.RIGHT
    // T-353: the physical side (Arabic and Hebrew mirror the layout, so the bar at the start edge is on the right)
    val physRight = SidebarWidthLogic.sideOnRight(right, SidebarWidthLogic.isRtl(Lang.code()))
    val w by animateDpAsState(if (expanded) DS.SidebarOpenW else DS.SidebarCollapsedW, if (Look.motion == 0) snap() else tween(220), label = "sideW")
    BoxWithConstraints(modifier.fillMaxHeight()) {
        // T-334: on TV all entries must fit without scrolling: smaller item height and gap when the column is too short
        val fit = if (touch) SidebarFitLogic.STEPS.first() else SidebarFitLogic.choose(maxHeight.value / Design.k, entries.size)
        // Expanded (only with "icons only"): darken the content behind so the texts are well readable
        if (opened && !SidebarPrefs.labels) Box(
            Modifier.width(w + dpx(260)).fillMaxHeight().align(if (right) Alignment.CenterEnd else Alignment.CenterStart)
                .background(
                    if (physRight) Brush.horizontalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.7f), 1f to Color.Black.copy(alpha = 0.95f))
                    else Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.95f), 0.55f to Color.Black.copy(alpha = 0.7f), 1f to Color.Transparent)
                )
        )
        Column(
            Modifier.width(w).fillMaxHeight().align(if (right) Alignment.CenterEnd else Alignment.CenterStart)
                .background(SidebarBg)
                .drawBehind {
                    val x = if (physRight) 0f else size.width - 1f
                    drawLine(DS.Hairline, Offset(x, 0f), Offset(x, size.height), 1f)
                }
                .then(group)
                .padding(start = dpx(16), end = dpx(16), top = dpx(40))
        ) {
            SidebarWordmark()
            Spacer(Modifier.height(dpx(8)))
            // T-224d (H2): on touch the entries scroll (all of them are about 830 design px, a phone has about 750) and the
            // phone-search entry is left out; TV keeps the fixed column with the entry at the very bottom
            Column(
                (if (touch) Modifier.weight(1f).verticalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier),
                verticalArrangement = Arrangement.spacedBy(dpx(fit.gap))
            ) {
                entries.forEach { id ->
                    SideItem(id, if (id == Devine.TAB) Devine.sidebarName() else MENU_LABELS[id], id == tab, expanded, if (id == anchorId) Modifier.focusRequester(activeFocus) else Modifier, dimmed = id == dimmedId, itemH = fit.itemH) { onPick(id) }
                }
                if (touch) Spacer(Modifier.height(dpx(22)))
            }
            if (!touch) {
                // At the very bottom: phone search (QR code), so you can type on the phone instead of with the remote
                Spacer(Modifier.weight(1f))
                PhoneSearchItem(expanded, Modifier.padding(bottom = dpx(SidebarFitLogic.FOOTER_PAD)), itemH = fit.itemH)
            }
        }
    }
}

/**
 * Centered TI logo above Home. Plays the GIF's own frames. No extra motion.
 *
 * Previous text wordmark, kept so it can be restored:
 * BoxWithConstraints(Modifier.fillMaxWidth().height(dpx(76)), contentAlignment = Alignment.Center) measured
 * "Tivi-Inc" in FontWeight.Black, starting at 56 dp and shrinking by 2 dp until it fit the bar (floor 18 dp).
 * Then a Row: Text("Tivi", Color.White, that size, FontWeight.Black, raw = true) and
 * Text("-Inc", Accent1, that size, FontWeight.Black, raw = true).
 */
@Composable
private fun SidebarWordmark() {
    Box(Modifier.fillMaxWidth().height(dpx(76)), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(R.drawable.ti_mark),
            contentDescription = null,
            modifier = Modifier.fillMaxHeight().aspectRatio(1f),
            contentScale = ContentScale.Fit
        )
    }
}

/** Animated TI mark for the sidebar. Transparent GIF, centered in the wordmark slot. */
@Composable
private fun SidebarLogoGif(modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            android.widget.ImageView(ctx).apply {
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                val drawable = runCatching { sidebarLogoDrawable(ctx) }.getOrNull()
                if (drawable != null) {
                    if (drawable is SidebarGifDrawable) setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                    setImageDrawable(drawable)
                    (drawable as? android.graphics.drawable.Animatable)?.start()
                }
            }
        },
        update = { view ->
            val running = view.drawable as? android.graphics.drawable.Animatable ?: return@AndroidView
            if (!running.isRunning) running.start()
        }
    )
}

private fun sidebarLogoDrawable(ctx: android.content.Context): android.graphics.drawable.Drawable {
    if (android.os.Build.VERSION.SDK_INT >= 28) {
        val src = android.graphics.ImageDecoder.createSource(ctx.resources, R.raw.sidebar_logo)
        return android.graphics.ImageDecoder.decodeDrawable(src)
    }
    return SidebarGifDrawable(ctx, R.raw.sidebar_logo)
}

/** GIF playback for devices older than Android 9. */
private class SidebarGifDrawable(ctx: android.content.Context, resId: Int) : android.graphics.drawable.Drawable(), android.graphics.drawable.Animatable {
    private val movie: android.graphics.Movie
    private var start = 0L
    private var running = false

    init {
        val bytes = ctx.resources.openRawResource(resId).use { it.readBytes() }
        movie = android.graphics.Movie.decodeByteArray(bytes, 0, bytes.size)
    }

    override fun draw(canvas: android.graphics.Canvas) {
        val widthPx = movie.width().coerceAtLeast(1)
        val heightPx = movie.height().coerceAtLeast(1)
        val now = android.os.SystemClock.uptimeMillis()
        if (start == 0L) start = now
        val dur = movie.duration().takeIf { it > 0 } ?: 1000
        if (running) movie.setTime(((now - start) % dur).toInt())
        val b = bounds
        val scale = kotlin.math.min(b.width().toFloat() / widthPx, b.height().toFloat() / heightPx)
        canvas.save()
        canvas.translate(b.left + (b.width() - widthPx * scale) / 2f, b.top + (b.height() - heightPx * scale) / 2f)
        canvas.scale(scale, scale)
        movie.draw(canvas, 0f, 0f)
        canvas.restore()
        if (running) invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    override fun start() { running = true; start = 0L; invalidateSelf() }
    override fun stop() { running = false }
    override fun isRunning(): Boolean = running
}

/** "Phone search" button: opens the card with the QR code (see [RemoteOverlay]). */
@Composable
private fun PhoneSearchItem(expanded: Boolean, modifier: Modifier, horizontal: Boolean = false, itemH: Float = 56f) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(DS.RadiusField)
    val ink = if (f) DS.FocusInk else if (RemoteHub.active) AccentMark else SidebarInk
    Row(
        // T-224a: 48 real dp on touch (touchHeight is the design height on TV)
        (if (horizontal) modifier.height(touchHeight(dpx(48))) else modifier.fillMaxWidth().height(touchHeight(dpx(itemH)))).clip(shape)
            .background(if (f) SolidColor(DS.FocusFill) else SolidColor(Color.Transparent))
            .onFocusChanged { f = it.isFocused }
            .clickable { RemoteUi.show = true }
            .padding(start = dpx(17), end = if (horizontal) dpx(17) else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(AIcon.Phone, ink, size = dpx(26))
        if (expanded) {
            Spacer(Modifier.width(dpx(18)))
            Text("Handy-Suche", color = if (f) DS.FocusInk else Color.White, fontSize = spx(19),
                fontWeight = if (f) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        }
    }
}

/** External sits directly under Movies. If Movies is hidden, it sits under Home. */
private fun sidebarWithExternal(visible: List<Int>): List<Int> {
    val out = ArrayList<Int>(visible.size + 1)
    var placed = false
    for (id in visible) {
        out.add(id)
        if (id == 1) { out.add(Devine.TAB); placed = true }
    }
    if (!placed) {
        val home = out.indexOf(MenuLogic.HOME)
        if (home >= 0) out.add(home + 1, Devine.TAB) else out.add(0, Devine.TAB)
    }
    return out
}

@Composable
private fun SideItem(id: Int, label: String, active: Boolean, expanded: Boolean, modifier: Modifier, horizontal: Boolean = false, dimmed: Boolean = false, itemH: Float = 56f, onClick: () -> Unit) {
    var fRaw by remember { mutableStateOf(false) }
    val f = fRaw && !ViewLive.active
    val shape = RoundedCornerShape(DS.RadiusField)
    // Active: icon in the design color on a tinted surface. Focus: white surface, dark text (clearly "selected").
    // T-275e: a dimmed entry (Discover off, shown by the user's choice) keeps the focus look; at rest it is faint, with "Off"
    val ink = if (f) DS.FocusInk else if (active) AccentMark else if (dimmed) Tok.TextLow.copy(alpha = .6f) else SidebarInk
    Row(
        // T-224a: 48 real dp on touch (touchHeight is the design height on TV)
        (if (horizontal) modifier.height(touchHeight(dpx(48))) else modifier.fillMaxWidth().height(touchHeight(dpx(itemH)))).clip(shape)
            .background(
                if (f) SolidColor(DS.FocusFill)
                else if (active) SolidColor(AccentMark.copy(alpha = .16f))
                else SolidColor(Color.Transparent)
            )
            .onFocusChanged { fRaw = it.isFocused }
            // T-285g: the closed bar shows only the icon; screen readers still read the entry's name
            .then(if (expanded) Modifier else Modifier.semantics { contentDescription = Lang.tr(label) })
            .clickable(onClick = onClick)
            .padding(start = dpx(17), end = if (horizontal) dpx(17) else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MenuIcon(id, ink, Modifier.size(dpx(26)))
        if (expanded) {
            Spacer(Modifier.width(dpx(18)))
            Text(label, color = if (f) DS.FocusInk else if (dimmed) Tok.TextLow else Color.White, fontSize = spx(19),
                fontWeight = if (active || f) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            if (dimmed) {
                Spacer(Modifier.width(dpx(10)))
                Text(DiscoverMenuLogic.OFF_MARK, color = if (f) DS.FocusInk else Tok.TextLow, fontSize = spx(15), maxLines = 1)
            }
        }
    }
}
