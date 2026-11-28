package com.ozvuchka.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ozvuchka.app.data.Covers
import com.ozvuchka.app.importer.WebBookImporter
import com.ozvuchka.app.importer.WebImportStage
import com.ozvuchka.app.importer.WebImportUi
import com.ozvuchka.app.speech.RuVoiceInstallState
import com.ozvuchka.app.update.AppUpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class LibrarySort(val label: String) {
    RECENT("Недавние"),
    TITLE("По названию"),
    AUTHOR("По автору"),
    PROGRESS("По прогрессу"),
}

private val formatFilters = listOf("EPUB", "FB2", "PDF", "WEB")

/** The book's own cover when the import found one; null keeps the generated editorial art. */
@Composable
private fun rememberCover(bookId: String): ImageBitmap? {
    val context = LocalContext.current
    val cover by produceState<ImageBitmap?>(null, bookId) {
        value = withContext(Dispatchers.IO) { runCatching { Covers.load(context, bookId, 600)?.asImageBitmap() }.getOrNull() }
    }
    return cover
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    books: List<LibraryBookUi>,
    narratingBookId: String?,
    narrationPlaying: Boolean,
    onOpenBook: (String) -> Unit,
    onListen: (String) -> Unit,
    onImportFile: () -> Unit,
    onImportUrl: (String) -> Unit,
    /** Downloads the whole book a reader site publishes as a file; a separate explicit action. */
    onImportBook: (String) -> Unit = {},
    onDismissWebImport: () -> Unit = {},
    onDeleteBook: (String) -> Unit,
    onOpenVoices: () -> Unit,
    modifier: Modifier = Modifier,
    /** RuVoice offered on a fresh install; null once it is installed or put off. */
    ruVoiceOffer: RuVoiceInstallState? = null,
    ruVoiceActions: RuVoiceSetupActions? = null,
    onDismissRuVoice: () -> Unit = {},
    /** A new version of the app, or the answer to a check the reader asked for; null shows nothing. */
    appUpdate: AppUpdateState? = null,
    appUpdateActions: AppUpdateActions? = null,
    /** «Версия от …» in the menu; null leaves the line out. */
    appVersion: String? = null,
    /** Progress of a web chapter import, or its typed failure with a retry. */
    webImport: WebImportUi? = null,
    /** Custom shelves created by the reader across books. */
    shelves: List<String> = emptyList(),
    onEditBook: (id: String, title: String, author: String, shelf: String) -> Unit = { _, _, _, _ -> },
    onOpenBrowserImport: (String) -> Unit = {},
    showTopVoicesButton: Boolean = true,
    bottomInsetPadding: PaddingValues = PaddingValues(0.dp),
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("Все") }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.RECENT) }
    var showImportSheet by rememberSaveable { mutableStateOf(false) }
    var url by rememberSaveable { mutableStateOf("") }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingBookId by rememberSaveable { mutableStateOf<String?>(null) }

    val allShelves = remember(books, shelves) {
        (shelves + books.map { it.shelf }).filter { it.isNotBlank() }.distinct().sorted()
    }
    val filterOptions = remember(allShelves, books) {
        buildList {
            add("Все")
            add("Читаю")
            add("Прочитано")
            allShelves.forEach { add("Полка: $it") }
            val presentFormats = books.map { it.format.uppercase() }.toSet()
            formatFilters.filter { it in presentFormats }.forEach { add(it) }
        }
    }
    if (filter !in filterOptions) filter = "Все"

    // Show the most recently opened/added unfinished book even at 0% so freshly added books are one tap away.
    val continueBook = remember(books, narratingBookId) {
        books.firstOrNull { it.id == narratingBookId }
            ?: books.filter { it.progress < 0.995f }.maxByOrNull { maxOf(it.lastOpenedAt, it.addedAt) }
    }

    val visibleBooks = remember(books, query, filter, sort) {
        val trimmed = query.trim()
        val filtered = books.filter { book ->
            val matchesQuery = trimmed.isBlank() || listOf(book.title, book.author, book.format, book.shelf)
                .any { it.contains(trimmed, ignoreCase = true) }
            val matchesFilter = when {
                filter == "Все" -> true
                filter == "Читаю" -> book.progress > 0f && book.progress < 0.995f
                filter == "Прочитано" -> book.progress >= 0.995f
                filter.startsWith("Полка: ") -> book.shelf.equals(filter.removePrefix("Полка: "), ignoreCase = true)
                else -> book.format.equals(filter, ignoreCase = true)
            }
            matchesQuery && matchesFilter
        }
        when (sort) {
            LibrarySort.RECENT -> filtered.sortedByDescending { maxOf(it.lastOpenedAt, it.addedAt) }
            LibrarySort.TITLE -> filtered.sortedBy { it.title.lowercase() }
            LibrarySort.AUTHOR -> filtered.sortedBy { it.author.lowercase() }
            LibrarySort.PROGRESS -> filtered.sortedByDescending { it.progress }
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showImportSheet = true },
                modifier = Modifier.padding(bottom = bottomInsetPadding.calculateBottomPadding()),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(18.dp),
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Добавить") },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 156.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 16.dp,
                bottom = 96.dp + bottomInsetPadding.calculateBottomPadding(),
            ),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                LibraryHeader(
                    bookCount = books.size,
                    shelfCount = allShelves.size,
                    sort = sort,
                    onSortChange = { sort = it },
                    searchActive = searchExpanded || query.isNotBlank(),
                    onToggleSearch = {
                        if (searchExpanded && query.isNotBlank()) query = ""
                        searchExpanded = !searchExpanded
                    },
                    showVoicesButton = showTopVoicesButton,
                    onOpenVoices = onOpenVoices,
                    appVersion = appVersion,
                    onCheckUpdate = appUpdateActions?.let { it::checkUpdate },
                )
            }
            if (books.isNotEmpty() && (searchExpanded || query.isNotBlank())) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    AnimatedVisibility(visible = true) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Название, автор, полка или формат") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = if (query.isNotEmpty()) {
                                {
                                    IconButton(onClick = { query = "" }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Очистить")
                                    }
                                }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                        )
                    }
                }
            }
            if (appUpdate != null && appUpdateActions != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    AppUpdateCard(appUpdate, appUpdateActions)
                }
            }
            if (ruVoiceOffer != null && ruVoiceActions != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    RuVoiceOfferCard(ruVoiceOffer, ruVoiceActions, onDismissRuVoice)
                }
            }
            if (continueBook != null && query.isBlank()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ContinueCard(
                        book = continueBook,
                        narrating = narratingBookId == continueBook.id && narrationPlaying,
                        onOpen = { onOpenBook(continueBook.id) },
                        onListen = { onListen(continueBook.id) },
                    )
                }
            }
            if (books.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                    ) {
                        items(filterOptions) { option ->
                            val label = option.removePrefix("Полка: ")
                            FilterChip(
                                selected = filter == option,
                                onClick = { filter = option },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        if (books.isEmpty()) "Ваша полка" else "Книги",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    if (books.isNotEmpty()) {
                        Text(
                            if (visibleBooks.size == books.size) "${books.size}" else "${visibleBooks.size} из ${books.size}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            if (visibleBooks.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LibraryEmptyState(
                        isLibraryEmpty = books.isEmpty(),
                        onImportFile = onImportFile,
                        onImportUrl = { showImportSheet = true },
                    )
                }
            } else {
                items(visibleBooks, key = { it.id }) { book ->
                    LibraryBookCard(
                        book = book,
                        narrating = narratingBookId == book.id,
                        onClick = { onOpenBook(book.id) },
                        onListen = { onListen(book.id) },
                        onEdit = { editingBookId = book.id },
                        onRequestDelete = { pendingDeleteId = book.id },
                    )
                }
            }
        }
    }

    if (showImportSheet) {
        ModalBottomSheet(onDismissRequest = { showImportSheet = false }) {
            val busy = webImport?.isActive == true
            LaunchedEffect(webImport?.stage) {
                if (webImport?.stage == WebImportStage.DONE) {
                    showImportSheet = false
                    onDismissWebImport()
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("Добавить книгу", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "EPUB, FB2, PDF (включая сканы с OCR), DOCX, TXT, HTML или Markdown — либо ссылка на веб-главу.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = {
                        showImportSheet = false
                        onImportFile()
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Выбрать файл")
                }
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Ссылка на веб-главу") },
                    placeholder = { Text("https://...") },
                    leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    enabled = !busy,
                )
                WebImportState(
                    webImport = webImport,
                    onRetry = { retryUrl ->
                        if (webImport?.wholeBook == true) onImportBook(retryUrl) else onImportUrl(retryUrl)
                    },
                    onOpenBrowser = { target ->
                        showImportSheet = false
                        onDismissWebImport()
                        onOpenBrowserImport(target)
                    },
                    onDismiss = onDismissWebImport,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { onImportUrl(url.trim()) },
                        enabled = url.isNotBlank() && !busy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text(if (busy) "Загружаем…" else "Открыть ссылку")
                    }
                    FilledTonalButton(
                        onClick = {
                            val target = url.trim().ifBlank { "https://author.today/" }
                            showImportSheet = false
                            onOpenBrowserImport(target)
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(Icons.Filled.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Браузер")
                    }
                }
                if (WebBookImporter.supports(url.trim())) {
                    TextButton(
                        onClick = { onImportBook(url.trim()) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Скачать книгу целиком (FB2)")
                    }
                }
            }
        }
    }

    books.firstOrNull { it.id == editingBookId }?.let { book ->
        EditBookMetadataDialog(
            book = book,
            existingShelves = allShelves,
            onSave = { title, author, shelf ->
                editingBookId = null
                onEditBook(book.id, title, author, shelf)
            },
            onDismiss = { editingBookId = null },
        )
    }

    books.firstOrNull { it.id == pendingDeleteId }?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("Удалить книгу?") },
            text = {
                Text("«${book.title}» исчезнет из библиотеки. Чтобы вернуть книгу, её потребуется импортировать снова.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteId = null
                        onDeleteBook(book.id)
                    },
                ) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) { Text("Отмена") }
            },
        )
    }
}

