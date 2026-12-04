package com.example.fastfilesearch.desktop.ui

import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.util.Locale
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

internal object DesktopAiFileDialogs {

    fun pickAiModelFile(parentFrame: Frame? = null): File? {
        var selected: File? = null
        val task = Runnable {
            selected = try {
                val fd = FileDialog(parentFrame, "اختيار ملف نموذج الذكاء الاصطناعي (.litertlm / .task / .gguf)", FileDialog.LOAD)
                fd.file = "*.litertlm;*.task;*.gguf"
                fd.setFilenameFilter { _, name ->
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    ext == "litertlm" || ext == "task" || ext == "gguf"
                }
                fd.isVisible = true
                val dir = fd.directory
                val file = fd.file
                if (!dir.isNullOrBlank() && !file.isNullOrBlank()) File(dir, file) else null
            } catch (_: Throwable) {
                val chooser = JFileChooser()
                chooser.dialogTitle = "اختيار ملف نموذج الذكاء الاصطناعي"
                chooser.fileFilter = FileNameExtensionFilter(
                    "Local AI Models (*.litertlm, *.task, *.gguf)",
                    "litertlm", "task", "gguf"
                )
                if (chooser.showOpenDialog(parentFrame) == JFileChooser.APPROVE_OPTION) {
                    chooser.selectedFile
                } else {
                    null
                }
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            task.run()
        } else {
            SwingUtilities.invokeAndWait(task)
        }
        return selected
    }

    fun pickSaveTextFile(defaultFileName: String, parentFrame: Frame? = null): File? {
        var selected: File? = null
        val task = Runnable {
            selected = try {
                val fd = FileDialog(parentFrame, "تصدير التقرير النصي", FileDialog.SAVE)
                fd.file = defaultFileName
                fd.isVisible = true
                val dir = fd.directory
                val file = fd.file
                if (!dir.isNullOrBlank() && !file.isNullOrBlank()) {
                    val f = File(dir, file)
                    if (f.name.endsWith(".txt", ignoreCase = true)) f else File(dir, "${f.name}.txt")
                } else {
                    null
                }
            } catch (_: Throwable) {
                val chooser = JFileChooser()
                chooser.dialogTitle = "تصدير التقرير النصي"
                chooser.selectedFile = File(defaultFileName)
                if (chooser.showSaveDialog(parentFrame) == JFileChooser.APPROVE_OPTION) {
                    val f = chooser.selectedFile
                    if (f.name.endsWith(".txt", ignoreCase = true)) f else File("${f.absolutePath}.txt")
                } else {
                    null
                }
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            task.run()
        } else {
            SwingUtilities.invokeAndWait(task)
        }
        return selected
    }
}
