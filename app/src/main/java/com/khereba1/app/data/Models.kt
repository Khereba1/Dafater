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
    PEN, HIGHLIGHTER, SHAPE, TEXT, LASSO, LASER, ERASER
}

@Serializable
enum class ShapeKind {
    LINE, ARROW, RECT, OVAL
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
    val points: List<StrokePoint>,
    val shapeKind: ShapeKind? = null
)

@Serializable
data class TextAnnotation(
    val id: String,
    val x: Float,
    val y: Float,
    val text: String,
    val colorArgb: Long,
    val sizeSp: Float = 26f
)

@Serializable
data class PageStrokesFile(
    val strokes: List<Stroke> = emptyList(),
    val texts: List<TextAnnotation> = emptyList()
)

@Serializable
data class PageMeta(
    val id: String,
    val type: PageType,
    val pdfPageIndex: Int? = null,
    val template: PaperTemplate = PaperTemplate.RULED
)

@Serializable
data class Folder(
    val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class Notebook(
    val id: String,
    val title: String,
    val coverColorArgb: Long,
    val folderId: String? = null,
    val pdfFileName: String? = null,
    val pages: List<PageMeta>,
    val lastPageIndex: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
    val isTemporary: Boolean = false
)

@Serializable
data class LibraryIndex(
    val folders: List<Folder> = emptyList(),
    val notebooks: List<Notebook> = emptyList()
)