@Composable
private fun LibraryHeader(
    bookCount: Int,
    shelfCount: Int,
    sort: LibrarySort,
    onSortChange: (LibrarySort) -> Unit,
    searchActive: Boolean,
    onToggleSearch: () -> Unit,
    showVoicesButton: Boolean,
    onOpenVoices: () -> Unit,
    appVersion: String?,
    onCheckUpdate: (() -> Unit)?,
) {
    var showMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "Библиотека",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                when {
                    bookCount == 0 -> "Книги, веб-главы и офлайн-озвучка"
                    shelfCount > 0 -> "${pluralBooks(bookCount)} · ${pluralShelves(shelfCount)}"
                    else -> pluralBooks(bookCount)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (bookCount > 0) {
            IconButton(onClick = onToggleSearch) {
                Icon(
                    if (searchActive) Icons.Filled.Close else Icons.Filled.Search,
                    contentDescription = if (searchActive) "Скрыть поиск" else "Поиск по библиотеке",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(
                        Icons.AutoMirrored.Filled.Sort,
                        contentDescription = "Сортировка",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    LibrarySort.entries.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    option.label,
                                    fontWeight = if (option == sort) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (option == sort) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            onClick = {
                                showSortMenu = false
                                onSortChange(option)
                            },
                        )
                    }
                }
            }
        }
        if (showVoicesButton) {
            IconButton(onClick = onOpenVoices) {
                Icon(
                    Icons.Filled.RecordVoiceOver,
                    contentDescription = "Голоса и озвучка",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (onCheckUpdate != null) {
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = "О приложении",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Проверить обновления") },
                        leadingIcon = { Icon(Icons.Filled.SystemUpdate, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onCheckUpdate()
                        },
                    )
                    appVersion?.let { version ->
                        DropdownMenuItem(text = { Text(version) }, onClick = {}, enabled = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(book: LibraryBookUi, narrating: Boolean, onOpen: () -> Unit, onListen: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable(onClick = onOpen),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(78.dp)
                    .height(114.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(bookCoverPalette(book.id))),
                contentAlignment = Alignment.Center,
            ) {
                val cover = rememberCover(book.id)
                if (cover != null) {
                    Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    // Subtle book-spine crease on generated cover
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxHeight()
                            .width(6.dp)
                            .background(Color.Black.copy(alpha = 0.14f)),
                    )
                    Text(
                        book.title.take(1).uppercase(),
                        fontFamily = EditorialSerif,
                        fontSize = 40.sp,
                        color = Color.White.copy(alpha = 0.88f),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    book.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = EditorialSerif,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = book.chapterTitle.ifBlank { book.author }
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { book.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f).height(4.dp).clip(CircleShape),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${(book.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onOpen,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Читать")
                    }
                    FilledTonalButton(
                        onClick = onListen,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            if (narrating) Icons.Filled.Pause else Icons.Filled.Headphones,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (narrating) "Пауза" else "Слушать")
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryBookCard(
    book: LibraryBookUi,
    narrating: Boolean,
    onClick: () -> Unit,
    onListen: () -> Unit,
    onEdit: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    val palette = remember(book.id) { bookCoverPalette(book.id) }
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(182.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(palette)),
            ) {
                val cover = rememberCover(book.id)
                if (cover != null) {
                    Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxHeight()
                            .width(8.dp)
                            .background(Color.Black.copy(alpha = 0.14f)),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 16.dp, end = 12.dp, top = 40.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            book.author.takeIf { it.isNotBlank() && it != "Неизвестный автор" }.orEmpty(),
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            book.title,
                            color = Color.White,
                            fontFamily = EditorialSerif,
                            fontWeight = FontWeight.Medium,
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (narrating) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondary,
                        ) {
                            Icon(
                                Icons.Filled.Headphones,
                                contentDescription = "Сейчас звучит",
                                tint = MaterialTheme.colorScheme.onSecondary,
                                modifier = Modifier.padding(5.dp).size(14.dp),
                            )
                        }
                    } else {
                        Spacer(Modifier.size(1.dp))
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color.Black.copy(alpha = 0.42f),
                    ) {
                        Text(
                            book.format.uppercase(),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                book.title,
                modifier = Modifier.padding(horizontal = 2.dp),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    book.shelf.ifBlank { book.author.ifBlank { "Автор не указан" } },
                    modifier = Modifier.weight(1f),
                    color = if (book.shelf.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = "Действия с книгой",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Слушать") },
                            leadingIcon = { Icon(Icons.Filled.Headphones, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onListen()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Изменить название / полку") },
                            leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onEdit()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Удалить книгу", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            },
                            onClick = {
                                showMenu = false
                                onRequestDelete()
                            },
                        )
                    }
                }
            }
            LinearProgressIndicator(
                progress = { book.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (book.progress > 0f) "Продолжить" else "Открыть",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (book.progress > 0f) {
                    Text(
                        "${(book.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Persistent mini-player bar docked above navigation whenever a book is actively narrated. */
@Composable
internal fun PersistentMiniPlayer(
    bookId: String,
    bookTitle: String,
    chapterTitle: String,
    speakerLabel: String?,
    playing: Boolean,
    preparing: Boolean,
    onOpenPlayer: () -> Unit,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenPlayer),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(bookCoverPalette(bookId))),
                contentAlignment = Alignment.Center,
            ) {
                val cover = rememberCover(bookId)
                if (cover != null) {
                    Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(
                        Icons.Filled.Headphones,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    bookTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    speakerLabel?.takeIf { it.isNotBlank() },
                    chapterTitle.takeIf { it.isNotBlank() },
                ).joinToString(" · ").ifBlank { if (preparing) "Подготавливаем озвучку…" else "Озвучка" }
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onTogglePlay) {
                if (preparing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Пауза" else "Продолжить",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            IconButton(onClick = onStop) {
                Icon(
                    Icons.Filled.Stop,
                    contentDescription = "Остановить",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditBookMetadataDialog(
    book: LibraryBookUi,
    existingShelves: List<String>,
    onSave: (title: String, author: String, shelf: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(book.id) { mutableStateOf(book.title) }
    var author by remember(book.id) {
        mutableStateOf(if (book.author == "Неизвестный автор") "" else book.author)
    }
    var shelf by remember(book.id) { mutableStateOf(book.shelf) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Сведения о книге") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Название") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("Автор") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = shelf,
                    onValueChange = { shelf = it },
                    label = { Text("Полка (необязательно)") },
                    placeholder = { Text("Например: Фэнтези") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (existingShelves.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        existingShelves.forEach { preset ->
                            FilterChip(
                                selected = shelf.equals(preset, ignoreCase = true),
                                onClick = { shelf = if (shelf.equals(preset, ignoreCase = true)) "" else preset },
                                label = { Text(preset) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(title.trim().ifBlank { book.title }, author.trim(), shelf.trim()) },
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun LibraryEmptyState(
    isLibraryEmpty: Boolean,
    onImportFile: () -> Unit,
    onImportUrl: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(46.dp),
            )
        }
        Text(
            if (isLibraryEmpty) "Пока здесь тихо" else "Ничего не найдено",
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            if (isLibraryEmpty) "Добавьте книгу с устройства или откройте веб-главу — читать и слушать можно полностью офлайн."
            else "Попробуйте другой запрос или выберите фильтр «Все».",
            modifier = Modifier.fillMaxWidth(0.84f),
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (isLibraryEmpty) {
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onImportFile, shape = RoundedCornerShape(14.dp)) { Text("Выбрать файл") }
                OutlinedButton(onClick = onImportUrl, shape = RoundedCornerShape(14.dp)) { Text("По ссылке") }
            }
        }
    }
}

/** The stage of a running web import, or its typed failure with retry & browser fallback, inside the sheet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WebImportState(
    webImport: WebImportUi?,
    onRetry: (String) -> Unit,
    onOpenBrowser: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (webImport == null) return
    if (webImport.stage == WebImportStage.FAILED) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
        ) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (webImport.wholeBook) {
                        "Не удалось скачать книгу с ${webImport.site.ifBlank { "сайта" }}"
                    } else {
                        "Не удалось загрузить главу с ${webImport.site.ifBlank { "сайта" }}"
                    },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    webImport.error?.hint ?: "Неизвестная ошибка. Попробуйте ещё раз позже",
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodySmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (webImport.error?.supportsBrowserFallback == true && webImport.url.isNotBlank()) {
                        FilledTonalButton(onClick = { onOpenBrowser(webImport.url) }) {
                            Icon(Icons.Filled.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Открыть в браузере")
                        }
                    }
                    TextButton(
                        onClick = { webImport.url.takeIf { it.isNotBlank() }?.let(onRetry) },
                        enabled = webImport.error?.retryable == true,
                    ) {
                        Text("Повторить")
                    }
                    TextButton(onClick = onDismiss) { Text("Скрыть") }
                }
            }
        }
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(
                when (webImport.stage) {
                    WebImportStage.CONNECTING -> "Подключаемся к сайту…"
                    WebImportStage.DOWNLOADING ->
                        when {
                            webImport.wholeBook -> if (webImport.site.isBlank()) "Скачиваем книгу…" else "Скачиваем книгу с ${webImport.site}…"
                            webImport.site.isBlank() -> "Загружаем страницу…"
                            else -> "Загружаем страницу с ${webImport.site}…"
                        }
                    WebImportStage.EXTRACTING ->
                        if (webImport.wholeBook) "Ищем файл книги…" else "Ищем текст главы…"
                    WebImportStage.PARSING -> "Разбираем книгу…"
                    WebImportStage.SAVING -> if (webImport.wholeBook) "Сохраняем книгу…" else "Сохраняем главу…"
                    else -> "Загружаем…"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

private fun pluralBooks(count: Int): String {
    val mod10 = count % 10
    val mod100 = count % 100
    val noun = when {
        mod100 in 11..14 -> "книг"
        mod10 == 1 -> "книга"
        mod10 in 2..4 -> "книги"
        else -> "книг"
    }
    return "$count $noun"
}

private fun pluralShelves(count: Int): String {
    val mod10 = count % 10
    val mod100 = count % 100
    val noun = when {
        mod100 in 11..14 -> "полок"
        mod10 == 1 -> "полка"
        mod10 in 2..4 -> "полки"
        else -> "полок"
    }
    return "$count $noun"
}
