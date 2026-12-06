package com.ozvuchka.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeLeft
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import com.ozvuchka.app.data.BookImages
import com.ozvuchka.app.data.ParagraphKind
import com.ozvuchka.app.data.ParagraphStyle

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class CodeShapeUiTest {
    @get:Rule val compose = createComposeRule()
    private var hostView: View? = null

    @Test fun longCodeRowsShareOneHorizontalRange() {
        val source = "fun ready() {\n  val very_long_identifier = \"${"x".repeat(96)}TAIL_MARKER\"\n  println(very_long_identifier)\n}"
        val holder = mutableStateOf(
            ReaderUiState(
                bookId = "codeshape-horizontal-scroll",
                title = "Book",
                chapterTitle = "Chapter",
                chapterIndex = 0,
                chapterCount = 1,
                paragraphs = listOf(source),
                styles = mapOf(0 to ParagraphStyle(ParagraphKind.CODE)),
                readingMode = ReadingMode.SCROLL,
                typography = ReaderTypography(codeFormat = true),
            ),
        )
        compose.setContent { ReaderScreen(holder.value, IdleReaderActions, MutableSharedFlow(extraBufferCapacity = 1)) }
        compose.waitForIdle()
        compose.onNodeWithText("TAIL_MARKER", substring = true).assertIsDisplayed()
        compose.onNodeWithText("println", substring = true).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("TAIL_MARKER", substring = true).assertIsDisplayed()
    }

    @Test fun engineeringFixtureRendersInBothModesAndThemes() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val imageFile = requireNotNull(BookImages.file(context, "codeshape-engineering", "fixture.png"))
        imageFile.parentFile?.mkdirs()
        Bitmap.createBitmap(720, 230, Bitmap.Config.ARGB_8888).also { bitmap ->
            Canvas(bitmap).apply {
                drawColor(Color.rgb(18, 45, 58))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 10f; style = Paint.Style.STROKE }
                paint.color = Color.rgb(80, 190, 185)
                drawRoundRect(26f, 24f, 694f, 206f, 24f, 24f, paint)
                paint.style = Paint.Style.FILL
                paint.color = Color.rgb(245, 180, 90)
                drawCircle(160f, 115f, 26f, paint)
                paint.color = Color.rgb(110, 180, 255)
                drawRect(340f, 82f, 390f, 148f, paint)
                paint.color = Color.rgb(160, 220, 150)
                drawCircle(560f, 115f, 30f, paint)
                paint.color = Color.WHITE
                paint.strokeWidth = 7f
                paint.style = Paint.Style.STROKE
                drawLine(190f, 115f, 335f, 115f, paint)
                drawLine(395f, 115f, 525f, 115f, paint)
            }
            imageFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val paragraphs = listOf(
            "Инженерный отчёт: система не теряет данные, потому что сохраняет исходные строки и 42 значения.",
            "The reader keeps source offsets, and it does not split v0.3.1 or https://example.test/a.b. The `inline_code` and snake_case stay intact. The phrase \"quoted source\" remains prose.",
            "  fun ready() {\n    val snake_case = 42\n\n    return snake_case\n  }",
            "Параметр\tValue\tРезультат",
            "Без потерь\t42\tУспех",
            "",
            "Рисунок: схема импорта",
        )
        val styles = mapOf(
            2 to ParagraphStyle(ParagraphKind.CODE),
            3 to ParagraphStyle(ParagraphKind.TABLE_HEADER),
            4 to ParagraphStyle(ParagraphKind.TABLE_ROW),
            5 to ParagraphStyle(ParagraphKind.IMAGE, "fixture.png", 720, 230),
            6 to ParagraphStyle(ParagraphKind.CAPTION),
        )
        val holder = mutableStateOf(
            ReaderUiState(
                bookId = "codeshape-engineering", title = "Engineering", chapterTitle = "Engineering notes",
                chapterIndex = 0, chapterCount = 1, paragraphs = paragraphs, styles = styles, language = "ru",
                typography = ReaderTypography(fontSizeSp = 14f, lineSpacing = 1.15f, paragraphIndent = false,
                    margin = ReaderMargin.NARROW, codeFormat = true, codeLineNumbers = true),
                theme = ReaderTheme.DARK, readingMode = ReadingMode.SCROLL,
            ),
        )
        val actions = object : ReaderActions by IdleReaderActions {
            override fun typographyChanged(typography: ReaderTypography) { holder.value = holder.value.copy(typography = typography) }
        }
        compose.setContent {
            val view = LocalView.current
            SideEffect { hostView = view }
            ReaderScreen(holder.value, actions, MutableSharedFlow(extraBufferCapacity = 1))
        }
        compose.waitForIdle()
        compose.onNodeWithText("Инженерный отчёт:", substring = true).assertIsDisplayed()
        compose.onNodeWithText("The reader keeps", substring = true).assertIsDisplayed()
        compose.onNodeWithText("return snake_case", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Результат", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Успех", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Рисунок: схема импорта", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Иллюстрация").assertIsDisplayed()
        compose.onNodeWithText("quoted source", substring = true).assertIsDisplayed()
        compose.onRoot().performTouchInput { click(Offset(centerX, centerY)) }
        compose.waitForIdle()
        compose.onNodeWithText("\u0420\u0438\u0441\u0443\u043d\u043e\u043a: \u0441\u0445\u0435\u043c\u0430 \u0438\u043c\u043f\u043e\u0440\u0442\u0430", substring = true).assertIsDisplayed()
        captureIfRequested("codeshape-eng-dark")

        holder.value = holder.value.copy(theme = ReaderTheme.SEPIA, readingMode = ReadingMode.PAGINATED)
        compose.waitForIdle()
        compose.onNodeWithText("The reader keeps", substring = true).assertIsDisplayed()
        compose.onNodeWithText("return snake_case", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Результат", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Успех", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Рисунок: схема импорта", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Иллюстрация").assertIsDisplayed()
        compose.onNodeWithText("quoted source", substring = true).assertIsDisplayed()
        compose.onNodeWithText("\u0420\u0438\u0441\u0443\u043d\u043e\u043a: \u0441\u0445\u0435\u043c\u0430 \u0438\u043c\u043f\u043e\u0440\u0442\u0430", substring = true).assertIsDisplayed()
        captureIfRequested("codeshape-eng-sepia")
        BookImages.delete(context, "codeshape-engineering")
    }

    @Test fun topBarTogglesCodeFormatAndSettingsExposeLineNumbers() {
        val source = "\u041d\u0435 \u0442\u043e\u0440\u043e\u043f\u0438\u0441\u044c, \u043f\u043e\u0442\u043e\u043c\u0443 \u0447\u0442\u043e 42 \u0448\u0430\u0433\u0430 \u0432\u0430\u0436\u043d\u044b."
        val holder = mutableStateOf(
            ReaderUiState(
                bookId = "codeshape-test",
                title = "Book",
                chapterTitle = "Chapter",
                chapterIndex = 0,
                chapterCount = 1,
                paragraphs = listOf(source),
                readingMode = ReadingMode.SCROLL,
                narration = ReaderNarrationUi(active = true, playing = true, paragraphIndex = 0, textOffset = 0, textLength = 12),
            ),
        )
        val actions = object : ReaderActions by IdleReaderActions {
            override fun typographyChanged(typography: ReaderTypography) {
                holder.value = holder.value.copy(typography = typography)
            }
        }
        compose.setContent {
            val view = LocalView.current
            SideEffect { hostView = view }
            ReaderScreen(holder.value, actions, MutableSharedFlow(extraBufferCapacity = 1))
        }

        compose.onAllNodesWithContentDescription("\u0424\u043e\u0440\u043c\u0430\u0442 \u043a\u043e\u0434\u0430")[0].performClick()
        compose.waitForIdle()
        assertTrue(holder.value.typography.codeFormat)
        compose.onAllNodesWithContentDescription("\u0424\u043e\u0440\u043c\u0430\u0442 \u043a\u043e\u0434\u0430")[0].assertIsSelected()
        compose.onNodeWithText("1", substring = false).assertIsDisplayed()
        compose.onNodeWithText("3", substring = false).assertExists()
        compose.onNodeWithText("\u041d\u0435 \u0442\u043e\u0440\u043e\u043f\u0438\u0441\u044c", substring = true)
            .assert(hasStateDescription("\u0427\u0438\u0442\u0430\u0435\u0442\u0441\u044f"))
        captureIfRequested("codeshape-scroll")

        compose.onAllNodesWithContentDescription("\u0424\u043e\u0440\u043c\u0430\u0442 \u043a\u043e\u0434\u0430")[0].performClick()
        compose.waitForIdle()
        assertFalse(holder.value.typography.codeFormat)

        compose.onNodeWithContentDescription("\u041e\u0444\u043e\u0440\u043c\u043b\u0435\u043d\u0438\u0435").performClick()
        compose.waitForIdle()
        val codeToggle = "\u0424\u043e\u0440\u043c\u0430\u0442 \u043a\u043e\u0434\u0430 (\u0421\u0414\u0412\u0413)"
        val lineNumbers = "\u041d\u043e\u043c\u0435\u0440\u0430 \u0441\u0442\u0440\u043e\u043a"
        compose.onNodeWithText(codeToggle).assertExists().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(lineNumbers).assertExists().performClick()
        compose.waitForIdle()
        assertFalse(holder.value.typography.codeLineNumbers)
        compose.onNodeWithText("3", substring = false).assertDoesNotExist()
    }

    @Test fun paginatedModeRendersCodeRowsAndLineNumberGutter() {
        val source = "\u041d\u0435 \u0442\u043e\u0440\u043e\u043f\u0438\u0441\u044c, \u043f\u043e\u0442\u043e\u043c\u0443 \u0447\u0442\u043e 42 \u0448\u0430\u0433\u0430 \u0432\u0430\u0436\u043d\u044b."
        val holder = mutableStateOf(
            ReaderUiState(
                bookId = "codeshape-paginated-test",
                title = "Book",
                chapterTitle = "Chapter",
                chapterIndex = 0,
                chapterCount = 1,
                paragraphs = listOf(source),
                readingMode = ReadingMode.PAGINATED,
                typography = ReaderTypography(codeFormat = true, codeLineNumbers = true),
                narration = ReaderNarrationUi(active = true, playing = true, paragraphIndex = 0, textOffset = 0, textLength = 12),
            ),
        )
        val actions = object : ReaderActions by IdleReaderActions {
            override fun typographyChanged(typography: ReaderTypography) {
                holder.value = holder.value.copy(typography = typography)
            }
        }
        compose.setContent {
            val view = LocalView.current
            SideEffect { hostView = view }
            ReaderScreen(holder.value, actions, MutableSharedFlow(extraBufferCapacity = 1))
        }
        compose.waitForIdle()
        compose.onNodeWithText("1", substring = false).assertExists()
        compose.onNodeWithText("2", substring = false).assertExists()
        compose.onNodeWithText("3", substring = false).assertExists()
        compose.onNodeWithText("\u041d\u0435 \u0442\u043e\u0440\u043e\u043f\u0438\u0441\u044c", substring = true)
            .assert(hasStateDescription("\u0427\u0438\u0442\u0430\u0435\u0442\u0441\u044f"))
        captureIfRequested("codeshape-paginated")
        holder.value = holder.value.copy(typography = holder.value.typography.copy(codeLineNumbers = false))
        compose.waitForIdle()
        compose.onNodeWithText("3", substring = false).assertDoesNotExist()
    }

    @Test fun scrollReflowKeepsTheDeepNarrationSourceLineVisible() {
        val source = (0 until 180).joinToString(" ") { "Sentence%03d.".format(it) }
        val holder = mutableStateOf(
            ReaderUiState(
                bookId = "codeshape-scroll-anchor-test",
                title = "Book",
                chapterTitle = "Chapter",
                chapterIndex = 0,
                chapterCount = 1,
                paragraphs = listOf(source),
                readingMode = ReadingMode.SCROLL,
                narration = ReaderNarrationUi(active = true, playing = true, paragraphIndex = 0, textOffset = 0, textLength = 11),
            ),
        )
        val actions = object : ReaderActions by IdleReaderActions {
            override fun typographyChanged(typography: ReaderTypography) {
                holder.value = holder.value.copy(typography = typography)
            }
        }
        compose.setContent {
            val view = LocalView.current
            SideEffect { hostView = view }
            ReaderScreen(holder.value, actions, MutableSharedFlow(extraBufferCapacity = 1))
        }
        compose.waitForIdle()
        repeat(9) {
            compose.onRoot().performTouchInput {
                swipeUp(startY = height * 0.68f, endY = height * 0.18f)
            }
            compose.waitForIdle()
        }
        val sourceNode = compose.onNodeWithText("TARGET", substring = true)
        sourceNode.assertDoesNotExist()
        val paragraphNode = compose.onNodeWithText(source, substring = true)
        val sourceLayouts = mutableListOf<TextLayoutResult>()
        paragraphNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(sourceLayouts) }
        val sourceLayout = sourceLayouts.single()
        val viewportHeight = requireNotNull(hostView).height
        val topInset = viewportHeight * 0.07f
        val sourceOffset = sourceLayout.getOffsetForPosition(
            Offset(0f, topInset - paragraphNode.fetchSemanticsNode().positionInRoot.y),
        ).coerceIn(0, source.lastIndex)
        val activeSentence = Regex("Sentence\\d{3}\\.").find(source, sourceOffset)
            ?: Regex("Sentence\\d{3}\\.").findAll(source).last()
        assertTrue("source anchor should be in a deep part of the paragraph", activeSentence.range.first > source.length / 2)
        holder.value = holder.value.copy(
            narration = holder.value.narration.copy(textOffset = activeSentence.range.first, textLength = activeSentence.value.length),
        )
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("\u0424\u043e\u0440\u043c\u0430\u0442 \u043a\u043e\u0434\u0430")[0].performClick()
        compose.waitForIdle()
        val codeAnchorNode = compose.onNodeWithText(activeSentence.value, substring = true)
        codeAnchorNode
            .assert(hasStateDescription("\u0427\u0438\u0442\u0430\u0435\u0442\u0441\u044f"))
        val codeAnchorY = codeAnchorNode.fetchSemanticsNode().positionInRoot.y
        assertTrue("source anchor row should remain near the top after reflow, y=$codeAnchorY", codeAnchorY in topInset..(viewportHeight * 0.5f))

        compose.onAllNodesWithContentDescription("\u0424\u043e\u0440\u043c\u0430\u0442 \u043a\u043e\u0434\u0430")[0].performClick()
        compose.waitForIdle()
        val restoredParagraph = compose.onNodeWithText(source, substring = true)
        val restoredLayouts = mutableListOf<TextLayoutResult>()
        restoredParagraph.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(restoredLayouts) }
        val restoredLayout = restoredLayouts.single()
        val activeSentenceLine = restoredLayout.getLineForOffset(activeSentence.range.first)
        val restoredSentenceY = restoredParagraph.fetchSemanticsNode().positionInRoot.y + restoredLayout.getLineTop(activeSentenceLine)
        assertTrue("source anchor should survive the round trip, y=$restoredSentenceY", restoredSentenceY in topInset..(viewportHeight * 0.82f))
    }

    private fun captureIfRequested(name: String) {
        val enabled = System.getProperty("codeshape.capture").equals("true", ignoreCase = true) ||
            System.getenv("OZVUCHKA_SCREENSHOTS_DIR")?.isNotBlank() == true
        if (!enabled) return
        val directory = System.getenv("OZVUCHKA_SCREENSHOTS_DIR")?.takeIf(String::isNotBlank)
            ?: System.getProperty("codeshape.outputDir")
            ?: File("build/codeshape-shots").absolutePath
        val file = File(directory, "$name.png")
        file.parentFile?.mkdirs()
        val view = requireNotNull(hostView) { "No rendered view available for $name" }.rootView
        check(view.width > 100 && view.height > 100) { "View for $name has invalid size ${view.width}x${view.height}" }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        file.outputStream().use { output -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, output) }
    }
}
