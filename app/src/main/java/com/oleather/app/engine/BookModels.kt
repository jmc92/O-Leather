package com.oleather.app.engine

import android.graphics.Bitmap

data class TocItem(
        val title: String,
        val page: Int,
        val anchor: String? = null
)

data class RichSpan(
        val start: Int,
        val end: Int,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val code: Boolean = false,
        val linkPage: Int? = null,
        val linkTarget: String? = null
)

sealed interface ContentBlock {
    data class Heading(
            val label: String,
            val bold: Boolean = true,
            val align: Int = 1,
            val linkPage: Int? = null,
            val linkTarget: String? = null,
            val anchors: List<String> = emptyList()
    ) : ContentBlock

    data class Paragraph(
            val text: String,
            val bold: Boolean = false,
            val align: Int = 0,
            val linkPage: Int? = null,
            val spans: List<RichSpan> = emptyList(),
            val isQuote: Boolean = false,
            val dropCap: Boolean = false,
            val linkTarget: String? = null,
            val anchors: List<String> = emptyList()
    ) : ContentBlock

    data class Illustration(
            val bitmap: Bitmap,
            val linkPage: Int? = null,
            val linkTarget: String? = null,
            val anchors: List<String> = emptyList(),
            val imagePath: String? = null
    ) : ContentBlock
}

data class ReflowPage(
        val pageNumber: Int,
        val blocks: List<ContentBlock>,
        val isScannedFallback: Boolean = false
)

data class LoadedBook(
        val totalPages: Int,
        val pages: List<ReflowPage>
)
