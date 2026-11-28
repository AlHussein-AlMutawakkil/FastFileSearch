package com.example.fastfilesearch.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import com.example.fastfilesearch.model.FilteredFileType
import com.example.fastfilesearch.model.IndexedFileRecord
import com.example.fastfilesearch.model.SupportedFileTypeGroups
import com.example.fastfilesearch.parser.FileParserDispatcher

data class FileTypeVisual(
    val icon: ImageVector,
    val color: Color,
    val typeName: String
)

data class VisibleFileTypeGroup(
    val group: FilteredFileType,
    val count: Int
)

fun LayoutCoordinates.unclippedBoundsInRoot(): Rect? {
    if (!isAttached) return null
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    if (w <= 0f || h <= 0f) return null
    val pos = positionInRoot()
    return Rect(pos.x, pos.y, pos.x + w, pos.y + h)
}

object FileTypeHelper {

    fun getVisual(fileName: String): FileTypeVisual {
        val ext = FileParserDispatcher.getExtension(fileName)
        return when (ext) {
            "xlsx", "xls" -> FileTypeVisual(
                icon = Icons.Default.TableChart,
                color = Color(0xFF1E7E34), // Excel Green
                typeName = if (ext == "xlsx") "Excel (XLSX)" else "Excel (XLS)"
            )
            "mdb", "accdb" -> FileTypeVisual(
                icon = Icons.Default.Storage,
                color = Color(0xFFA4373A), // Microsoft Access Maroon
                typeName = if (ext == "accdb") "قاعدة Access (ACCDB)" else "قاعدة Access (MDB)"
            )
            "docx", "doc" -> FileTypeVisual(
                icon = Icons.Default.Description,
                color = Color(0xFF185ABD), // Word Blue
                typeName = if (ext == "docx") "Word (DOCX)" else "Word (DOC)"
            )
            "pdf" -> FileTypeVisual(
                icon = Icons.Default.PictureAsPdf,
                color = Color(0xFFD32F2F), // PDF Red
                typeName = "PDF"
            )
            "txt", "log" -> FileTypeVisual(
                icon = Icons.AutoMirrored.Filled.Article,
                color = Color(0xFF455A64), // Text Slate
                typeName = ext.uppercase()
            )
            "csv" -> FileTypeVisual(
                icon = Icons.Default.TableChart,
                color = Color(0xFF00796B), // Teal
                typeName = "CSV"
            )
            "json" -> FileTypeVisual(
                icon = Icons.Default.Code,
                color = Color(0xFFE65100), // Orange
                typeName = "JSON"
            )
            "md" -> FileTypeVisual(
                icon = Icons.AutoMirrored.Filled.Article,
                color = Color(0xFF5E35B1), // Purple
                typeName = "Markdown"
            )
            else -> FileTypeVisual(
                icon = Icons.AutoMirrored.Filled.InsertDriveFile,
                color = Color(0xFF757575),
                typeName = ext.uppercase()
            )
        }
    }

    fun getVisualForGroup(group: FilteredFileType): FileTypeVisual {
        return when (group.id) {
            "excel" -> FileTypeVisual(Icons.Default.TableChart, Color(0xFF1E7E34), "Excel")
            "access" -> FileTypeVisual(Icons.Default.Storage, Color(0xFFA4373A), "قواعد Access")
            "word" -> FileTypeVisual(Icons.Default.Description, Color(0xFF185ABD), "Word")
            "pdf" -> FileTypeVisual(Icons.Default.PictureAsPdf, Color(0xFFD32F2F), "PDF")
            "text" -> FileTypeVisual(Icons.AutoMirrored.Filled.Article, Color(0xFF455A64), "نصوص")
            "csv" -> FileTypeVisual(Icons.Default.TableChart, Color(0xFF00796B), "CSV")
            "json" -> FileTypeVisual(Icons.Default.Code, Color(0xFFE65100), "JSON")
            "markdown" -> FileTypeVisual(Icons.AutoMirrored.Filled.Article, Color(0xFF5E35B1), "Markdown")
            else -> FileTypeVisual(Icons.AutoMirrored.Filled.InsertDriveFile, Color(0xFF757575), group.displayName)
        }
    }

    /**
     * Computes only file type groups that actually exist in the current workspace scope
     * (plus any group already active in [selectedExtensions] so the user can always uncheck it).
     */
    fun computeAvailableFileTypeGroups(
        indexedFiles: List<IndexedFileRecord>,
        activeWorkspaceId: String?,
        selectedWorkspaceIds: Set<String>,
        selectedExtensions: Set<String> = emptySet()
    ): List<VisibleFileTypeGroup> {
        val scopedFiles = indexedFiles.filter { file ->
            when {
                activeWorkspaceId != null -> file.workspaceId == activeWorkspaceId
                selectedWorkspaceIds.isNotEmpty() -> file.workspaceId in selectedWorkspaceIds
                else -> true
            }
        }
        val countsByExt = HashMap<String, Int>()
        for (file in scopedFiles) {
            val ext = FileParserDispatcher.getExtension(file.fileName)
            if (ext.isNotEmpty()) {
                countsByExt[ext] = (countsByExt[ext] ?: 0) + 1
            }
        }

        return SupportedFileTypeGroups.ALL_GROUPS.mapNotNull { group ->
            val count = group.extensions.sumOf { countsByExt[it] ?: 0 }
            val isCurrentlySelected = group.extensions.any { it in selectedExtensions }
            if (count > 0 || isCurrentlySelected) {
                VisibleFileTypeGroup(group = group, count = count)
            } else {
                null
            }
        }
    }
}

