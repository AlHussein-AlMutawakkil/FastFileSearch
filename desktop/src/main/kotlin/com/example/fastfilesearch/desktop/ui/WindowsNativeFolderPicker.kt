package com.example.fastfilesearch.desktop.ui

import com.sun.jna.Function
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.awt.Window
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/**
 * Invokes the native Windows Vista/10/11 Common Item Dialog (`IFileOpenDialog` with `FOS_PICKFOLDERS`)
 * via COM so the user gets the modern Windows Explorer folder selection dialog instead of Swing's
 * legacy `JFileChooser`.
 */
internal object WindowsNativeFolderPicker {
    private const val COINIT_APARTMENTTHREADED = 0x2
    private const val COINIT_DISABLE_OLE1DDE = 0x4
    private const val CLSCTX_INPROC_SERVER = 0x1

    private const val FOS_PICKFOLDERS = 0x00000020
    private const val FOS_FORCEFILESYSTEM = 0x00000040
    private const val FOS_PATHMUSTEXIST = 0x00000800
    private const val SIGDN_FILESYSPATH = 0x80058000.toInt()

    private const val S_OK = 0
    private const val S_FALSE = 1
    private const val ERROR_CANCELLED_HRESULT = 0x800704C7.toInt()

    private val CLSID_FILE_OPEN_DIALOG = Guid.GUID("{DC1C5A9C-E88A-4dde-A5A1-60F82A20AEF7}")
    private val IID_I_FILE_OPEN_DIALOG = Guid.GUID("{d57c7288-d4ad-4768-be02-9d969532d960}")
    private val IID_I_SHELL_ITEM = Guid.IID("{43826d1e-e718-42ee-bc55-a1e261c37bfe}")

    fun isWindows(): Boolean {
        return System.getProperty("os.name")?.contains("Windows", ignoreCase = true) == true
    }

    /**
     * Picks a folder using Windows `IFileOpenDialog`.
     * Returns:
     * - `Result.success(File)` if user selected a folder
     * - `Result.success(null)` if user cancelled the dialog
     * - `Result.failure(...)` if native COM invocation could not be initialized (caller should fall back to JFileChooser)
     */
    fun pickFolder(
        title: String = "اختر مجلداً للفهرسة",
        initialDir: File? = null,
        ownerWindow: Window? = null
    ): Result<File?> {
        if (!isWindows()) {
            return Result.failure(UnsupportedOperationException("Not Windows"))
        }

        val ownerPtr = try {
            if (ownerWindow != null && ownerWindow.isDisplayable) {
                Native.getWindowPointer(ownerWindow) ?: Pointer.NULL
            } else {
                Pointer.NULL
            }
        } catch (_: Throwable) {
            Pointer.NULL
        }

        val outcomeRef = AtomicReference<Result<File?>>(null)
        val staThread = Thread({
            outcomeRef.set(runOnStaThread(title, initialDir, ownerPtr))
        }, "WindowsFolderPickerSTA").apply {
            isDaemon = true
        }
        staThread.start()
        staThread.join()

        return outcomeRef.get() ?: Result.failure(IllegalStateException("Folder picker thread returned no result"))
    }

    /**
     * Verifies that `IFileOpenDialog` can be instantiated and configured on this Windows host
     * without displaying a blocking modal UI (used in automated unit tests).
     */
    internal fun probeDialogAvailability(): Boolean {
        if (!isWindows()) return false
        val okRef = AtomicReference(false)
        val staThread = Thread({
            var needUninit = false
            var dialogPtr: Pointer? = null
            try {
                val initHr = Ole32.INSTANCE.CoInitializeEx(
                    Pointer.NULL,
                    COINIT_APARTMENTTHREADED or COINIT_DISABLE_OLE1DDE
                ).toInt()
                if (initHr == S_OK || initHr == S_FALSE) {
                    needUninit = true
                }
                val ppv = PointerByReference()
                val hr = Ole32.INSTANCE.CoCreateInstance(
                    CLSID_FILE_OPEN_DIALOG,
                    Pointer.NULL,
                    CLSCTX_INPROC_SERVER,
                    IID_I_FILE_OPEN_DIALOG,
                    ppv
                ).toInt()
                if (hr == S_OK) {
                    dialogPtr = ppv.value
                    if (dialogPtr != null) {
                        val optsRef = IntByReference()
                        val getHr = invokeComInt(dialogPtr, 10, optsRef)
                        if (getHr == S_OK) {
                            val setHr = invokeComInt(
                                dialogPtr,
                                9,
                                optsRef.value or FOS_PICKFOLDERS or FOS_FORCEFILESYSTEM or FOS_PATHMUSTEXIST
                            )
                            okRef.set(setHr == S_OK)
                        }
                    }
                }
            } catch (_: Throwable) {
                okRef.set(false)
            } finally {
                if (dialogPtr != null) {
                    releaseCom(dialogPtr)
                }
                if (needUninit) {
                    try {
                        Ole32.INSTANCE.CoUninitialize()
                    } catch (_: Throwable) {
                    }
                }
            }
        }, "WindowsFolderPickerProbeSTA").apply {
            isDaemon = true
        }
        staThread.start()
        staThread.join(5000)
        return okRef.get()
    }

