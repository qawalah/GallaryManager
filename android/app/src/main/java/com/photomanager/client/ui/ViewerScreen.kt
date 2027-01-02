package com.photomanager.client.ui

import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.photomanager.client.AppViewModel
import com.photomanager.client.Source
import com.photomanager.client.data.Marking
import com.photomanager.client.data.Pic
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * One photograph, full screen, and everything you can do to it - with a thumb.
 *
 * Left and right turn the page. Up rates (the further, the more stars, shown
 * over the picture as it climbs), down takes the stars off. Pinch or
 * double-tap zooms, a tap hides the controls, two fingers tapped together open
 * the details, as Lightroom does it.
 *
 * Cull mode hands the screen to the gestures: up rates, down clears, left
 * rejects, right keeps, and each judgement moves on by itself.
 *
 * Which photograph a gesture is about is decided by the PAGE the finger was
 * on - not by "the current one", which flips at the halfway point of a page
 * turn and for ~150 ms names the photograph that is leaving.
 */
@Composable
fun ViewerScreen(model: AppViewModel) {
    val viewer by model.viewer.collectAsStateWithLifecycle()
    val grid by model.grid.collectAsStateWithLifecycle()
    val inside by model.inside.collectAsStateWithLifecycle()
    val folder by model.folder.collectAsStateWithLifecycle()
    val hits by model.hits.collectAsStateWithLifecycle()
    val home by model.home.collectAsStateWithLifecycle()
    val marksAll by model.marks.collectAsStateWithLifecycle()
    val culling by model.culling.collectAsStateWithLifecycle()
    val culled by model.culled.collectAsStateWithLifecycle()
    val quick by model.quickTags.collectAsStateWithLifecycle()
    val detail by model.detail.collectAsStateWithLifecycle()
    val fetching by model.batch.collectAsStateWithLifecycle()
    val v = viewer ?: return

    // Reading all three keeps the roll live: a delete, or one more page, shows here at once.
    val roll: List<Pic> = when (v.source) {
        Source.PHOTOS -> grid.items
        Source.FOLDERS -> inside.inside?.items.orEmpty()
        Source.FILES -> folder.pictures.map { it.asPic() }
        Source.SEARCH -> remember(hits) { hits.map { it.asPic() } }
        Source.LATEST -> home.latest.orEmpty()
    }
    LaunchedEffect(roll.isEmpty()) { if (roll.isEmpty()) model.closeViewer() }
    if (roll.isEmpty()) return

    val pager = rememberPagerState(initialPage = v.start.coerceIn(0, roll.lastIndex)) { roll.size }
    val scope = rememberCoroutineScope()
    var chrome by remember { mutableStateOf(true) }
    var tagging by remember { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    var lastJudged by remember { mutableStateOf("") }

    BackHandler {
        if (culling) model.setCulling(false) else model.closeViewer()
    }

    val liveRoll by rememberUpdatedState(roll)
    LaunchedEffect(pager) {
        // Keyed on the PATH at the settled page, not the index: after a delete
        // the index stays put while a different photograph slides under it, and
        // its marks must load - or the next tap edits the deleted one's copy.
        snapshotFlow { pager.settledPage to liveRoll.getOrNull(pager.settledPage)?.path }.collect { (p, _) ->
            val roll = liveRoll
            roll.getOrNull(p)?.let { model.loadMarks(it.path) }
            if (v.source == Source.PHOTOS && p >= roll.size - 10) model.loadPhotos(false)
            if (v.source == Source.FOLDERS && p >= roll.size - 10)
                model.openInside(model.inside.value.path, more = true)
        }
    }

    val settled = roll.getOrNull(pager.settledPage.coerceIn(0, roll.lastIndex))
    val marks = settled?.let { marksAll[it.path] }

    fun judged(page: Int, pic: Pic, j: Marking.Judgement) {
        if (!culling) {
            when (j) {
                is Marking.Judgement.Rate -> model.setStars(pic.path, j.stars)
                Marking.Judgement.Clear -> model.setStars(pic.path, 0)
                else -> {}
            }
            return
        }
        // Only the photograph the pager is heading for can be judged. Mid-way
        // through a page turn the one that is leaving is still under the
        // finger, and a quick second swipe would mark it twice and skip the next.
        if (pager.isScrollInProgress && page != pager.targetPage) return
        // The last photograph is judged once; further swipes on it are not more judgements.
        if (page == roll.lastIndex && lastJudged == pic.path) return
        lastJudged = pic.path
        model.judge(pic, j)
        if (page < roll.lastIndex) scope.launch { pager.animateScrollToPage(page + 1) }
    }

    // Black by day too, so the clock and the battery over it are white while it is open.
    val window = (LocalContext.current as? android.app.Activity)?.window
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    DisposableEffect(window) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        bars?.isAppearanceLightStatusBars = false; bars?.isAppearanceLightNavigationBars = false
        onDispose { bars?.isAppearanceLightStatusBars = !dark; bars?.isAppearanceLightNavigationBars = !dark }
    }
    PhotoManagerTheme(dark = true) { Surface(Modifier.fillMaxSize(), color = Color.Black) {
        Box(Modifier.fillMaxSize()) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(),
                            userScrollEnabled = !culling && !zoomed,
                            key = { roll.getOrNull(it)?.path ?: it }) { page ->
                val pic = roll.getOrNull(page) ?: return@HorizontalPager
                PhotoPage(
                    model = model, pic = pic,
                    showing = page == pager.settledPage,
                    culling = culling,
                    onZoomed = { if (page == pager.settledPage) zoomed = it },
                    onTap = { chrome = !chrome },
                    onTwoFingers = { model.loadDetail(pic.path) },
                    onJudge = { j -> judged(page, pic, j) },
                )
            }

            // ------------------------------------------------- top bar
            AnimatedVisibility(chrome || culling, modifier = Modifier.align(Alignment.TopCenter)) {
                Row(Modifier.fillMaxWidth().background(Color(0xCC000000))
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (culling) model.setCulling(false) else model.closeViewer() }) {
                        Icon(Ico.Close, contentDescription = if (culling) "Leave cull mode" else "Close",
                             tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(settled?.name.orEmpty(), color = Color.White, maxLines = 1,
                             overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(if (culling) "${culled.size} judged  ·  ${(roll.size - pager.settledPage - 1).coerceAtLeast(0)} to go"
                             else "${pager.settledPage + 1} of ${roll.size}",
                             color = Color(0xFFB4B6AD), style = MaterialTheme.typography.bodySmall)
                    }
                    if (culling) {
                        IconButton(onClick = {
                            val back = model.undoJudgement()
                            lastJudged = ""
                            val at = roll.indexOfFirst { it.path == back }
                            if (at >= 0) scope.launch { pager.animateScrollToPage(at) }
                        }, enabled = culled.isNotEmpty()) {
                            Icon(Ico.Undo, contentDescription = "Undo the last one",
                                 tint = if (culled.isNotEmpty()) Color.White else Color(0xFF6F726A))
                        }
                    } else {
                        TextButton(onClick = { model.setCulling(true); chrome = false }) {
                            // On a narrow phone the photo's name needs the room more than the word does.
                            val room = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 380
                            Icon(Ico.Cull, if (room) null else "Cull", Modifier.size(20.dp), tint = Color.White)
                            if (room) { Gap(6.dp); Text("Cull", color = Color.White) }
                        }
                        IconButton(onClick = { settled?.let { model.share(listOf(it.path)) } }, enabled = fetching?.running != true) {
                            if (fetching?.running == true) androidx.compose.material3.CircularProgressIndicator(
                                Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                            else Icon(Ico.Share, contentDescription = "Share", tint = Color.White)
                        }
                        IconButton(onClick = { settled?.let { model.loadDetail(it.path) } }) {
                            Icon(Ico.Info, contentDescription = "Details", tint = Color.White)
                        }
                        IconButton(onClick = { settled?.let { model.delete(it.path) } }) {
                            Icon(Ico.Trash, contentDescription = "Delete", tint = Color(0xFFFF7D93))
                        }
                    }
                }
            }

            // ------------------------------------------------- cull legend
            if (culling && culled.size < 3) Row(
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 12.dp),
            ) {
                // Said the way they are done: the arrow is the swipe.
                listOf(Ico.Back to "Reject", Ico.Up to "Rate", Ico.Up to "No stars", Ico.Back to "Keep").forEachIndexed { i, (icon, words) ->
                    Column(Modifier.width(76.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(icon, null, Modifier.rotate(if (i > 1) 180f else 0f), tint = PENCIL)
                        Text(words, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }

            // ------------------------------------------------- marks bar
            // Not in cull mode: a second way to rate there would neither advance
            // nor count, and would rate the wrong photograph.
            AnimatedVisibility(chrome && !culling && settled != null,
                               modifier = Modifier.align(Alignment.BottomCenter)) {
                val path = settled?.path.orEmpty()
                Column(Modifier.fillMaxWidth().background(Color(0xCC000000))
                           .windowInsetsPadding(WindowInsets.safeDrawing)
                           .padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Stars(marks?.stars ?: settled?.stars ?: 0, tint = StarColour, each = 30.dp) {
                            model.setStars(path, it)
                        }
                        Spacer(Modifier.weight(1f))
                        val now = marks?.colour ?: settled?.colour.orEmpty()
                        colourOf(now)?.let { Box(Modifier.size(22.dp).clip(CircleShape).background(it)); Gap(6.dp) }
                        Pick("", if (now.isBlank()) "Colour" else colourName(now, marks?.colourNames),
                             listOf("No colour" to "") + MarkColours.map { colourName(it.first, marks?.colourNames) to it.first }) {
                            model.setColour(path, it)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { tagging = true }) {
                            Icon(Ico.Tag, null, tint = Color.White)
                            Gap(6.dp)
                            Text(modifier = Modifier.widthIn(max = 200.dp), text = marks?.tags?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "Tags",
                                 color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.weight(1f))
                        if (quick.isNotEmpty()) Pick("", "Quick tag", quick.mapIndexed { i, w ->
                            val on = marks?.tags.orEmpty().any { it.equals(w, true) }
                            "${i + 1}. $w" + (if (on) "  ✓" else "") to w
                        }) { model.toggleTag(path, it) }
                    }
                    if (!marks?.shot.isNullOrBlank()) Text(marks!!.shot, color = Color(0xFFB4B6AD),
                                                          style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    }

    if (tagging && settled != null) {
        val path = settled.path
        TagSheet(model.tagWords(marks?.vocab.orEmpty()), marks?.tags.orEmpty(), many = false,
                 onAdd = { model.addTag(path, it) }, onRemove = { model.removeTag(path, it) },
                 onDismiss = { tagging = false })
    }
    detail?.let { DetailSheet(it) { model.closeDetail() } }
}

/** The pencil over a photo, which is always on black, day or night. */
private val PENCIL = Color(0xFFFF6B3A)

private fun colourName(c: String, names: Map<String, String>?): String {
    val own = names?.get(c).orEmpty()
    val plain = c.replaceFirstChar { it.uppercase() }
    return if (own.isNotBlank() && !own.equals(c, true)) "$plain  ($own)" else plain
}

/**
 * One page. The gesture detector is written by hand because the stock ones
 * cannot share an image: `detectVerticalDragGestures` claims a gesture the
 * moment vertical travel passes the slop without comparing it to horizontal
 * travel, so a thumb's arcing page turn rated the photograph. Here nothing is
 * claimed until the gesture commits to an axis; one that commits sideways is
 * handed back to the pager untouched.
 */
@Composable
private fun PhotoPage(
    model: AppViewModel,
    pic: Pic,
    showing: Boolean,
    culling: Boolean,
    onZoomed: (Boolean) -> Unit,
    onTap: () -> Unit,
    onTwoFingers: () -> Unit,
    onJudge: (Marking.Judgement) -> Unit,
) {
    val context = LocalContext.current
    // Read so the picture is asked for again once an address has proved itself.
    @Suppress("UNUSED_VARIABLE") val chosen by model.link.chosen.collectAsStateWithLifecycle()
    val api = model.api()
    val scope = rememberCoroutineScope()
    var scale by remember(pic.path) { mutableFloatStateOf(1f) }
    var offset by remember(pic.path) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var preview by remember { mutableStateOf<String?>(null) }
    var sideways by remember { mutableFloatStateOf(0f) }
    var playing by remember(pic.path) { mutableStateOf(false) }
    var tapJob by remember { mutableStateOf<Job?>(null) }
    // The detector below lives as long as the page; these keep it calling the
    // CURRENT callbacks, which know the page's place in a list that may have moved.
    val judge by rememberUpdatedState(onJudge)
    val tap by rememberUpdatedState(onTap)
    val twoFingers by rememberUpdatedState(onTwoFingers)

    LaunchedEffect(showing) {
        if (!showing) { scale = 1f; offset = Offset.Zero; playing = false }
    }
    LaunchedEffect(scale) { onZoomed(scale > 1.02f) }

    Box(Modifier.fillMaxSize().onSizeChanged { size = it }.testTag("page:" + pic.name)
            .pointerInput(pic.path, culling) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = down.position
                    val t0 = down.uptimeMillis
                    val starts = HashMap<Long, Offset>()
                    starts[down.id.value] = down.position
                    var multi = false
                    var travelled2 = false
                    var axis = Marking.Axis.UNDECIDED
                    var dx = 0f
                    var dy = 0f
                    var tEnd = t0
                    while (true) {
                        val ev = awaitPointerEvent()
                        ev.changes.forEach { if (it.pressed) starts.putIfAbsent(it.id.value, it.position) }
                        val pressed = ev.changes.count { it.pressed }
                        tEnd = ev.changes.maxOfOrNull { it.uptimeMillis } ?: tEnd
                        if (pressed >= 2) multi = true
                        if (multi) {
                            val z = ev.calculateZoom()
                            val pan = ev.calculatePan()
                            if (z != 1f) scale = (scale * z).coerceIn(1f, 6f)
                            offset = if (scale > 1.02f) offset + pan else Offset.Zero
                            // Each finger's distance from where IT started - the usual pinch
                            // is one thumb anchored and the other finger travelling.
                            ev.changes.forEach { c ->
                                val s = starts[c.id.value]
                                if (s != null && (c.position - s).getDistance() > 24f) travelled2 = true
                            }
                            ev.changes.forEach { it.consume() }
                            if (pressed == 0) break
                            continue
                        }
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        dx = c.position.x - start.x
                        dy = c.position.y - start.y
                        if (scale > 1.02f) { offset += c.positionChange(); c.consume(); continue }
                        if (axis == Marking.Axis.UNDECIDED) {
                            axis = Marking.axis(dx, dy)
                            // Keep the pager off travel that is mostly vertical,
                            // even before it has committed.
                            if (abs(dy) > abs(dx)) c.consume()
                        }
                        when (axis) {
                            Marking.Axis.VERTICAL -> {
                                c.consume()
                                preview = when {
                                    dy < 0 -> Marking.starsFor(-dy, size.height.toFloat())
                                        ?.let { "★".repeat(it) + "☆".repeat(5 - it) }
                                    dy >= Marking.DEADZONE -> "No stars"
                                    else -> null
                                }
                            }
                            Marking.Axis.HORIZONTAL -> {
                                if (!culling) break       // the pager's
                                c.consume()
                                sideways = dx
                                preview = if (abs(dx) >= size.width * Marking.SIDEWAYS)
                                    (if (dx < 0) "Reject" else "Keep") else null
                            }
                            Marking.Axis.UNDECIDED -> {}
                        }
                    }
                    preview = null
                    sideways = 0f
                    if (multi) {
                        if (!travelled2 && tEnd - t0 < 450) twoFingers()
                        return@awaitEachGesture
                    }
                    if (axis == Marking.Axis.UNDECIDED) {
                        // A tap. Two in quick succession zoom; one alone hides the controls.
                        if (tapJob?.isActive == true) {
                            tapJob?.cancel()
                            if (scale > 1.02f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                        } else tapJob = scope.launch { delay(260); tap() }
                        return@awaitEachGesture
                    }
                    if (axis == Marking.Axis.HORIZONTAL && !culling) return@awaitEachGesture
                    Marking.judge(dx, dy, size.width.toFloat(), size.height.toFloat(), culling)
                        ?.let { judge(it) }
                }
            }) {

        if (pic.isVideo && playing) Clip(model, pic.path)
        else AsyncImage(
            model = ImageRequest.Builder(context)
                // At 1x the 1280px preview; the original only once zoomed in. A RAW has no
                // original a screen can draw, so it keeps the preview.
                .data(if (scale > 1.05f && !pic.isVideo && !pic.isRaw) api?.fileUrl(pic.path) else api?.thumbUrl(pic.path, "l"))
                .placeholderMemoryCacheKey(api?.thumbUrl(pic.path, "s"))
                .crossfade(true).build(),
            imageLoader = model.images,
            contentDescription = pic.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer(
                scaleX = scale, scaleY = scale,
                translationX = offset.x + sideways * 0.35f, translationY = offset.y),
        )
        if (pic.isVideo && !playing) IconButton(onClick = { playing = true },
                                                modifier = Modifier.align(Alignment.Center).size(84.dp)) {
            Box(Modifier.size(76.dp).background(Color(0x99000000), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Ico.Play, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(40.dp))
            }
        }
        // What letting go now would do, marked on the photo itself.
        preview?.let { says ->
            Column(Modifier.align(Alignment.Center).background(Color(0x99000000), RoundedCornerShape(6.dp))
                       .padding(horizontal = 20.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when (says) {
                    "Reject" -> PencilMark(Mark.CROSS, Modifier.size(112.dp), PENCIL, 9.dp)
                    "Keep" -> PencilMark(Mark.TICK, Modifier.size(112.dp), PENCIL, 9.dp)
                    "No stars" -> {}
                    else -> Row {
                        val n = says.count { it == '★' }
                        repeat(5) { Icon(if (it < n) Ico.StarOn else Ico.Star, null, Modifier.size(42.dp),
                                         tint = if (it < n) StarColour else Color(0xFFB4B6AD)) }
                    }
                }
                if (says.first().isLetter()) Text(says, color = Color.White, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

/**
 * A clip through the platform's own player - no library added. The server
 * answers Range requests, so a long clip starts rather than arrives. Stopped
 * when the page leaves AND when the app goes to the background, or pressing
 * Home carries the sound on over whatever comes next.
 */
@Composable
private fun Clip(model: AppViewModel, path: String) {
    val api = model.api()
    val url = api?.videoUrl(path) ?: return
    val auth = url.toHttpUrlOrNull()?.let { api.authFor(it) }
    val owner = LocalLifecycleOwner.current
    var view by remember { mutableStateOf<VideoView?>(null) }
    DisposableEffect(owner, path) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) view?.pause() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch); view?.stopPlayback() }
    }
    AndroidView(
        factory = { c -> VideoView(c).also { view = it } },
        // The address is set in update, not only in the factory: a slot whose
        // list shifted would otherwise keep playing the old clip, or nothing.
        update = { vv ->
            if (vv.tag != url) {
                vv.tag = url
                vv.setVideoURI(Uri.parse(url), auth?.let { mapOf("Authorization" to it) } ?: emptyMap())
                vv.setOnPreparedListener { it.start() }
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}
