package com.khereba1.app.data

import kotlinx.serialization.Serializable

@Serializable
enum class PaperTemplate {
    BLANK, RULED, GRID, DOTTED, CORNELL
}

@Serializable
enum class PageType {
    TEMPLATE, PDF
}

@Serializable
enum class ToolType {
    PEN, HIGHLIGHTER, ERASER
}

@Serializable
data class StrokePoint(
    val x: Float,
    val y: Float,
    val p: Float = 0.5f
)

@Serializable
data class Stroke(
    val tool: ToolType,
    val colorArgb: Long,
    val widthPx: Float,
    val points: List<StrokePoint>
)

@Serializable
data class PageStrokesFile(
    val strokes: List<Stroke> = emptyList()
)

@Serializable
data class PageMeta(
    val id: String,
    val type: PageType,
    val pdfPageIndex: Int? = null,
    val template: PaperTemplate = PaperTemplate.RULED
)

@Serializable
data class Notebook(
    val id: String,
    val title: String,
    val coverColorArgb: Long,
    val pdfFileName: String? = null,
    val pages: List<PageMeta>,
    val lastPageIndex: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
data class LibraryIndex(
    val notebooks: List<Notebook> = emptyList()
)