    private fun runOnStaThread(title: String, initialDir: File?, ownerPtr: Pointer): Result<File?> {
        var needUninit = false
        var dialogPtr: Pointer? = null
        var initialShellItem: Pointer? = null
        var resultShellItem: Pointer? = null
        var pathMemPtr: Pointer? = null

        return try {
            val initHr = Ole32.INSTANCE.CoInitializeEx(
                Pointer.NULL,
                COINIT_APARTMENTTHREADED or COINIT_DISABLE_OLE1DDE
            ).toInt()
            if (initHr == S_OK || initHr == S_FALSE) {
                needUninit = true
            } else if (initHr < 0) {
                return Result.failure(IllegalStateException("CoInitializeEx failed with HRESULT 0x${initHr.toUInt().toString(16)}"))
            }

            val dialogRef = PointerByReference()
            val createHr = Ole32.INSTANCE.CoCreateInstance(
                CLSID_FILE_OPEN_DIALOG,
                Pointer.NULL,
                CLSCTX_INPROC_SERVER,
                IID_I_FILE_OPEN_DIALOG,
                dialogRef
            ).toInt()
            if (createHr != S_OK || dialogRef.value == null) {
                return Result.failure(IllegalStateException("CoCreateInstance(IFileOpenDialog) failed: 0x${createHr.toUInt().toString(16)}"))
            }
            dialogPtr = dialogRef.value

            // GetOptions (slot 10) & SetOptions (slot 9)
            val optsRef = IntByReference()
            val getOptsHr = invokeComInt(dialogPtr, 10, optsRef)
            val baseOpts = if (getOptsHr == S_OK) optsRef.value else 0
            val newOpts = baseOpts or FOS_PICKFOLDERS or FOS_FORCEFILESYSTEM or FOS_PATHMUSTEXIST
            val setOptsHr = invokeComInt(dialogPtr, 9, newOpts)
            if (setOptsHr != S_OK) {
                return Result.failure(IllegalStateException("IFileDialog::SetOptions failed: 0x${setOptsHr.toUInt().toString(16)}"))
            }

            // SetTitle (slot 17)
            if (title.isNotBlank()) {
                invokeComInt(dialogPtr, 17, WString(title))
            }

            // SetFolder (slot 12) if initialDir exists
            if (initialDir != null && initialDir.exists() && initialDir.isDirectory) {
                initialShellItem = createShellItemFromPath(initialDir.absolutePath)
                if (initialShellItem != null) {
                    invokeComInt(dialogPtr, 12, initialShellItem)
                }
            }

            // IModalWindow::Show (slot 3)
            var showHr = invokeComInt(dialogPtr, 3, ownerPtr)
            // Retry unowned if cross-thread HWND attachment failed for any reason
            if (showHr != S_OK && showHr != ERROR_CANCELLED_HRESULT && ownerPtr != Pointer.NULL) {
                showHr = invokeComInt(dialogPtr, 3, Pointer.NULL)
            }

            if (showHr == ERROR_CANCELLED_HRESULT) {
                return Result.success(null)
            }
            if (showHr != S_OK) {
                return Result.failure(IllegalStateException("IFileDialog::Show failed: 0x${showHr.toUInt().toString(16)}"))
            }

            // GetResult (slot 20)
            val itemRef = PointerByReference()
            val resHr = invokeComInt(dialogPtr, 20, itemRef)
            if (resHr != S_OK || itemRef.value == null) {
                return Result.success(null)
            }
            resultShellItem = itemRef.value

            // IShellItem::GetDisplayName (slot 5)
            val nameRef = PointerByReference()
            val nameHr = invokeComInt(resultShellItem, 5, SIGDN_FILESYSPATH, nameRef)
            if (nameHr != S_OK || nameRef.value == null) {
                return Result.success(null)
            }
            pathMemPtr = nameRef.value
            val selectedPath = pathMemPtr.getWideString(0)
            if (selectedPath.isNullOrBlank()) {
                Result.success(null)
            } else {
                Result.success(File(selectedPath))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            if (pathMemPtr != null) {
                try {
                    Ole32.INSTANCE.CoTaskMemFree(pathMemPtr)
                } catch (_: Throwable) {
                }
            }
            if (resultShellItem != null) releaseCom(resultShellItem)
            if (initialShellItem != null) releaseCom(initialShellItem)
            if (dialogPtr != null) releaseCom(dialogPtr)
            if (needUninit) {
                try {
                    Ole32.INSTANCE.CoUninitialize()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun createShellItemFromPath(path: String): Pointer? {
        return try {
            val shCreateFn = Function.getFunction("shell32", "SHCreateItemFromParsingName", Function.ALT_CONVENTION)
            val itemRef = PointerByReference()
            val riid = Guid.REFIID(IID_I_SHELL_ITEM)
            val hr = shCreateFn.invokeInt(arrayOf(WString(path), Pointer.NULL, riid, itemRef))
            if (hr == S_OK) itemRef.value else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun invokeComInt(comPtr: Pointer, vtableSlot: Int, vararg args: Any): Int {
        val vtable = comPtr.getPointer(0)
        val fnPtr = vtable.getPointer(vtableSlot.toLong() * Native.POINTER_SIZE)
        val fn = Function.getFunction(fnPtr, Function.ALT_CONVENTION)
        val fullArgs = Array<Any>(args.size + 1) { idx ->
            if (idx == 0) comPtr else args[idx - 1]
        }
        return fn.invokeInt(fullArgs)
    }

    private fun releaseCom(comPtr: Pointer) {
        try {
            invokeComInt(comPtr, 2)
        } catch (_: Throwable) {
        }
    }
}
